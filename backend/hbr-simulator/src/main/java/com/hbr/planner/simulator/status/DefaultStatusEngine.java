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
import com.hbr.planner.simulator.SynchroConfig;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import java.util.ArrayList;
import java.util.Arrays;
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

    /** 敌方承伤上限保护的类型名。 */
    private static final String TAKEN_DAMAGE_LIMIT = "TakenDamageLimit";

    /** 敌方承伤上限保护在编译目录中的固定状态 ID。 */
    private static final int TAKEN_DAMAGE_LIMIT_STATUS_ID = 244000112;

    /** 防御辅助类状态的编译目录固定 ID，供空目录或兜底解析使用。 */
    private static final int DEFENSE_UP_STATUS_ID = 244000004;
    private static final int DEFENSE_UP_PER_TOKEN_STATUS_ID = 244000028;
    private static final int DEFENSE_UP_FROM_ENEMY_GROUP_STATUS_ID = 244000040;
    private static final int DEFENSE_UP_FROM_PROVOKE_STATUS_ID = 244000077;
    private static final int PROVOKE_STATUS_ID = 244000012;
    private static final int INVINCIBLE_STATUS_ID = 244000015;
    private static final int SUPER_ILLUSION_STATUS_ID = 244000029;
    private static final int SUPER_AVOIDANCE_STATUS_ID = 244000037;
    private static final int IMMORTALITY_STATUS_ID = 244000056;
    private static final int COVER_STATUS_ID = 244000057;
    private static final int IMMORTALITY_DP_STATUS_ID = 244000071;
    private static final int SUPER_COVER_STATUS_ID = 244000100;
    private static final int DEBUFF_GUARD_STATUS_ID = 244000111;
    private static final int BREAK_GUARD_STATUS_ID = 244000114;
    private static final int DODGE_STATUS_ID = 244000122;
    private static final int BARRIER_STATUS_ID = 244000184;
    private static final int EA_GUARD_STATUS_ID = 244000211;

    private static final String TYPE_PROVOKE = "Provoke";
    private static final String TYPE_INVINCIBLE = "Invincible";
    private static final String TYPE_SUPER_ILLUSION = "SuperIllusion";
    private static final String TYPE_SUPER_AVOIDANCE = "SuperAvoidance";
    private static final String TYPE_IMMORTALITY = "Immortality";
    private static final String TYPE_COVER = "Cover";
    private static final String TYPE_IMMORTALITY_DP = "ImmortalityDp";
    private static final String TYPE_SUPER_COVER = "SuperCover";
    private static final String TYPE_DEBUFF_GUARD = "DebuffGuard";
    private static final String TYPE_BREAK_GUARD = "BreakGuard";
    private static final String TYPE_DODGE = "Dodge";
    private static final String TYPE_BARRIER = "Barrier";
    private static final String TYPE_EA_GUARD = "EAGuard";
    private static final String TYPE_DEFENSE_UP_PREFIX = "DefenseUp";

    /** 按受击免伤消耗优先级排列的防御类型。 */
    private static final String[] PREVENTED_HIT_CONSUME_PRIORITY = {
        TYPE_SUPER_ILLUSION,
        TYPE_DODGE,
        TYPE_SUPER_AVOIDANCE,
        TYPE_EA_GUARD,
        TYPE_INVINCIBLE
    };

    /** 神威状态下技能攻击自带的连击 hit 数。 */
    private static final int DIVINE_MIGHT_FUNNEL_HITS = 3;

    /** 神威状态下技能攻击自带连击的档位倍率，总强度为 3 * 0.25 = 0.75。 */
    private static final double DIVINE_MIGHT_FUNNEL_RATIO = 0.25;

    private static final int COUNT_ORDINAL = EffectExitCond.COUNT.ordinal();
    private static final int PLAYER_TURN_END_ORDINAL = EffectExitCond.PLAYER_TURN_END.ordinal();
    private static final int ENEMY_TURN_START_ORDINAL = EffectExitCond.ENEMY_TURN_START.ordinal();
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
    private static final String OD_RISE_BY_HIT = "OverDrivePointUpByHit";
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

        // Barrier 在编译数据中与 DefenseUp 共享 limitCategory="DefenseUp"，不可混组或被两层上限截断。
        boolean barrier = effectiveId == BARRIER_STATUS_ID
                || (ir != null && TYPE_BARRIER.equals(ir.type()))
                || TYPE_BARRIER.equals(application.statusLabel())
                || (LABEL_PREFIX + TYPE_BARRIER).equals(application.statusLabel());
        st.addStatus(
                effectiveId,
                application.value(),
                application.remaining(),
                application.ownerIndex(),
                application.targetIndex(),
                application.passive(),
                application.exitCond());
        if (!barrier
                && !effectiveLimitCategory.isEmpty()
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

        boolean normalAttack = profile != null && profile.isNormalAttack();
        boolean validAttacker = attackerIndex >= 0 && attackerIndex < ctx.partySize();
        boolean divineMight = !normalAttack && validAttacker && st.divineMightMode(attackerIndex);
        int markLevel = validAttacker ? st.maxElementMark(attackerIndex) : 0;
        boolean synchroBurst = ctx.isSynchroMember(attackerIndex) && st.synchroBurstActive();

        if (st.statusCount() == 0 && !divineMight && markLevel <= 0 && !synchroBurst) {
            return EMPTY_MODIFIER_SNAPSHOT;
        }

        Accumulator accumulator = new Accumulator();
        if (st.statusCount() > 0) {
            StatusCatalog catalog = ctx.statusCatalog();
            int enemyTargetIndex = (profile != null && BattleRuntimeState.isEnemyTarget(profile.targetIndex()))
                    ? profile.targetIndex()
                    : BattleRuntimeState.ENEMY_TARGET_INDEX;

            resolveZone(catalog, st, accumulator);
            // 若攻击方配置了快捷 OD 耳环，则跳过状态池中 DRIVE 耳环被动（OverDrivePointUpByHit），防重复叠加。
            boolean skipOdRiseByHit = validAttacker
                    && ctx.party().get(attackerIndex).equipment().odEarringPercent() > 0.0;
            for (ResolvedSlot slot : selectSlots(catalog, st, attackerIndex)) {
                mapAttackerSlot(accumulator, slot, normalAttack, skipOdRiseByHit);
            }
            for (ResolvedSlot slot : selectSlots(catalog, st, enemyTargetIndex)) {
                mapEnemySlot(accumulator, slot);
            }
        }

        if (divineMight) {
            applyDivineMightFunnel(accumulator);
        }

        // 五属性印记阶梯加成（取当前最高印记等级）。
        if (markLevel >= 1 && !normalAttack) {
            accumulator.passiveAtk += 30.0;
        }
        // 印记 Lv2：所受伤害 -10%（已由 incomingDefenseFor 启用并返回 mark=true）。
        if (markLevel >= 3 && !normalAttack) {
            // 破坏率加成与 AttackHitResolver.otherDr / NECKLACE_BONUS 一致，采用小数单位。
            accumulator.breakRateBonus += 0.10;
        }
        if (markLevel >= 4) {
            accumulator.critRateBonus += 30.0;
            if (accumulator.critRateBonus >= 100.0) {
                accumulator.forceCrit = true;
            }
        }
        if (markLevel >= 5) {
            accumulator.extraCritDmg += 30.0;
        }

        // 部队同步率爆裂状态：强制暴击并额外提供 +30% 暴击伤害。
        if (synchroBurst) {
            accumulator.forceCrit = true;
            accumulator.extraCritDmg += SynchroConfig.BURST_CRIT_DAMAGE_BONUS;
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
                accumulator.zoneElement,
                accumulator.takenDamageLimit);
    }

    /**
     * 神威「单独发动」连击结算：主动浮游炮总强度不足 0.75 时整体替换为自带的大连击 3 回，
     * 强度已达或超过 0.75 时保留原有主动连击；被动连击始终保留。
     */
    private static void applyDivineMightFunnel(Accumulator accumulator) {
        double totalActiveScore = accumulator.activeSuperChain * 0.50
                + accumulator.activeBigChain * 0.25
                + accumulator.activeMidChain * 0.12
                + accumulator.activeSmallChain * 0.06;
        if (totalActiveScore >= DIVINE_MIGHT_FUNNEL_HITS * DIVINE_MIGHT_FUNNEL_RATIO - 1e-9) {
            return;
        }
        accumulator.superChain -= accumulator.activeSuperChain;
        accumulator.bigChain -= accumulator.activeBigChain;
        accumulator.midChain -= accumulator.activeMidChain;
        accumulator.smallChain -= accumulator.activeSmallChain;
        accumulator.bigChain += DIVINE_MIGHT_FUNNEL_HITS;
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
        if (st.statusCount() == 0) {
            return;
        }
        int enemyTargetIndex = BattleRuntimeState.isEnemyTarget(profile.targetIndex())
                ? profile.targetIndex()
                : BattleRuntimeState.ENEMY_TARGET_INDEX;
        StatusCatalog catalog = ctx.statusCatalog();
        boolean divineMightActive = st.divineMightMask() != 0;
        boolean hasCustomTakenDamageLimit = catalog.hasCustomTakenDamageLimit();
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            if (st.statusExitCond(index) != COUNT_ORDINAL) {
                continue;
            }
            int target = st.statusTarget(index);
            if (target != attackerIndex && target != enemyTargetIndex) {
                continue;
            }
            // 承伤上限保护只在触发 LIMIT CRASH! 时由 consumeTakenDamageLimit 扣减；神威目标身上的主动增益冻结。
            int statusId = st.statusId(index);
            boolean takenDamageLimit = statusId == TAKEN_DAMAGE_LIMIT_STATUS_ID
                    || (hasCustomTakenDamageLimit && isTakenDamageLimit(catalog, st, index));
            if (takenDamageLimit) {
                continue;
            }
            if (divineMightActive && isDivineMightFrozenBuff(ctx, catalog, st, index)) {
                continue;
            }
            decay(st, index);
        }
    }

    @Override
    public void onAdditionalEnemyHit(
            BattleContext ctx,
            MutableBattleState st,
            int enemyTargetIndex) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        if (st.statusCount() == 0 || !BattleRuntimeState.isEnemyTarget(enemyTargetIndex)) {
            return;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        boolean hasCustomTakenDamageLimit = catalog.hasCustomTakenDamageLimit();
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            if (st.statusExitCond(index) != COUNT_ORDINAL) {
                continue;
            }
            if (st.statusTarget(index) != enemyTargetIndex) {
                continue;
            }
            int statusId = st.statusId(index);
            boolean takenDamageLimit = statusId == TAKEN_DAMAGE_LIMIT_STATUS_ID
                    || (hasCustomTakenDamageLimit && isTakenDamageLimit(catalog, st, index));
            if (takenDamageLimit) {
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
        boolean divineMightActive = st.divineMightMask() != 0;
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            if (st.statusExitCond(index) != PLAYER_TURN_END_ORDINAL) {
                continue;
            }
            // 神威目标身上的 5 类主动增益在任意回合类型下均冻结，不随回合结束衰减。
            if (divineMightActive && isDivineMightFrozenBuff(ctx, catalog, st, index)) {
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
    public void onEnemyTurnStart(BattleContext ctx, MutableBattleState st) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        if (st.statusCount() == 0) {
            return;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            if (st.statusExitCond(index) != ENEMY_TURN_START_ORDINAL) {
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

    /**
     * 汇总指定我方成员当前的承伤防御快照（含印记 Lv2 减伤、独立加防百分比与防御辅助状态）。
     *
     * <p>采集 {@code extraDefUpPercents} 时严格排除 {@code Barrier}（二者共享 {@code limitCategory="DefenseUp"}），
     * 仅采集类型以 {@code DefenseUp} 开头且数值为正的百分比减伤。</p>
     */
    public IncomingDefenseProfile incomingDefenseFor(
            BattleContext ctx, MutableBattleState st, int memberIndex) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        if (memberIndex < 0 || memberIndex >= ctx.partySize()) {
            return IncomingDefenseProfile.EMPTY;
        }
        boolean mark = st.maxElementMark(memberIndex) >= 2;
        if (st.statusCount() == 0) {
            return mark
                    ? new IncomingDefenseProfile(
                            true, IncomingDefenseProfile.EMPTY_PERCENTS,
                            false, false, false, false, 0.0,
                            false, false, false, false, false,
                            false, false, false)
                    : IncomingDefenseProfile.EMPTY;
        }

        StatusCatalog catalog = ctx.statusCatalog();
        double[] defUpBuf = null;
        int defUpCount = 0;
        boolean invincible = false;
        boolean dodge = false;
        boolean superAvoidance = false;
        boolean superIllusion = false;
        double barrierAmount = 0.0;
        boolean immortality = false;
        boolean immortalityDp = false;
        boolean breakGuard = false;
        boolean eaGuard = false;
        boolean debuffGuard = false;
        boolean provoke = false;
        boolean cover = false;
        boolean superCover = false;

        int statusCount = st.statusCount();
        for (int index = 0; index < statusCount; index++) {
            if (st.statusTarget(index) != memberIndex) {
                continue;
            }
            String type = resolveDefenseType(catalog, st.statusId(index));
            if (type.isEmpty()) {
                continue;
            }
            double value = st.statusValue(index);
            if (TYPE_BARRIER.equals(type)) {
                if (value > 0.0) {
                    barrierAmount += value;
                }
                continue;
            }
            if (type.startsWith(TYPE_DEFENSE_UP_PREFIX)) {
                if (value > 0.0) {
                    if (defUpBuf == null) {
                        defUpBuf = new double[4];
                    } else if (defUpCount == defUpBuf.length) {
                        defUpBuf = Arrays.copyOf(defUpBuf, defUpBuf.length * 2);
                    }
                    defUpBuf[defUpCount++] = value;
                }
                continue;
            }
            switch (type) {
                case TYPE_INVINCIBLE -> invincible = true;
                case TYPE_DODGE -> dodge = true;
                case TYPE_SUPER_AVOIDANCE -> superAvoidance = true;
                case TYPE_SUPER_ILLUSION -> superIllusion = true;
                case TYPE_IMMORTALITY -> immortality = true;
                case TYPE_IMMORTALITY_DP -> immortalityDp = true;
                case TYPE_BREAK_GUARD -> breakGuard = true;
                case TYPE_EA_GUARD -> eaGuard = true;
                case TYPE_DEBUFF_GUARD -> debuffGuard = true;
                case TYPE_PROVOKE -> provoke = true;
                case TYPE_COVER -> cover = true;
                case TYPE_SUPER_COVER -> superCover = true;
                default -> {
                    // 非承伤防御相关状态跳过。
                }
            }
        }

        if (!mark
                && defUpCount == 0
                && !invincible
                && !dodge
                && !superAvoidance
                && !superIllusion
                && barrierAmount == 0.0
                && !immortality
                && !immortalityDp
                && !breakGuard
                && !eaGuard
                && !debuffGuard
                && !provoke
                && !cover
                && !superCover) {
            return IncomingDefenseProfile.EMPTY;
        }
        double[] extraDefUpPercents = defUpCount == 0
                ? IncomingDefenseProfile.EMPTY_PERCENTS
                : Arrays.copyOf(defUpBuf, defUpCount);
        return new IncomingDefenseProfile(
                mark,
                extraDefUpPercents,
                invincible,
                dodge,
                superAvoidance,
                superIllusion,
                barrierAmount,
                immortality,
                immortalityDp,
                breakGuard,
                eaGuard,
                debuffGuard,
                provoke,
                cover,
                superCover);
    }

    /**
     * 查找前排存活且持有生效 {@code PROVOKE} 的成员索引（按前排顺序）；无则返回 {@code -1}。
     */
    public int findProvokeTarget(BattleContext ctx, MutableBattleState st) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        int statusCount = st.statusCount();
        if (statusCount == 0) {
            return -1;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        int partySize = ctx.partySize();
        int frontSlots = Math.min(BattleRuntimeState.FRONT_SLOTS, partySize);
        int bestPos = frontSlots;
        int bestMember = -1;
        // 单次遍历状态池，避免按前排槽位外层循环重复扫描状态与查表。
        for (int index = 0; index < statusCount; index++) {
            int target = st.statusTarget(index);
            if (target < 0 || target >= partySize || st.hp(target) <= 0.0) {
                continue;
            }
            if (!TYPE_PROVOKE.equals(resolveDefenseType(catalog, st.statusId(index)))) {
                continue;
            }
            for (int pos = 0; pos < bestPos; pos++) {
                if (st.order(pos) == target) {
                    bestPos = pos;
                    bestMember = target;
                    break;
                }
            }
            if (bestPos == 0) {
                return bestMember;
            }
        }
        return bestMember;
    }

    /**
     * 查找可为原目标代为承伤的存活援护成员索引（排除原目标自身）；无则返回 {@code -1}。
     *
     * <p>优先级：先按前排→后排顺序查找持有 {@code SUPER_COVER} 的存活成员（群体/单体均可）；
     * 若为单体攻击（{@code !isAllTarget}），再按前排→后排顺序查找持有 {@code COVER} 的存活成员。</p>
     */
    public int findCoverTarget(
            BattleContext ctx, MutableBattleState st, int originalTargetIndex, boolean isAllTarget) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        int statusCount = st.statusCount();
        if (statusCount == 0) {
            return -1;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        int partySize = ctx.partySize();
        int bestSuperPos = partySize;
        int bestSuperMember = -1;
        int bestCoverPos = partySize;
        int bestCoverMember = -1;
        // 单次遍历状态池同时筛选 SUPER_COVER 与 COVER，避免最多 12 次重复扫描。
        for (int index = 0; index < statusCount; index++) {
            int target = st.statusTarget(index);
            if (target < 0 || target >= partySize || target == originalTargetIndex || st.hp(target) <= 0.0) {
                continue;
            }
            String type = resolveDefenseType(catalog, st.statusId(index));
            boolean isSuper = TYPE_SUPER_COVER.equals(type);
            if (!isSuper && (isAllTarget || !TYPE_COVER.equals(type))) {
                continue;
            }
            int limit = isSuper ? bestSuperPos : bestCoverPos;
            for (int pos = 0; pos < limit; pos++) {
                if (st.order(pos) == target) {
                    if (isSuper) {
                        bestSuperPos = pos;
                        bestSuperMember = target;
                    } else {
                        bestCoverPos = pos;
                        bestCoverMember = target;
                    }
                    break;
                }
            }
            if (bestSuperPos == 0) {
                return bestSuperMember;
            }
        }
        return bestSuperMember >= 0 ? bestSuperMember : bestCoverMember;
    }

    /**
     * 结算单次受击后的防御消耗：
     * <ul>
     *   <li>若本次命中被回避/幻影/EA 守护/无敌拦截，按优先级消耗 1 次 {@code COUNT} 型对应状态；
     *       回合制状态保留其剩余回合，不被单次受击误删。</li>
     *   <li>若消耗了护盾量（{@code barrierConsumed > 0}），按状态池顺序从 {@code Barrier} 扣减并移除耗尽条目。</li>
     * </ul>
     */
    public void consumeIncomingHitDefenses(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            boolean hitPreventedByDodgeOrIllusionOrEa,
            double barrierConsumed) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        if (st.statusCount() == 0 || memberIndex < 0 || memberIndex >= ctx.partySize()) {
            return;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        if (hitPreventedByDodgeOrIllusionOrEa) {
            for (String type : PREVENTED_HIT_CONSUME_PRIORITY) {
                int slot = findCountStatusSlot(catalog, st, memberIndex, type);
                if (slot >= 0) {
                    decay(st, slot);
                    break;
                }
            }
        }
        if (barrierConsumed > 0.0) {
            double remainingToConsume = barrierConsumed;
            int index = 0;
            while (index < st.statusCount() && remainingToConsume > 1e-9) {
                if (st.statusTarget(index) != memberIndex
                        || !TYPE_BARRIER.equals(resolveDefenseType(catalog, st.statusId(index)))) {
                    index++;
                    continue;
                }
                double available = st.statusValue(index);
                if (available <= 0.0) {
                    st.removeStatus(index);
                    continue;
                }
                double used = Math.min(available, remainingToConsume);
                double left = available - used;
                remainingToConsume -= used;
                if (left <= 1e-9) {
                    st.removeStatus(index);
                } else {
                    st.updateStatus(index, left, st.statusRemaining(index));
                    index++;
                }
            }
        }
    }

    /**
     * 尝试为指定目标消耗一次 {@code DebuffGuard} 以拦截减益施加。
     *
     * <p>若存在按次（{@code COUNT}）型 {@code DebuffGuard}，则递减其剩余次数并在归零时移除；
     * 若仅存在回合制/永续型 {@code DebuffGuard}，则在有效期内直接拦截且不提前移除。</p>
     *
     * @return {@code true} 表示成功拦截此次减益施加
     */
    public boolean tryConsumeDebuffGuard(BattleContext ctx, MutableBattleState st, int targetIndex) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        if (st.statusCount() == 0) {
            return false;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        int countSlot = findCountStatusSlot(catalog, st, targetIndex, TYPE_DEBUFF_GUARD);
        if (countSlot >= 0) {
            decay(st, countSlot);
            return true;
        }
        return hasDefenseStatus(catalog, st, targetIndex, TYPE_DEBUFF_GUARD);
    }

    private static boolean hasDefenseStatus(
            StatusCatalog catalog, MutableBattleState st, int targetIndex, String type) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) == targetIndex
                    && type.equals(resolveDefenseType(catalog, st.statusId(index)))) {
                return true;
            }
        }
        return false;
    }

    private static int findCountStatusSlot(
            StatusCatalog catalog, MutableBattleState st, int targetIndex, String type) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) == targetIndex
                    && st.statusExitCond(index) == COUNT_ORDINAL
                    && type.equals(resolveDefenseType(catalog, st.statusId(index)))) {
                return index;
            }
        }
        return -1;
    }

    private static String resolveDefenseType(StatusCatalog catalog, int statusId) {
        String cached = catalog.cachedDefenseType(statusId);
        if (cached != null) {
            return cached;
        }
        // 目录未命中防御类型时，仅回退匹配固定内置防御 ID；避免对普通增减益执行 Optional/HashMap 查询。
        if (statusId < DEFENSE_UP_STATUS_ID || statusId > EA_GUARD_STATUS_ID) {
            return "";
        }
        return switch (statusId) {
            case DEFENSE_UP_STATUS_ID -> "DefenseUp";
            case DEFENSE_UP_PER_TOKEN_STATUS_ID -> "DefenseUpPerToken";
            case DEFENSE_UP_FROM_ENEMY_GROUP_STATUS_ID -> "DefenseUpFromEnemyGroup";
            case DEFENSE_UP_FROM_PROVOKE_STATUS_ID -> "DefenseUpFromProvoke";
            case PROVOKE_STATUS_ID -> TYPE_PROVOKE;
            case INVINCIBLE_STATUS_ID -> TYPE_INVINCIBLE;
            case SUPER_ILLUSION_STATUS_ID -> TYPE_SUPER_ILLUSION;
            case SUPER_AVOIDANCE_STATUS_ID -> TYPE_SUPER_AVOIDANCE;
            case IMMORTALITY_STATUS_ID -> TYPE_IMMORTALITY;
            case COVER_STATUS_ID -> TYPE_COVER;
            case IMMORTALITY_DP_STATUS_ID -> TYPE_IMMORTALITY_DP;
            case SUPER_COVER_STATUS_ID -> TYPE_SUPER_COVER;
            case DEBUFF_GUARD_STATUS_ID -> TYPE_DEBUFF_GUARD;
            case BREAK_GUARD_STATUS_ID -> TYPE_BREAK_GUARD;
            case DODGE_STATUS_ID -> TYPE_DODGE;
            case BARRIER_STATUS_ID -> TYPE_BARRIER;
            case EA_GUARD_STATUS_ID -> TYPE_EA_GUARD;
            default -> "";
        };
    }

    private static boolean isBarrier(SpecialStatusIr ir, int statusId, String statusLabel) {
        return (ir != null && TYPE_BARRIER.equals(ir.type()))
                || statusId == BARRIER_STATUS_ID
                || TYPE_BARRIER.equals(statusLabel)
                || (LABEL_PREFIX + TYPE_BARRIER).equals(statusLabel);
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

    @Override
    public boolean consumeTakenDamageLimit(
            BattleContext ctx, MutableBattleState st, int enemyTargetIndex) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        StatusCatalog catalog = ctx.statusCatalog();
        int bestIndex = -1;
        double bestValue = 0.0;
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) != enemyTargetIndex || !isTakenDamageLimit(catalog, st, index)) {
                continue;
            }
            double value = st.statusValue(index);
            if (value <= 0.0) {
                continue;
            }
            if (bestIndex == -1 || value < bestValue) {
                bestIndex = index;
                bestValue = value;
            }
        }
        if (bestIndex == -1) {
            return false;
        }
        decay(st, bestIndex);
        return true;
    }

    /**
     * 判断状态池中某个槽位是否为承伤上限保护（按固定状态 ID 或目录类型判定）。
     */
    private static boolean isTakenDamageLimit(StatusCatalog catalog, MutableBattleState st, int index) {
        int statusId = st.statusId(index);
        if (statusId == TAKEN_DAMAGE_LIMIT_STATUS_ID) {
            return true;
        }
        SpecialStatusIr ir = catalog.findById(statusId).orElse(null);
        return ir != null && TAKEN_DAMAGE_LIMIT.equals(ir.type());
    }

    /**
     * 判断状态池中某个槽位是否为神威目标身上需要冻结的主动增益。
     *
     * <p>仅冻结攻击提升、浮游炮、暴击率提升、暴击伤害提升与心眼五类主动增益；
     * 被动增益、充能类状态、敌方状态以及非神威队员的状态均不在冻结范围内。</p>
     */
    private static boolean isDivineMightFrozenBuff(
            BattleContext ctx, StatusCatalog catalog, MutableBattleState st, int index) {
        int target = st.statusTarget(index);
        if (target < 0 || target >= ctx.partySize() || !st.divineMightMode(target) || st.statusPassive(index)) {
            return false;
        }
        SpecialStatusIr ir = catalog.findById(st.statusId(index)).orElse(null);
        if (ir == null) {
            return false;
        }
        String type = ir.type();
        String limitCategory = ir.limitCategory();
        return isAttackUp(type, limitCategory)
                || FUNNEL.equals(type)
                || FUNNEL.equals(limitCategory)
                || CRITICAL_RATE_UP.equals(type)
                || CRITICAL_RATE_UP.equals(limitCategory)
                || isCriticalDamageUp(type, limitCategory)
                || MIND_EYE.equals(type)
                || MIND_EYE.equals(limitCategory);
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
        // Barrier 与 DefenseUp 共享 limitCategory="DefenseUp"，仅在命中相关限类或 ID 时隔离，避免热路径额外查表。
        int existingId = st.statusId(index);
        if (TYPE_DEFENSE_UP_PREFIX.equals(limitCategory)
                || existingId == BARRIER_STATUS_ID
                || statusId == BARRIER_STATUS_ID) {
            boolean existingIsBarrier = existingId == BARRIER_STATUS_ID
                    || TYPE_BARRIER.equals(catalog.findById(existingId).map(SpecialStatusIr::type).orElse(""));
            boolean incomingIsBarrier = statusId == BARRIER_STATUS_ID
                    || TYPE_BARRIER.equals(catalog.findById(statusId).map(SpecialStatusIr::type).orElse(""));
            if (existingIsBarrier != incomingIsBarrier) {
                return false;
            }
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
        int statusCount = st.statusCount();
        // 先行计数快路径：0 或 1 条命中时跳过 LinkedHashMap 与分组列表分配。
        int matchCount = 0;
        int onlyIndex = -1;
        for (int index = 0; index < statusCount; index++) {
            if (st.statusTarget(index) == targetIndex) {
                matchCount++;
                onlyIndex = index;
                if (matchCount >= 2) {
                    break;
                }
            }
        }
        if (matchCount == 0) {
            return List.of();
        }
        if (matchCount == 1) {
            SpecialStatusIr ir = catalog.findById(st.statusId(onlyIndex)).orElse(null);
            if (ir == null) {
                return List.of();
            }
            return List.of(new ResolvedSlot(
                    onlyIndex,
                    st.statusId(onlyIndex),
                    ir,
                    st.statusValue(onlyIndex),
                    st.statusRemaining(onlyIndex),
                    st.statusExitCond(onlyIndex),
                    st.statusPassive(onlyIndex)));
        }

        Map<String, List<ResolvedSlot>> groups = new LinkedHashMap<>();
        List<ResolvedSlot> selected = new ArrayList<>();
        for (int index = 0; index < statusCount; index++) {
            if (st.statusTarget(index) != targetIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.findById(st.statusId(index)).orElse(null);
            if (ir == null) {
                continue;
            }
            boolean passive = st.statusPassive(index);
            ResolvedSlot slot = new ResolvedSlot(
                    index,
                    st.statusId(index),
                    ir,
                    st.statusValue(index),
                    st.statusRemaining(index),
                    st.statusExitCond(index),
                    passive);
            // 承伤上限保护需要全量参与聚合以取最小正值，不受单独发动与两层上限截断。
            if (st.statusId(index) == TAKEN_DAMAGE_LIMIT_STATUS_ID
                    || TAKEN_DAMAGE_LIMIT.equals(ir.type())) {
                selected.add(slot);
                continue;
            }
            String key = groupKey(ir, st.statusId(index)) + (passive ? "|passive" : "|active");
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(slot);
        }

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
    private static void mapAttackerSlot(
            Accumulator accumulator, ResolvedSlot slot, boolean normalAttack, boolean skipOdRiseByHit) {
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
            double tierRatio;
            if (frac < 0.01) {
                // 兼容历史整数写入：主动归为 bigChain，被动归为 smallChain。
                tierRatio = passive ? 0.06 : 0.25;
                if (passive) {
                    accumulator.smallChain += hits;
                } else {
                    accumulator.bigChain += hits;
                }
            } else if (frac >= 0.40) {
                tierRatio = 0.50;
                accumulator.superChain += hits;
            } else if (frac >= 0.20) {
                tierRatio = 0.25;
                accumulator.bigChain += hits;
            } else if (frac >= 0.09) {
                tierRatio = 0.12;
                accumulator.midChain += hits;
            } else {
                tierRatio = 0.06;
                accumulator.smallChain += hits;
            }
            if (!passive && hits > 0) {
                // 主动浮游炮按档位单独计数，供神威「单独发动」替换时只扣除主动部分。
                if (tierRatio >= 0.40) {
                    accumulator.activeSuperChain += hits;
                } else if (tierRatio >= 0.20) {
                    accumulator.activeBigChain += hits;
                } else if (tierRatio >= 0.09) {
                    accumulator.activeMidChain += hits;
                } else {
                    accumulator.activeSmallChain += hits;
                }
                double score = hits * tierRatio;
                double bestScore = accumulator.activeFunnelHits * accumulator.activeFunnelTierRatio;
                if (score > bestScore || (score == bestScore && tierRatio > accumulator.activeFunnelTierRatio)) {
                    accumulator.activeFunnelHits = hits;
                    accumulator.activeFunnelTierRatio = tierRatio;
                }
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
                || OD_RISE_BY_HIT.equals(type)
                || OD_RISE_INCLUDE_NORMAL.equals(type)
                || OD_RISE_LIMIT.equals(limitCategory)) {
            if (odRiseEffective(type, normalAttack)
                    && !(skipOdRiseByHit && OD_RISE_BY_HIT.equals(type))) {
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

        if ((TAKEN_DAMAGE_LIMIT.equals(type) || slot.statusId() == TAKEN_DAMAGE_LIMIT_STATUS_ID)
                && value > 0.0) {
            // 多条承伤上限并存时取最小正值作为实际封顶值。
            accumulator.takenDamageLimit = accumulator.takenDamageLimit == 0.0
                    ? value
                    : Math.min(accumulator.takenDamageLimit, value);
            return;
        }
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
        SpecialStatusIr ir = catalog.rawById(st.statusId(index));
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
        /** 敌方承伤上限封顶值，取多条保护中的最小正值；0.0 表示无上限。 */
        private double takenDamageLimit = 0.0;
        /** 主动浮游炮中最强一条的 hit 数。 */
        private int activeFunnelHits = 0;
        /** 主动浮游炮中最强一条的档位倍率。 */
        private double activeFunnelTierRatio = 0.0;
        /** 各档位主动浮游炮 hit 数，被动浮游炮不计入。 */
        private int activeSuperChain = 0;
        private int activeBigChain = 0;
        private int activeMidChain = 0;
        private int activeSmallChain = 0;
    }
}
