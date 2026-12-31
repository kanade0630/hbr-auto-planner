package com.hbr.planner.simulator;

import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 被动触发公共支持工具。
 *
 * <p>集中处理三项规则：
 * <ol>
 *   <li>极限突破（LB）升级被动 {@code [アビリティ強化]} 对同前缀低破被动的覆盖过滤；</li>
 *   <li>{@link EffectPrimitive.AdditionalHitTrigger} 追击监听被动的延迟执行（触发时机只注册监听器，
 *       绝不立即执行 {@code parts[1..n]} 载荷）；</li>
 *   <li>同一成员同一监听器的防重复注册，避免每回合开始类被动无限叠加监听状态。</li>
 * </ol>
 */
public final class PassiveTriggerSupport {

    /** 日文被动强化标记。 */
    private static final String ABILITY_UPGRADE_MARK = "[アビリティ強化]";

    private PassiveTriggerSupport() {
    }

    /**
     * 返回指定成员当前实际生效的被动列表（已过滤未解锁 LB 与被强化版覆盖的旧被动）。
     *
     * @param member 队伍成员，允许为 {@code null}
     * @return 按原始顺序保留的生效被动不可变列表
     */
    // 结果仅取决于不可变 PartyMember 的 passives 与 limitBreak，按 4 路组相联弱引用缓存避免每回合重复构建列表与 HashMap。
    private static final int CACHE_SETS = 64;
    private static final int CACHE_WAYS = 4;
    private static final ThreadLocal<ActivePassiveEntry[]> ACTIVE_PASSIVE_CACHE =
            ThreadLocal.withInitial(() -> new ActivePassiveEntry[CACHE_SETS * CACHE_WAYS]);
    private static final ThreadLocal<int[]> CACHE_VICTIM = ThreadLocal.withInitial(() -> new int[1]);

    private static final class ActivePassiveEntry {
        final java.lang.ref.WeakReference<PartyMember> memberRef;
        final int limitBreak;
        final List<CompiledPassive> sourcePassives;
        final List<CompiledPassive> active;

        ActivePassiveEntry(PartyMember member, List<CompiledPassive> sourcePassives, List<CompiledPassive> active) {
            this.memberRef = new java.lang.ref.WeakReference<>(member);
            this.limitBreak = member.limitBreak();
            this.sourcePassives = sourcePassives;
            this.active = active;
        }
    }

    public static List<CompiledPassive> activePassives(PartyMember member) {
        if (member == null || member.passives().isEmpty()) {
            return List.of();
        }
        List<CompiledPassive> rawPassives = member.passives();
        int limitBreak = member.limitBreak();
        int base = (System.identityHashCode(member) & (CACHE_SETS - 1)) * CACHE_WAYS;
        ActivePassiveEntry[] table = ACTIVE_PASSIVE_CACHE.get();
        for (int i = 0; i < CACHE_WAYS; i++) {
            ActivePassiveEntry entry = table[base + i];
            if (entry != null
                    && entry.memberRef.get() == member
                    && entry.limitBreak == limitBreak
                    && entry.sourcePassives == rawPassives) {
                return entry.active;
            }
        }

        List<CompiledPassive> unlocked = new ArrayList<>(rawPassives.size());
        Map<String, Integer> upgradeLbByPrefix = null;
        for (int i = 0; i < rawPassives.size(); i++) {
            CompiledPassive passive = rawPassives.get(i);
            if (passive == null || limitBreak < passive.requiredLimitBreak()) {
                continue;
            }
            unlocked.add(passive);
            String jaName = jaName(passive);
            if (jaName != null && jaName.contains(ABILITY_UPGRADE_MARK)) {
                int bracketIndex = jaName.indexOf('[');
                if (bracketIndex > 0) {
                    if (upgradeLbByPrefix == null) {
                        upgradeLbByPrefix = new HashMap<>(4);
                    }
                    String baseName = jaName.substring(0, bracketIndex);
                    upgradeLbByPrefix.merge(baseName, passive.requiredLimitBreak(), Math::max);
                }
            }
        }

        List<CompiledPassive> computed;
        if (upgradeLbByPrefix == null || upgradeLbByPrefix.isEmpty()) {
            computed = List.copyOf(unlocked);
        } else {
            List<CompiledPassive> result = new ArrayList<>(unlocked.size());
            for (int i = 0; i < unlocked.size(); i++) {
                CompiledPassive passive = unlocked.get(i);
                if (!isOverriddenByUpgrade(passive, upgradeLbByPrefix)) {
                    result.add(passive);
                }
            }
            computed = List.copyOf(result);
        }

        int victim = CACHE_VICTIM.get()[0];
        CACHE_VICTIM.get()[0] = (victim + 1) & (CACHE_WAYS - 1);
        table[base + victim] = new ActivePassiveEntry(member, rawPassives, computed);
        return computed;
    }

