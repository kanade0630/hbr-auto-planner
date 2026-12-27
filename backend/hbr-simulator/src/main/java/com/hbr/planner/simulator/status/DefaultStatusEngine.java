package com.hbr.planner.simulator.status;

import com.hbr.planner.core.damage.BuffSkillInput;
import com.hbr.planner.core.damage.CritDamageConfig;
import com.hbr.planner.core.damage.DebuffSkillInput;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Phase 3 状态引擎默认实现。
 *
 * <p>该实现不持有任何实例字段，全部规则由编译数据（{@link StatusCatalog}）与状态池内容驱动，
 * 因此可被多线程安全复用；相同输入必然产生相同输出，结果只取决于调用顺序。</p>
 *
 * <p>连击档位约定：主动 {@code Funnel} 计入 {@code bigChain}，被动 {@code Funnel} 计入
 * {@code smallChain}。被动 {@code CriticalDamageUp} 允许全量保留，不适用常规两层上限。</p>
 */
public final class DefaultStatusEngine implements StatusEngine {

    /** 标签中标记“单独发动”的片段，命中后同组强制只保留一层。 */
    private static final String FORCED_ONE_MARK = "[单独发动]";

    /** 编译标签统一前缀，回退按类型查找时需要剥离。 */
    private static final String LABEL_PREFIX = "SpecialStatus.";

    /** 领域限类名。 */
    private static final String ZONE_LIMIT_CATEGORY = "Zone";

    /** 领地限类名。 */
    private static final String TERRITORY_LIMIT_CATEGORY = "Territory";

    /** 领域不可覆盖标记。 */
    private static final String UNOVERWRITABLE_MARK = "Unoverwritable";

    /** 领域不可变标记。 */
    private static final String IMMUTABLE_MARK = "Immutable";

    /** 常规限类的层数上限。 */
    private static final int MAX_LAYERS = 2;

    /** 追加回合行动掩码的有效位数。 */
    private static final int ACTOR_MASK_BITS = 32;

    private static final int COUNT_ORDINAL = EffectExitCond.COUNT.ordinal();
    private static final int PLAYER_TURN_END_ORDINAL = EffectExitCond.PLAYER_TURN_END.ordinal();
    private static final int ENEMY_TURN_END_ORDINAL = EffectExitCond.ENEMY_TURN_END.ordinal();
    private static final int ETERNAL_ORDINAL = EffectExitCond.ETERNAL.ordinal();

    private static final EffectExitCond[] EXIT_CONDS = EffectExitCond.values();

    /** 空状态修正快照不可变，可安全复用。 */
    private static final ModifierSnapshot EMPTY_MODIFIER_SNAPSHOT = ModifierSnapshot.empty();

    private static final String BUFF_CATEGORY = "Buff";
    private static final String DEBUFF_CATEGORY = "Debuff";

    private static final String ATTACK_UP_LIMIT = "AttackUp";
    private static final String ATTACK_UP_ONLY_NORMAL = "AttackUpOnlyNormal";
    private static final String ATTACK_UP_INCLUDE_NORMAL = "AttackUpIncludeNormal";
    private static final Set<String> ATTACK_UP_TYPES = Set.of(
            "AttackUp",
            "AttackUpPerToken",
            ATTACK_UP_INCLUDE_NORMAL,
            ATTACK_UP_ONLY_NORMAL,
            "AttackUpByToken",
            "AttackUpRangeByAllDamageRate",
            "PrayingEelFormHornBuff");

    private static final String CRITICAL_DAMAGE_UP = "CriticalDamageUp";
    private static final String CRITICAL_RATE_UP = "CriticalRateUp";
    private static final String FUNNEL = "Funnel";
    private static final String MIND_EYE = "MindEye";
    private static final String BUFF_CHARGE = "BuffCharge";
    private static final String CHARGE = "Charge";
    private static final double DEFAULT_CHARGE_CRIT_RATE_BONUS = 20.0;
    private static final String GIVE_ATTACK_BUFF_UP = "GiveAttackBuffUp";
    private static final String GIVE_ATTACK_BUFF_UP_FRONT = "GiveAttackBuffUpFront";
    private static final String GIVE_DEBUFF_UP = "GiveDebuffUp";
    private static final String GIVE_DEFENSE_DEBUFF_UP = "GiveDefenseDebuffUp";
    private static final String GIVE_DEBUFF_TURN_UP = "GiveDebuffTurnUp";
    private static final String DAMAGE_RATE_UP_LIMIT = "DamageRateUp";
    private static final Set<String> DAMAGE_RATE_UP_TYPES = Set.of("DamageRateUp", "DamageRateUpPerToken");
    private static final String OD_RISE = "OverDrivePointPerHitUp";
    private static final String OD_RISE_INCLUDE_NORMAL = "OverDrivePointPerHitUpIncludeNormal";
    private static final String OD_RISE_LIMIT = "OverDrivePointPerHitUp";
    private static final Set<String> WHITE_BONUS_TYPES = Set.of(
            "PowerUpValue",
            "DexterityUpValue",
            "WisdomUpValue",
            "ToughnessUpValue",
            "SpiritUpValue",
            "LuckUpValue",
            "AllStatusUpValue",
            "FightingSpirit",
            "Morale",
            "Motivation");