    /**
     * 判断被动是否为追击触发监听器被动（首部位为 {@link EffectPrimitive.AdditionalHitTrigger}）。
     */
    public static boolean isAdditionalHitTriggerPassive(CompiledPassive passive) {
        return passive != null
                && passive.parts() != null
                && !passive.parts().isEmpty()
                && passive.parts().getFirst() != null
                && passive.parts().getFirst().primitive() instanceof EffectPrimitive.AdditionalHitTrigger;
    }

    /**
     * 提取 {@link EffectPrimitive.AdditionalHitTrigger} 对应的监听状态类型名。
     */
    public static String additionalHitTriggerType(EffectPrimitive.AdditionalHitTrigger trigger) {
        if (trigger == null) {
            return "";
        }
        return trigger.sourceSkillType().isBlank()
                ? "AdditionalHitOn" + trigger.triggerEvent()
                : trigger.sourceSkillType();
    }

    /**
     * 解析追击触发监听器在状态池中使用的状态编号，规则与 {@code DefaultEffectApplier} 保持一致。
     */
    // 监听状态 ID 仅取决于不可变 part 与不可变 catalog；用有界线程局部缓存消除每次触发时的标签前缀拼接与查表。
    private static final int LISTENER_ID_CACHE_SIZE = 64;
    private static final ThreadLocal<CompiledSkillPart[]> LISTENER_PART_CACHE =
            ThreadLocal.withInitial(() -> new CompiledSkillPart[LISTENER_ID_CACHE_SIZE]);
    private static final ThreadLocal<StatusCatalog[]> LISTENER_CATALOG_CACHE =
            ThreadLocal.withInitial(() -> new StatusCatalog[LISTENER_ID_CACHE_SIZE]);
    private static final ThreadLocal<int[]> LISTENER_ID_CACHE =
            ThreadLocal.withInitial(() -> new int[LISTENER_ID_CACHE_SIZE]);

    public static int resolveAdditionalHitStatusId(
            StatusCatalog catalog,
            CompiledSkillPart part,
            EffectPrimitive.AdditionalHitTrigger trigger) {
        int slot = (System.identityHashCode(part) & (LISTENER_ID_CACHE_SIZE - 1));
        CompiledSkillPart[] partTable = LISTENER_PART_CACHE.get();
        StatusCatalog[] catalogTable = LISTENER_CATALOG_CACHE.get();
        if (part != null && partTable[slot] == part && catalogTable[slot] == catalog) {
            return LISTENER_ID_CACHE.get()[slot];
        }
        int resolved = computeAdditionalHitStatusId(catalog, part, trigger);
        if (part != null) {
            partTable[slot] = part;
            catalogTable[slot] = catalog;
            LISTENER_ID_CACHE.get()[slot] = resolved;
        }
        return resolved;
    }

    private static int computeAdditionalHitStatusId(
            StatusCatalog catalog,
            CompiledSkillPart part,
            EffectPrimitive.AdditionalHitTrigger trigger) {
        String type = additionalHitTriggerType(trigger);
        if (catalog != null) {
            if (part != null && part.specialStatusLabels() != null) {
                List<String> labels = part.specialStatusLabels();
                for (int i = 0; i < labels.size(); i++) {
                    String label = labels.get(i);
                    SpecialStatusIr byLabel = catalog.rawByLabel(label);
                    if (byLabel != null) {
                        return byLabel.id();
                    }
                    SpecialStatusIr byType = catalog.firstByType(label);
                    if (byType != null) {
                        return byType.id();
                    }
                }
            }
            SpecialStatusIr byDefaultLabel = catalog.rawByLabel("SpecialStatus." + type);
            if (byDefaultLabel != null) {
                return byDefaultLabel.id();
            }
            SpecialStatusIr byType = catalog.firstByType(type);
            if (byType != null) {
                return byType.id();
            }
        }
        return Math.abs(type.hashCode()) % 100_000 + 900_000;
    }

    /**
     * 按被动类型执行部位效果。
     *
     * <p>对于追击触发监听器被动，仅在未重复注册时应用首部位以登记监听器，
     * {@code parts[1..n]} 载荷留待事件实际命中时由回合流程触发。
     */
    public static void applyPassiveParts(
            BattleContext ctx,
            MutableBattleState st,
            EffectApplier effectApplier,
            PartyMember member,
            CompiledPassive passive,
            EffectTiming timing,
            List<TurnLogEntry> log) {
        if (passive == null || passive.parts() == null || passive.parts().isEmpty()) {
            return;
        }
        EffectSource source = new EffectSource(
                member.index(), passive.id(), 1, member.index(), timing, true);

        if (isAdditionalHitTriggerPassive(passive)) {
            CompiledSkillPart triggerPart = passive.parts().getFirst();
            EffectPrimitive.AdditionalHitTrigger trigger =
                    (EffectPrimitive.AdditionalHitTrigger) triggerPart.primitive();
            int listenerStatusId = resolveAdditionalHitStatusId(ctx.statusCatalog(), triggerPart, trigger);
            if (hasRegisteredListener(st, member.index(), listenerStatusId, passive.id())) {
                return;
            }
            effectApplier.applyPart(ctx, st, source, triggerPart, log);
            return;
        }

        List<CompiledSkillPart> parts = passive.parts();
        for (int i = 0; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (part == null) {
                continue;
            }
            effectApplier.applyPart(ctx, st, source, part, log);
        }
    }

    /** 判断状态池中是否已登记同一成员的同一追击监听器。 */
    private static boolean hasRegisteredListener(
            MutableBattleState st, int ownerIndex, int listenerStatusId, int passiveId) {
        int count = st.statusCount();
        for (int index = 0; index < count; index++) {
            if (st.statusOwner(index) != ownerIndex || !st.statusPassive(index)) {
                continue;
            }
            if (st.statusId(index) == listenerStatusId) {
                return true;
            }
            if (passiveId > 1 && Math.round(st.statusValue(index)) == passiveId) {
                return true;
            }
        }
        return false;
    }

    /** 判断低破被动是否被同前缀更高破数的强化被动覆盖。 */
    private static boolean isOverriddenByUpgrade(
            CompiledPassive passive, Map<String, Integer> upgradeLbByPrefix) {
        String jaName = jaName(passive);
        if (jaName == null) {
            return false;
        }
        for (Map.Entry<String, Integer> entry : upgradeLbByPrefix.entrySet()) {
            if (jaName.startsWith(entry.getKey()) && passive.requiredLimitBreak() < entry.getValue().intValue()) {
                return true;
            }
        }
        return false;
    }

    /** 安全提取被动日文名称。 */
    private static String jaName(CompiledPassive passive) {
        return passive.name() == null ? null : passive.name().ja();
    }
}