    private static final String DEFENSE_DOWN = "DefenseDown";
    private static final String FRAGILE = "Fragile";
    private static final String RESIST_DOWN = "ResistDown";
    private static final String DAMAGE_RATE_RESIST_DOWN = "DamageRateResistDown";
    private static final String DAMAGE_RATE_RESIST_UP = "DamageRateResistUp";

    /**
     * 状态池保留优先级：数值高者优先，其次永久、剩余更长、索引更大（较新）者优先。
     */
    private static final Comparator<ResolvedSlot> SLOT_PRIORITY = (left, right) -> {
        int result = Double.compare(right.value(), left.value());
        if (result != 0) {
            return result;
        }
        boolean leftEternal = left.exitCond() == ETERNAL_ORDINAL;
        boolean rightEternal = right.exitCond() == ETERNAL_ORDINAL;
        if (leftEternal != rightEternal) {
            return leftEternal ? -1 : 1;
        }
        result = Integer.compare(right.remaining(), left.remaining());
        if (result != 0) {
            return result;
        }
        return Integer.compare(right.index(), left.index());
    };

    public DefaultStatusEngine() {
    }

    @Override
    public void apply(BattleContext ctx, MutableBattleState st, StatusApplication application) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        Objects.requireNonNull(application, "application must not be null");
        if (application.remaining() <= 0 && application.exitCond() != EffectExitCond.ETERNAL) {
            return;
        }

        StatusCatalog catalog = ctx.statusCatalog();
        SpecialStatusIr ir = resolve(catalog, application.statusId(), application.statusLabel());
        int effectiveId = application.statusId() > 0
                ? application.statusId()
                : (ir != null ? ir.id() : 0);
        String effectiveLimitCategory = !application.limitCategory().isEmpty()
                ? application.limitCategory()
                : (ir != null ? ir.limitCategory() : "");
        boolean forcedOne = (ir != null && ir.forcedOne())
                || application.statusLabel().contains(FORCED_ONE_MARK)
                || application.limitCategory().contains(FORCED_ONE_MARK);
        boolean zone = isZone(ir, effectiveLimitCategory);

        if (zone) {
            applyZone(catalog, st, application, effectiveId);
            return;
        }
        if (forcedOne) {
            applyForcedOne(catalog, st, application, effectiveId, effectiveLimitCategory);
            return;
        }

        st.addStatus(
                effectiveId,
                application.value(),
                application.remaining(),
                application.ownerIndex(),
                application.targetIndex(),
                application.passive(),
                application.exitCond());
        if (!effectiveLimitCategory.isEmpty()
                && !(application.passive()
                        && isCriticalDamageUp(
                                ir == null ? application.statusLabel() : ir.type(),
                                effectiveLimitCategory))) {
            enforceLayerLimit(
                    catalog,
                    st,
                    application.targetIndex(),
                    effectiveLimitCategory,
                    effectiveId,
                    application.passive());
        }
    }

    @Override
    public ModifierSnapshot modifiersFor(
            BattleContext ctx,
            MutableBattleState st,
            int attackerIndex,
            AttackProfile profile) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        if (st.statusCount() == 0) {
            return EMPTY_MODIFIER_SNAPSHOT;
        }

        StatusCatalog catalog = ctx.statusCatalog();
        boolean normalAttack = profile != null && profile.isNormalAttack();
        int enemyTargetIndex = profile != null
                ? profile.targetIndex()
                : BattleRuntimeState.ENEMY_TARGET_INDEX;

        Accumulator accumulator = new Accumulator();
        resolveZone(catalog, st, accumulator);
        for (ResolvedSlot slot : selectSlots(catalog, st, attackerIndex)) {
            mapAttackerSlot(accumulator, slot, normalAttack);
        }
        for (ResolvedSlot slot : selectSlots(catalog, st, enemyTargetIndex)) {
            mapEnemySlot(accumulator, slot);
        }

        CritDamageConfig critDamage = accumulator.extraCritDmg == 0.0
                ? CritDamageConfig.DEFAULT
                : CritDamageConfig.standard(accumulator.extraCritDmg);
        return new ModifierSnapshot(
                accumulator.buffs,
                accumulator.passiveAtk,
                accumulator.debuffs,
                accumulator.passiveDef,
                accumulator.weaknesses,
                critDamage,
                accumulator.forceCrit,
                accumulator.critRateBonus,
                accumulator.superChain,
                accumulator.bigChain,
                accumulator.midChain,
                accumulator.smallChain,
                accumulator.mindEye,
                accumulator.charged,
                accumulator.breakRateBonus,
                1.0,
                1.0,
                accumulator.whiteBonus,
                accumulator.odRiseBonus,
                accumulator.zone,
                accumulator.mindEyeBonus,
                accumulator.chargeBonus,
                accumulator.zoneMultiplier,
                accumulator.zoneElement);
    }

    @Override
    public void onAttackSkillUsed(
            BattleContext ctx,
            MutableBattleState st,
            int attackerIndex,
            AttackProfile profile) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        Objects.requireNonNull(profile, "profile must not be null");
        if (profile.isNormalAttack()) {
            return;
        }
        int enemyTargetIndex = profile.targetIndex();
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            if (st.statusExitCond(index) != COUNT_ORDINAL) {
                continue;
            }
            int target = st.statusTarget(index);
            if (target != attackerIndex && target != enemyTargetIndex) {
                continue;
            }
            decay(st, index);
        }
    }

    @Override
    public void onPlayerTurnEnd(BattleContext ctx, MutableBattleState st, TurnKind turnKind, int actorMask) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        Objects.requireNonNull(turnKind, "turnKind must not be null");
        if (st.statusCount() == 0) {
            return;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            if (st.statusExitCond(index) != PLAYER_TURN_END_ORDINAL) {
                continue;
            }
            if (turnKind == TurnKind.EXTRA) {
                int target = st.statusTarget(index);
                if (target < 0 || target >= ACTOR_MASK_BITS || (actorMask & (1 << target)) == 0) {
                    continue;
                }
                // 全局领域槽不随追加回合衰减。
                if (isPoolZone(catalog, st, index)) {
                    continue;
                }
            }
            boolean wasZone = isPoolZone(catalog, st, index);
            int beforeCount = st.statusCount();
            decay(st, index);
            if (wasZone && st.statusCount() < beforeCount) {
                st.setZoneElement("");
            }
        }
    }

    @Override
    public void onEnemyTurnEnd(BattleContext ctx, MutableBattleState st) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        if (st.statusCount() == 0) {
            return;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            if (st.statusExitCond(index) != ENEMY_TURN_END_ORDINAL) {
                continue;
            }
            boolean wasZone = isPoolZone(catalog, st, index);
            int beforeCount = st.statusCount();
            decay(st, index);
            if (wasZone && st.statusCount() < beforeCount) {
                st.setZoneElement("");
            }
        }
    }

    @Override
    public int dispel(
            BattleContext ctx,
            MutableBattleState st,
            int targetIndex,
            boolean buffs,
            boolean debuffs,
            int maxCount) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        if (maxCount == 0 || (!buffs && !debuffs)) {
            return 0;
        }
        int limit = maxCount < 0 ? Integer.MAX_VALUE : maxCount;
        StatusCatalog catalog = ctx.statusCatalog();
        int removed = 0;
        for (int index = st.statusCount() - 1; index >= 0 && removed < limit; index--) {
            if (st.statusTarget(index) != targetIndex || st.statusPassive(index)) {
                continue;
            }
            SpecialStatusIr ir = catalog.findById(st.statusId(index)).orElse(null);
            if (ir == null) {
                continue;
            }
            boolean isBuff = ir.removeBuff()
                    || BUFF_CATEGORY.equalsIgnoreCase(ir.category())
                    || BUFF_CATEGORY.equalsIgnoreCase(ir.positiveType());
            boolean isDebuff = ir.removeDebuff()
                    || DEBUFF_CATEGORY.equalsIgnoreCase(ir.category())
                    || DEBUFF_CATEGORY.equalsIgnoreCase(ir.positiveType());
            if ((buffs && isBuff) || (debuffs && isDebuff)) {
                st.removeStatus(index);
                removed++;
            }
        }
        return removed;
    }

    /**
     * 按“状态 ID → 标签 → 类型 → 去前缀类型”的顺序解析状态元数据。
     */
    private static SpecialStatusIr resolve(StatusCatalog catalog, int statusId, String statusLabel) {
        if (statusId > 0) {
            Optional<SpecialStatusIr> byId = catalog.findById(statusId);
            if (byId.isPresent()) {
                return byId.get();
            }
        }
        if (statusLabel == null || statusLabel.isEmpty()) {
            return null;
        }
        Optional<SpecialStatusIr> byLabel = catalog.findByLabel(statusLabel);
        if (byLabel.isPresent()) {
            return byLabel.get();
        }
        List<SpecialStatusIr> byType = catalog.findByType(statusLabel);
        if (!byType.isEmpty()) {
            return byType.getFirst();
        }
        if (statusLabel.startsWith(LABEL_PREFIX)) {
            List<SpecialStatusIr> stripped = catalog.findByType(statusLabel.substring(LABEL_PREFIX.length()));
            if (!stripped.isEmpty()) {
                return stripped.getFirst();
            }
        }
        return null;
    }

    /**
     * 领域全局唯一：先移除全部旧领域槽，再追加新领域槽；遇到显式不可覆盖的领域时直接放弃。
     */
    private static void applyZone(
            StatusCatalog catalog,
            MutableBattleState st,
            StatusApplication application,
            int effectiveId) {
        List<Integer> existing = new ArrayList<>();
        for (int index = 0; index < st.statusCount(); index++) {
            if (isPoolZone(catalog, st, index)) {
                existing.add(index);
            }
        }
        for (int index : existing) {
            SpecialStatusIr existingIr = catalog.findById(st.statusId(index)).orElse(null);
            if (existingIr != null && isUnoverwritable(existingIr)) {
                return;
            }
        }
        for (int cursor = existing.size() - 1; cursor >= 0; cursor--) {
            st.removeStatus(existing.get(cursor));
        }
        st.addStatus(
                effectiveId,
                application.value(),
                application.remaining(),
                application.ownerIndex(),
                application.targetIndex(),
                application.passive(),
                application.exitCond());
    }

    /**
     * 单独发动：同组只保留一条；新值更高时覆盖，同值时刷新持续时间，更低时不降级。
     */
    private static void applyForcedOne(
            StatusCatalog catalog,
            MutableBattleState st,
            StatusApplication application,
            int effectiveId,
            String effectiveLimitCategory) {
        int targetIndex = application.targetIndex();
        boolean passive = application.passive();

        // 异常残留多条时先归一为数值最高的一条。
        while (true) {
            List<Integer> matches =
                    matchingSlots(catalog, st, targetIndex, effectiveLimitCategory, effectiveId, passive);
            if (matches.size() <= 1) {
                break;
            }
            int keep = bestSlot(st, matches);
            int victim = -1;
            for (int cursor = matches.size() - 1; cursor >= 0; cursor--) {
                int candidate = matches.get(cursor);
                if (candidate != keep) {
                    victim = candidate;
                    break;
                }
            }
            st.removeStatus(victim);
        }

        List<Integer> matches =
                matchingSlots(catalog, st, targetIndex, effectiveLimitCategory, effectiveId, passive);
        if (matches.isEmpty()) {
            st.addStatus(
                    effectiveId,
                    application.value(),
                    application.remaining(),
                    application.ownerIndex(),
                    targetIndex,
                    passive,
                    application.exitCond());
            return;
        }

        int index = matches.getFirst();
        int comparison = Double.compare(application.value(), st.statusValue(index));
        if (comparison < 0) {
            return;
        }

        int existingRemaining = st.statusRemaining(index);
        int existingExitCond = st.statusExitCond(index);
        int nextExitCond = application.exitCond().ordinal();
        int nextRemaining = application.remaining();
        if (comparison == 0) {
            // 同值只刷新持续时间，退出条件保持原有语义；任一为永久时保留永久。
            nextExitCond = existingExitCond;
            boolean eternal =
                    existingExitCond == ETERNAL_ORDINAL || application.exitCond() == EffectExitCond.ETERNAL;
            if (eternal) {
                nextExitCond = ETERNAL_ORDINAL;
            }
            nextRemaining = Math.max(existingRemaining, application.remaining());
        }

        st.updateStatus(index, application.value(), nextRemaining);
        st.setStatusId(index, effectiveId);
        st.setStatusOwner(index, application.ownerIndex());
        st.setStatusExitCond(index, exitCondOf(nextExitCond, application.exitCond()));
    }

    /**
     * 常规限类最多保留两层，主动与被动各自独立统计。
     */
    private static void enforceLayerLimit(
            StatusCatalog catalog,
            MutableBattleState st,
            int targetIndex,
            String limitCategory,
            int statusId,
            boolean passive) {
        List<Integer> group = matchingSlots(catalog, st, targetIndex, limitCategory, statusId, passive);
        if (group.size() <= MAX_LAYERS) {
            return;
        }
        List<Integer> ordered = new ArrayList<>(group);
        ordered.sort((left, right) -> {
            if (isBetter(st, left, right)) {
                return -1;
            }
            if (isBetter(st, right, left)) {
                return 1;
            }
            return 0;
        });
        List<Integer> victims = new ArrayList<>(ordered.subList(MAX_LAYERS, ordered.size()));
        victims.sort(Integer::compareTo);
        for (int cursor = victims.size() - 1; cursor >= 0; cursor--) {
            st.removeStatus(victims.get(cursor));
        }
    }

    private static List<Integer> matchingSlots(
            StatusCatalog catalog,
            MutableBattleState st,
            int targetIndex,
            String limitCategory,
            int statusId,
            boolean passive) {
        List<Integer> matches = new ArrayList<>();
        for (int index = 0; index < st.statusCount(); index++) {
            if (inSameGroup(catalog, st, index, targetIndex, limitCategory, statusId, passive)) {
                matches.add(index);
            }
        }
        return matches;
    }

    private static boolean inSameGroup(
            StatusCatalog catalog,
            MutableBattleState st,
            int index,
            int targetIndex,
            String limitCategory,
            int statusId,
            boolean passive) {
        if (st.statusTarget(index) != targetIndex || st.statusPassive(index) != passive) {
            return false;
        }
        // 状态池不保存限类，分组只能由目录限类或状态 ID 还原；
        // 应用层覆盖限类时退化为按状态 ID 归组，避免同状态被拆成多个分组。
        if (limitCategory.isEmpty()) {
            return st.statusId(index) == statusId;
        }
        return limitCategory.equals(catalog.limitCategory(st.statusId(index)))
                || st.statusId(index) == statusId;
    }

    private static int bestSlot(MutableBattleState st, List<Integer> slots) {
        int best = slots.getFirst();
        for (int cursor = 1; cursor < slots.size(); cursor++) {
            int candidate = slots.get(cursor);
            if (isBetter(st, candidate, best)) {
                best = candidate;
            }
        }
        return best;
    }

    private static boolean isBetter(MutableBattleState st, int left, int right) {
        int result = Double.compare(st.statusValue(left), st.statusValue(right));
        if (result != 0) {
            return result > 0;
        }
        boolean leftEternal = st.statusExitCond(left) == ETERNAL_ORDINAL;
        boolean rightEternal = st.statusExitCond(right) == ETERNAL_ORDINAL;
        if (leftEternal != rightEternal) {
            return leftEternal;
        }
        result = Integer.compare(st.statusRemaining(left), st.statusRemaining(right));
        if (result != 0) {
            return result > 0;
        }
        return left > right;
    }

    private static void decay(MutableBattleState st, int index) {
        int next = st.statusRemaining(index) - 1;
        if (next <= 0) {
            st.removeStatus(index);
        } else {
            st.updateStatus(index, st.statusValue(index), next);
        }
    }

    /**
     * 将状态池中的退出条件序号还原为枚举；序号越界时回退到申请值，保证不抛异常。
     */
    private static EffectExitCond exitCondOf(int ordinal, EffectExitCond fallback) {
        return ordinal >= 0 && ordinal < EXIT_CONDS.length ? EXIT_CONDS[ordinal] : fallback;
    }

    /**
     * 防御性筛选：即使绕过 {@link #apply} 直接写入状态池，也按分组取 top-2（单独发动取 top-1）。
     *
     * <p>暴击伤害的被动层按约定全量参与聚合，不做层数截断。</p>
     */
    private static List<ResolvedSlot> selectSlots(StatusCatalog catalog, MutableBattleState st, int targetIndex) {
        Map<String, List<ResolvedSlot>> groups = new LinkedHashMap<>();
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) != targetIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.findById(st.statusId(index)).orElse(null);
            if (ir == null) {
                continue;
            }
            boolean passive = st.statusPassive(index);
            String key = groupKey(ir, st.statusId(index)) + (passive ? "|passive" : "|active");
            groups.computeIfAbsent(key, ignored -> new ArrayList<>())
                    .add(new ResolvedSlot(
                            index,
                            st.statusId(index),
                            ir,
                            st.statusValue(index),
                            st.statusRemaining(index),
                            st.statusExitCond(index),
                            passive));
        }

        List<ResolvedSlot> selected = new ArrayList<>();
        for (List<ResolvedSlot> group : groups.values()) {
            if (group.size() == 1) {
                selected.add(group.getFirst());
                continue;
            }
            boolean passive = group.getFirst().passive();
            boolean forcedOne = false;
            boolean critDamage = false;
            for (int index = 0; index < group.size(); index++) {
                SpecialStatusIr ir = group.get(index).ir();
                forcedOne |= ir.forcedOne();
                critDamage |= isCriticalDamageUp(ir.type(), ir.limitCategory());
            }
            int cap = forcedOne ? 1 : (passive && critDamage ? Integer.MAX_VALUE : MAX_LAYERS);
            List<ResolvedSlot> ordered = new ArrayList<>(group);
            ordered.sort(SLOT_PRIORITY);
            for (int cursor = 0; cursor < ordered.size() && cursor < cap; cursor++) {
                selected.add(ordered.get(cursor));
            }
        }
        return selected;
    }

    private static void resolveZone(StatusCatalog catalog, MutableBattleState st, Accumulator accumulator) {
        // 全局唯一槽：取池中最后一条领域记录作为当前生效领域。
        if (st.statusCount() == 0) {
            return;
        }
        ResolvedSlot latest = null;
        for (int index = 0; index < st.statusCount(); index++) {
            SpecialStatusIr ir = catalog.findById(st.statusId(index)).orElse(null);
            if (!isZone(ir, ir == null ? "" : ir.limitCategory())) {
                continue;
            }
            latest = new ResolvedSlot(
                    index,
                    st.statusId(index),
                    ir,
                    st.statusValue(index),
                    st.statusRemaining(index),
                    st.statusExitCond(index),
                    st.statusPassive(index));
        }
        if (latest != null) {
            String type = latest.ir().type();
            accumulator.zone = type.isEmpty() ? latest.ir().label() : type;
            accumulator.zoneMultiplier = latest.value() > 0.0 ? latest.value() : 1.0;
            accumulator.zoneElement = st.zoneElement();
        }
    }

    /** 放大器结算结果：倍率与额外持续回合。 */
    public record AmplifierEffect(double valueMultiplier, int extraTurns) {
    }

    /**
     * 计算并按需消耗施法者身上的 {@code COUNT} 型增益/减益放大器。
     */
    public static AmplifierEffect consumeAndComputeAmplifier(
            BattleContext ctx,
            MutableBattleState st,
            int ownerIndex,
            boolean isAttackBuff,
            boolean isDefenseDebuff,
            boolean isAnyDebuff) {
        if (ownerIndex < 0 || st.statusCount() == 0) {
            return new AmplifierEffect(1.0, 0);
        }
        StatusCatalog catalog = ctx.statusCatalog();
        double bonus = 0.0;
        int extraTurns = 0;
        List<Integer> consumedCountSlots = new ArrayList<>();
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) != ownerIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.findById(st.statusId(index)).orElse(null);
            if (ir == null) {
                continue;
            }
            String type = ir.type();
            boolean matched = false;
            if (isAttackBuff && (GIVE_ATTACK_BUFF_UP.equals(type) || GIVE_ATTACK_BUFF_UP_FRONT.equals(type))) {
                bonus += st.statusValue(index);
                matched = true;
            } else if (isDefenseDebuff && GIVE_DEFENSE_DEBUFF_UP.equals(type)) {
                bonus += st.statusValue(index);
                matched = true;
            } else if (isAnyDebuff && GIVE_DEBUFF_UP.equals(type)) {
                bonus += st.statusValue(index);
                matched = true;
            } else if (isAnyDebuff && GIVE_DEBUFF_TURN_UP.equals(type)) {
                extraTurns += Math.max(0, (int) Math.round(st.statusValue(index)));
                matched = true;
            }
            if (matched && st.statusExitCond(index) == COUNT_ORDINAL) {
                consumedCountSlots.add(index);
            }
        }
        for (int cursor = consumedCountSlots.size() - 1; cursor >= 0; cursor--) {
            decay(st, consumedCountSlots.get(cursor));
        }
        return new AmplifierEffect(1.0 + Math.max(0.0, bonus), extraTurns);
    }

    /** 判断状态池中当前是否存在不可覆盖的领域。 */
    public static boolean hasUnoverwritableZone(BattleContext ctx, MutableBattleState st) {
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = 0; index < st.statusCount(); index++) {
            if (isPoolZone(catalog, st, index)) {
                SpecialStatusIr ir = catalog.findById(st.statusId(index)).orElse(null);
                if (ir != null && isUnoverwritable(ir)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 编码浮游炮连击档位到单个 double：整数部分为 hit 数，小数部分为档位倍率（0.50/0.25/0.12/0.06）。 */
    public static double encodeFunnelValue(int hits, double tierRatio) {
        double tag;
        if (tierRatio >= 0.40) {
            tag = 0.50;
        } else if (tierRatio >= 0.20) {
            tag = 0.25;
        } else if (tierRatio >= 0.09) {
            tag = 0.12;
        } else {
            tag = 0.06;
        }
        return Math.max(0, hits) + tag;
    }

    /**
     * 攻击者自身状态映射。
     *
     * <p>连击约定：主动连击累加到 {@code bigChain}，被动连击累加到 {@code smallChain}。</p>
     */
    private static void mapAttackerSlot(Accumulator accumulator, ResolvedSlot slot, boolean normalAttack) {
        SpecialStatusIr ir = slot.ir();
        String type = ir.type();
        String limitCategory = ir.limitCategory();
        double value = slot.value();
        boolean passive = slot.passive();

        if (isAttackUp(type, limitCategory)) {
            if (!attackUpEffective(type, normalAttack)) {
                return;
            }
            if (passive) {
                accumulator.passiveAtk += value;
            } else if (value > 0.0) {
                accumulator.buffs.add(buffRow(displayName(ir, slot.statusId()), value));
            }
            return;
        }
        if (isCriticalDamageUp(type, limitCategory)) {
            accumulator.extraCritDmg += value;
            return;
        }
        if (CRITICAL_RATE_UP.equals(type) || CRITICAL_RATE_UP.equals(limitCategory)) {
            accumulator.critRateBonus += value;
            if (accumulator.critRateBonus >= 100.0) {
                accumulator.forceCrit = true;
            }
            return;
        }
        if (FUNNEL.equals(type) || FUNNEL.equals(limitCategory)) {
            int hits = Math.max(0, (int) Math.floor(value + 1e-9));
            double frac = value - hits;
            if (frac < 0.01) {
                // 兼容历史整数写入：主动归为 bigChain，被动归为 smallChain。
                if (passive) {
                    accumulator.smallChain += hits;
                } else {
                    accumulator.bigChain += hits;
                }
            } else if (frac >= 0.40) {
                accumulator.superChain += hits;
            } else if (frac >= 0.20) {
                accumulator.bigChain += hits;
            } else if (frac >= 0.09) {
                accumulator.midChain += hits;
            } else {
                accumulator.smallChain += hits;
            }
            return;
        }
        if (MIND_EYE.equals(type) || MIND_EYE.equals(limitCategory)) {
            accumulator.mindEye = true;
            accumulator.mindEyeBonus = Math.max(accumulator.mindEyeBonus, value);
            return;
        }
        if (BUFF_CHARGE.equals(type) || CHARGE.equals(type)) {
            accumulator.charged = true;
            accumulator.chargeBonus = Math.max(accumulator.chargeBonus, value);
            accumulator.critRateBonus += DEFAULT_CHARGE_CRIT_RATE_BONUS;
            if (accumulator.critRateBonus >= 100.0) {
                accumulator.forceCrit = true;
            }
            return;
        }
        if (DAMAGE_RATE_UP_TYPES.contains(type) || DAMAGE_RATE_UP_LIMIT.equals(limitCategory)) {
            accumulator.breakRateBonus += value;
            return;
        }
        if (OD_RISE.equals(type)
                || OD_RISE_INCLUDE_NORMAL.equals(type)
                || OD_RISE_LIMIT.equals(limitCategory)) {
            if (odRiseEffective(type, normalAttack)) {
                accumulator.odRiseBonus += value;
            }
            return;
        }
        if (WHITE_BONUS_TYPES.contains(type)) {
            accumulator.whiteBonus += value;
        }
    }

    /**
     * 敌方目标状态映射。
     */
    private static void mapEnemySlot(Accumulator accumulator, ResolvedSlot slot) {
        SpecialStatusIr ir = slot.ir();
        String type = ir.type();
        String limitCategory = ir.limitCategory();
        double value = slot.value();

        if (DEFENSE_DOWN.equals(type) || DEFENSE_DOWN.equals(limitCategory)) {
            if (slot.passive()) {
                accumulator.passiveDef += value;
            } else if (value > 0.0) {
                accumulator.debuffs.add(debuffRow(displayName(ir, slot.statusId()), value));
            }
            return;
        }
        if (FRAGILE.equals(type)
                || RESIST_DOWN.equals(type)
                || FRAGILE.equals(limitCategory)
                || RESIST_DOWN.equals(limitCategory)) {
            if (value > 0.0) {
                accumulator.weaknesses.add(debuffRow(displayName(ir, slot.statusId()), value));
            }
            return;
        }
        if (DAMAGE_RATE_RESIST_DOWN.equals(type)) {
            accumulator.breakRateBonus += value;
            return;
        }
        if (DAMAGE_RATE_RESIST_UP.equals(type)) {
            accumulator.breakRateBonus -= value;
        }
    }

    private static String groupKey(SpecialStatusIr ir, int statusId) {
        String limitCategory = ir.limitCategory();
        return limitCategory.isEmpty() ? "ID:" + statusId : "LC:" + limitCategory;
    }

    private static boolean isAttackUp(String type, String limitCategory) {
        return ATTACK_UP_LIMIT.equals(limitCategory) || ATTACK_UP_TYPES.contains(type);
    }

    private static boolean attackUpEffective(String type, boolean normalAttack) {
        if (ATTACK_UP_ONLY_NORMAL.equals(type)) {
            return normalAttack;
        }
        if (ATTACK_UP_INCLUDE_NORMAL.equals(type)) {
            return true;
        }
        return !normalAttack;
    }

    private static boolean odRiseEffective(String type, boolean normalAttack) {
        if (OD_RISE_INCLUDE_NORMAL.equals(type)) {
            return true;
        }
        return !normalAttack;
    }

    private static boolean isCriticalDamageUp(String type, String limitCategory) {
        return CRITICAL_DAMAGE_UP.equals(type) || CRITICAL_DAMAGE_UP.equals(limitCategory);
    }

    /**
     * 领域判定：目录分类为空且类型为 Zone / *Zone / *Territory，避免误判 ZoneUp 等增益状态。
     */
    private static boolean isZoneIr(SpecialStatusIr ir) {
        if (ir == null || !ir.category().isEmpty()) {
            return false;
        }
        String type = ir.type();
        return ZONE_LIMIT_CATEGORY.equals(type) || type.endsWith("Zone") || type.endsWith("Territory");
    }

    private static boolean isZone(SpecialStatusIr ir, String effectiveLimitCategory) {
        return isZoneIr(ir)
                || ZONE_LIMIT_CATEGORY.equals(effectiveLimitCategory)
                || TERRITORY_LIMIT_CATEGORY.equals(effectiveLimitCategory);
    }

    /**
     * 判断状态池中某个槽位是否为领域槽。
     */
    private static boolean isPoolZone(StatusCatalog catalog, MutableBattleState st, int index) {
        SpecialStatusIr ir = catalog.findById(st.statusId(index)).orElse(null);
        return isZone(ir, ir == null ? "" : ir.limitCategory());
    }

    private static boolean isUnoverwritable(SpecialStatusIr ir) {
        return ir.type().contains(UNOVERWRITABLE_MARK)
                || ir.type().contains(IMMUTABLE_MARK)
                || ir.label().contains(UNOVERWRITABLE_MARK)
                || ir.label().contains(IMMUTABLE_MARK);
    }

    private static String displayName(SpecialStatusIr ir, int statusId) {
        if (!ir.label().isEmpty()) {
            return ir.label();
        }
        if (!ir.type().isEmpty()) {
            return ir.type();
        }
        return "status-" + statusId;
    }

    /**
     * 构造一条攻击增益行；levelScale = 0.98 + 0.02 * 1 = 1.0，因此 finalPower 恒等于 value。
     */
    private static BuffSkillInput buffRow(String name, double value) {
        return new BuffSkillInput(name, value, 0.0, 0.0, 0.0, 0, 1, 1.0, 1, false);
    }

    /**
     * 构造一条减防 / 脆弱行；minScale = 0.95 + 0.05 * 1 = 1.0，因此 finalPower 恒等于 value。
     */
    private static DebuffSkillInput debuffRow(String name, double value) {
        return new DebuffSkillInput(name, value, value, 0.0, 0.0, 0.0, 0, 1, 1.0, 1);
    }

    /** 状态池中一条已完成目录解析的记录。 */
    private record ResolvedSlot(
            int index,
            int statusId,
            SpecialStatusIr ir,
            double value,
            int remaining,
            int exitCond,
            boolean passive) {
    }

    /** 单次修正量聚合的局部累加器，不属于引擎实例状态。 */
    private static final class Accumulator {

        private final List<BuffSkillInput> buffs = new ArrayList<>();
        private final List<DebuffSkillInput> debuffs = new ArrayList<>();
        private final List<DebuffSkillInput> weaknesses = new ArrayList<>();
        private double passiveAtk;
        private double passiveDef;
        private double extraCritDmg;
        private double critRateBonus;
        private boolean forceCrit;
        private int superChain;
        private int bigChain;
        private int midChain;
        private int smallChain;
        private boolean mindEye;
        private double mindEyeBonus;
        private boolean charged;
        private double chargeBonus;
        private double breakRateBonus;
        private double whiteBonus;
        private double odRiseBonus;
        private String zone = BattleDslState.NO_ZONE;
        private double zoneMultiplier = 1.0;
        private String zoneElement = "";
    }
}
