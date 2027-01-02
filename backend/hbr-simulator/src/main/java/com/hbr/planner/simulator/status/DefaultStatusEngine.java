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
import com.hbr.planner.simulator.ElementTranscendenceConfig;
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
    private static final int OVER_DRIVE_END_ORDINAL = EffectExitCond.OVER_DRIVE_END.ordinal();
    private static final int ONE_SHOT_ORDINAL = EffectExitCond.ONE_SHOT.ordinal();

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
    private static final String HIGH_BOOST = "HighBoost";
    /** 高阶增强状态提供的技能固定加攻（百分点）。 */
    public static final double HIGH_BOOST_ATK_BONUS = 180.0;
    /** 高阶增强状态提供的升攻/减益效果量加深（小数）。 */
    public static final double HIGH_BOOST_AMPLIFIER_BONUS = 0.20;
    /** 高阶增强状态提供的回复技能效果量倍率。 */
    public static final double HIGH_BOOST_HEAL_MULTIPLIER = 1.50;

    private static final Set<String> WHITE_BONUS_TYPES = Set.of(
            "PowerUpValue",
            "DexterityUpValue",
            "WisdomUpValue",
            "ToughnessUpValue",
            "SpiritUpValue",
            "LuckUpValue",
            "AllStatusUpValue",
            "FightingSpirit",
            "Motivation");

    private static final String SUPER_BREAK = "SuperBreak";
    private static final String SUPER_BREAK_DOWN = "SuperBreakDown";
    private static final String DAMAGE_RATE_LIMIT_UP = "DamageRateLimitUp";
    private static final double DEFAULT_BREAK_CAP_BONUS = 3.0;
    private static final String ATTACK_DOWN = "AttackDown";
    private static final double DEFENSE_ORB_PERCENT_PER_LEVEL = 6.0;

    private static double normalizeReductionRate(double value) {
        if (!Double.isFinite(value) || value <= 0.0) {
            return 0.0;
        }
        return value > 1.0 ? Math.min(1.0, value / 100.0) : Math.min(1.0, value);
    }

    /**
     * 计算敌方槽位上的对敌减攻乘数（每次生效数值最大的 2 层乘算）。
     */
    public static double enemyAttackDownMultiplier(
            BattleContext ctx, MutableBattleState st, int enemyTargetIndex) {
        if (ctx == null || st == null || st.statusCount() == 0) {
            return 1.0;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        double best1 = 0.0;
        double best2 = 0.0;
        for (int i = 0; i < st.statusCount(); i++) {
            if (st.statusTarget(i) != enemyTargetIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(i));
            if (ir == null) {
                continue;
            }
            if (!ATTACK_DOWN.equals(ir.type()) && !ATTACK_DOWN.equals(ir.limitCategory())) {
                continue;
            }
            double rate = normalizeReductionRate(st.statusValue(i));
            if (rate > best1) {
                best2 = best1;
                best1 = rate;
            } else if (rate > best2) {
                best2 = rate;
            }
        }
        return (1.0 - best1) * (1.0 - best2);
    }

    /**
     * 判断指定我方成员当前是否处于高阶增强状态。
     *
     * <p>不同来源（部队同步设定中、柳美音被动、词条状态等）的高阶增强互斥不叠加，统一归并为单一布尔判定。</p>
     */
    public static boolean isHighBoostActive(BattleContext ctx, MutableBattleState st, int memberIndex) {
        if (ctx == null || st == null || memberIndex < 0 || memberIndex >= ctx.partySize()) {
            return false;
        }
        if (ctx.synchro().isActive() && ctx.isSynchroMember(memberIndex)) {
            return true;
        }
        int statusCount = st.statusCount();
        if (statusCount == 0) {
            return false;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = 0; index < statusCount; index++) {
            if (st.statusTarget(index) != memberIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            if (ir != null && (HIGH_BOOST.equals(ir.type()) || HIGH_BOOST.equals(ir.limitCategory()))) {
                return true;
            }
        }
        return false;
    }

    /** 不可变快照重载：判断指定我方成员当前是否处于高阶增强状态。 */
    public static boolean isHighBoostActive(BattleContext ctx, BattleRuntimeState st, int memberIndex) {
        if (ctx == null || st == null || memberIndex < 0 || memberIndex >= ctx.partySize()) {
            return false;
        }
        if (ctx.synchro().isActive() && ctx.isSynchroMember(memberIndex)) {
            return true;
        }
        int statusCount = st.statusCount();
        if (statusCount == 0) {
            return false;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = 0; index < statusCount; index++) {
            if (st.statusTarget(index) != memberIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            if (ir != null && (HIGH_BOOST.equals(ir.type()) || HIGH_BOOST.equals(ir.limitCategory()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * 计算指定我方成员当前的局内全属性白值增益（除部队同步外，同种白值增益取最高值）。
     */
    public static double memberWhiteStatBonus(BattleContext ctx, MutableBattleState st, int memberIndex) {
        if (ctx == null || st == null || memberIndex < 0 || memberIndex >= ctx.partySize()) {
            return 0.0;
        }
        double bestNonSynchro = Math.min(10, Math.max(0, st.morale(memberIndex))) * 5.0;
        int statusCount = st.statusCount();
        if (statusCount > 0) {
            StatusCatalog catalog = ctx.statusCatalog();
            for (int i = 0; i < statusCount; i++) {
                if (st.statusTarget(i) != memberIndex) {
                    continue;
                }
                SpecialStatusIr ir = catalog.rawById(st.statusId(i));
                if (ir == null || !WHITE_BONUS_TYPES.contains(ir.type())) {
                    continue;
                }
                double value = st.statusValue(i);
                double effectiveVal = ("FightingSpirit".equals(ir.type()) && value <= 1.0) ? 20.0 : value;
                bestNonSynchro = Math.max(bestNonSynchro, effectiveVal);
            }
        }
        double synchroBonus = (ctx.isSynchroMember(memberIndex) && st.synchroGauge() > 0.0)
                ? SynchroConfig.allStatBonus(st.synchroGauge())
                : 0.0;
        return bestNonSynchro + synchroBonus;
    }

    /**
     * 计算指定敌方目标当前生效的白值减益（灾厄 -20、祸每级 -7 最高 -70、大灾厄/骇客/灵符 -100，取幅度最大者）。
     */
    public static double enemyWhiteStatDebuff(BattleContext ctx, MutableBattleState st, int enemyTargetIndex) {
        if (ctx == null || st == null || st.statusCount() == 0) {
            return 0.0;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        double best = 0.0;
        for (int i = 0; i < st.statusCount(); i++) {
            if (st.statusTarget(i) != enemyTargetIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(i));
            if (ir == null) {
                continue;
            }
            String type = ir.type();
            double value = st.statusValue(i);
            if ("Disaster".equals(type)) {
                best = Math.max(best, value > 1.0 ? value : 20.0);
            } else if ("Misfortune".equals(type)) {
                double debuffVal = value <= 10.0
                        ? Math.min(70.0, Math.max(1.0, value) * 7.0)
                        : Math.min(70.0, value);
                best = Math.max(best, debuffVal);
            } else if ("Hacking".equals(type)
                    || "GreatDisaster".equals(type)
                    || "Calamity".equals(type)
                    || "Talisman".equals(type)) {
                best = Math.max(best, value > 1.0 ? value : 100.0);
            }
        }
        return best;
    }

    private static double normalizeBreakCapBonus(double value, double defaultBonus) {
        if (!Double.isFinite(value) || value <= 0.0) {
            return defaultBonus;
        }
        return value > 10.0 ? value / 100.0 : value;
    }

    private static final String DEFENSE_DOWN = "DefenseDown";
    private static final String FRAGILE = "Fragile";
    private static final String RESIST_DOWN = "ResistDown";
    private static final String DAMAGE_RATE_RESIST_DOWN = "DamageRateResistDown";
    private static final String DAMAGE_RATE_RESIST_UP = "DamageRateResistUp";

    /**
     * 状态池保留优先级比较器原语实现：数值降序、永久优先、剩余回合降序、索引降序（严格全序）。
     * 与原 SLOT_PRIORITY 及 isBetter 完全等价。
     */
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

    /** 浮游炮（Funnel）槽位优先级比较：按总连击倍率 hits * tierRatio 降序，再按档位降序。 */
    private static boolean isBetterFunnel(MutableBattleState st, int left, int right) {
        double leftVal = st.statusValue(left);
        double rightVal = st.statusValue(right);
        int leftHits = Math.max(0, (int) Math.floor(leftVal + 1e-9));
        int rightHits = Math.max(0, (int) Math.floor(rightVal + 1e-9));
        double leftFrac = leftVal - leftHits;
        double rightFrac = rightVal - rightHits;
        double leftScore = leftHits * (leftFrac < 0.01 ? 0.25 : leftFrac);
        double rightScore = rightHits * (rightFrac < 0.01 ? 0.25 : rightFrac);
        int scoreCmp = Double.compare(leftScore, rightScore);
        if (scoreCmp != 0) {
            return scoreCmp > 0;
        }
        int tierCmp = Double.compare(leftFrac, rightFrac);
        if (tierCmp != 0) {
            return tierCmp > 0;
        }
        return isBetter(st, left, right);
    }

    /** 无放大器效果时共享的不可变结果实例。 */
    private static final AmplifierEffect NO_AMPLIFIER = new AmplifierEffect(1.0, 0);

    /** 状态筛选与分组使用的线程局部原语缓冲，避免每次攻击修正都分配数组与哈希表。 */
    private static final ThreadLocal<SelectBuffers> SELECT_BUFFERS =
            ThreadLocal.withInitial(SelectBuffers::new);
    private static final ThreadLocal<int[]> INT_WORK_BUFFER =
            ThreadLocal.withInitial(() -> new int[64]);

    private static int[] ensureWorkCapacity(int[] buffer, int needed) {
        return buffer.length >= needed ? buffer : Arrays.copyOf(buffer, Math.max(needed, buffer.length * 2));
    }

    private static final class SelectBuffers {
        int[] selected = new int[64];
        int[] groupHead = new int[64];
        int[] groupTail = new int[64];
        int[] nextInGroup = new int[64];
        int[] members = new int[64];
        SpecialStatusIr[] irs = new SpecialStatusIr[64];
        String[] limitCategories = new String[64];
        int[] bucketFlags = new int[64];

        void ensureCapacity(int size) {
            if (selected.length >= size) {
                return;
            }
            int capacity = Math.max(size, selected.length * 2);
            selected = Arrays.copyOf(selected, capacity);
            groupHead = Arrays.copyOf(groupHead, capacity);
            groupTail = Arrays.copyOf(groupTail, capacity);
            nextInGroup = Arrays.copyOf(nextInGroup, capacity);
            members = Arrays.copyOf(members, capacity);
            irs = Arrays.copyOf(irs, capacity);
            limitCategories = Arrays.copyOf(limitCategories, capacity);
            bucketFlags = Arrays.copyOf(bucketFlags, capacity);
        }
    }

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
                application.exitCond(),
                application.elementMask());
        String effectiveType = ir != null ? ir.type() : application.statusLabel();
        if (!barrier
                && (!effectiveLimitCategory.isEmpty() || isW1BucketedCategory(effectiveType, effectiveLimitCategory))
                && !(application.passive()
                        && isCriticalDamageUp(effectiveType, effectiveLimitCategory))) {
            enforceLayerLimit(
                    catalog,
                    st,
                    application.targetIndex(),
                    effectiveLimitCategory,
                    effectiveId,
                    application.passive(),
                    application.elementMask(),
                    application.exitCond().ordinal());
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
        List<String> profileElements = profile == null ? null : profile.elements();
        int attackElementMask = profileElements == null || profileElements.isEmpty()
                ? StatusCatalog.ELEMENT_NONE
                : StatusCatalog.elementMaskFromNames(profileElements);
        boolean elementTranscendenceMember = ctx.isElementTranscendenceMember(attackerIndex)
                && st.elementTranscendenceBurstActive();
        int transcendenceElementMask = ctx.elementTranscendence().elementMask();
        boolean elementTranscendenceAttackBurst = st.elementTranscendenceBurstActive()
                && elementTranscendenceMember
                && transcendenceElementMask != 0
                && ((attackElementMask & transcendenceElementMask) != 0);
        boolean highBoost = !normalAttack && validAttacker && isHighBoostActive(ctx, st, attackerIndex);
        int moraleLevel = validAttacker ? Math.min(10, Math.max(0, st.morale(attackerIndex))) : 0;

        if (st.statusCount() == 0 && !divineMight && markLevel <= 0 && !synchroBurst
                && !elementTranscendenceMember && !elementTranscendenceAttackBurst
                && !highBoost && moraleLevel <= 0) {
            return EMPTY_MODIFIER_SNAPSHOT;
        }

        Accumulator accumulator = MODIFIER_ACCUMULATOR.get();
        accumulator.reset();
        if (st.statusCount() > 0) {
            StatusCatalog catalog = ctx.statusCatalog();
            int enemyTargetIndex = (profile != null && BattleRuntimeState.isEnemyTarget(profile.targetIndex()))
                    ? profile.targetIndex()
                    : BattleRuntimeState.ENEMY_TARGET_INDEX;

            resolveZone(catalog, st, accumulator);
            // 若攻击方配置了快捷 OD 耳环，则跳过状态池中 DRIVE 耳环被动（OverDrivePointUpByHit），防重复叠加。
            boolean skipOdRiseByHit = validAttacker
                    && ctx.party().get(attackerIndex).equipment().odEarringPercent() > 0.0;
            boolean hasDriveEarringPassive = validAttacker && !skipOdRiseByHit
                    && hasPointUpByHitPassive(ctx.party().get(attackerIndex));
            int attackHitCount = profile != null ? profile.hitCount() : 0;
            SelectBuffers selectBuffers = SELECT_BUFFERS.get();
            selectBuffers.ensureCapacity(st.statusCount());
            int attackerSelectedCount = selectSlots(catalog, st, attackerIndex, selectBuffers);
            int[] selected = selectBuffers.selected;
            for (int cursor = 0; cursor < attackerSelectedCount; cursor++) {
                int slotIndex = selected[cursor];
                if (StatusCatalog.elementMatchesAttack(st.statusElementMask(slotIndex), attackElementMask)) {
                    mapAttackerSlot(
                            catalog,
                            accumulator,
                            st,
                            slotIndex,
                            normalAttack,
                            skipOdRiseByHit,
                            hasDriveEarringPassive,
                            attackHitCount);
                }
            }
            int enemySelectedCount = selectSlots(catalog, st, enemyTargetIndex, selectBuffers);
            for (int cursor = 0; cursor < enemySelectedCount; cursor++) {
                int slotIndex = selected[cursor];
                if (StatusCatalog.elementMatchesAttack(st.statusElementMask(slotIndex), attackElementMask)) {
                    mapEnemySlot(catalog, accumulator, st, slotIndex);
                }
            }
        }

        // 主动浮游炮（Funnel）：普通次数型最多叠加 2 层；若存在单独发动且强度更高则独占生效。
        double normalScore = accumulator.activeFunnelHits1 * accumulator.activeFunnelTierRatio1
                + accumulator.activeFunnelHits2 * accumulator.activeFunnelTierRatio2;
        double forcedScore = accumulator.forcedFunnelHits * accumulator.forcedFunnelTierRatio;
        if (accumulator.forcedFunnelHits > 0 && forcedScore >= normalScore - 1e-9) {
            applyActiveFunnel(accumulator, accumulator.forcedFunnelHits, accumulator.forcedFunnelTierRatio);
        } else {
            if (accumulator.activeFunnelHits1 > 0) {
                applyActiveFunnel(accumulator, accumulator.activeFunnelHits1, accumulator.activeFunnelTierRatio1);
            }
            if (accumulator.activeFunnelHits2 > 0) {
                applyActiveFunnel(accumulator, accumulator.activeFunnelHits2, accumulator.activeFunnelTierRatio2);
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
            accumulator.otherCritDmg += 30.0;
        }

        // 部队同步率爆裂状态：强制暴击并按 [单独发动] 普通暴伤参与 +100% 竞争。
        if (synchroBurst) {
            accumulator.forceCrit = true;
            accumulator.burstCritDmg = Math.max(accumulator.burstCritDmg, SynchroConfig.BURST_CRIT_DAMAGE_BONUS);
        }

        // 元素超越量表满 100% 强化：对应属性战术型态常驻被动加攻 +300%、破坏率上升量 +10%。
        if (elementTranscendenceMember) {
            accumulator.passiveAtk += ElementTranscendenceConfig.PASSIVE_ATK_BONUS;
            accumulator.breakRateBonus += ElementTranscendenceConfig.BREAK_RATE_GAIN_BONUS;
        }
        // 元素超越量表「爆裂」状态：对应属性攻击必定暴击、按 [单独发动] 普通暴伤参与 +100% 竞争。
        if (elementTranscendenceAttackBurst) {
            accumulator.forceCrit = true;
            accumulator.burstCritDmg = Math.max(
                    accumulator.burstCritDmg, ElementTranscendenceConfig.BURST_CRIT_DAMAGE_BONUS);
        }

        // 高阶增强状态：技能固定加攻 +180%（不同来源互斥不叠加，仅技能生效）。
        if (highBoost) {
            accumulator.passiveAtk += HIGH_BOOST_ATK_BONUS;
        }

        // 士气（Morale）：每层全能力值 +5（与斗志等白值增益取高，与部队同步独立叠加），且每层 +5% 技能固定加攻。
        if (moraleLevel > 0) {
            accumulator.whiteBonus = Math.max(accumulator.whiteBonus, moraleLevel * 5.0);
            if (!normalAttack) {
                accumulator.passiveAtk += moraleLevel * 5.0;
            }
        }

        double totalExtraCritDmg = accumulator.otherCritDmg
                + Math.max(accumulator.activeNormalCritDmg, accumulator.burstCritDmg);
        CritDamageConfig critDamage = totalExtraCritDmg == 0.0
                ? CritDamageConfig.DEFAULT
                : CritDamageConfig.standard(totalExtraCritDmg);
        return new ModifierSnapshot(
                accumulator.buffsOrEmpty(),
                accumulator.passiveAtk,
                accumulator.debuffsOrEmpty(),
                accumulator.passiveDef,
                accumulator.weaknessesOrEmpty(),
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
                accumulator.takenDamageLimit,
                accumulator.fragilesOrEmpty(),
                accumulator.enemyWhiteDebuff,
                accumulator.superBreakBonus,
                accumulator.superDownBonus,
                accumulator.outgoingDamageMultiplier,
                accumulator.enemyDrResist);
    }

    private static void applyActiveFunnel(Accumulator accumulator, int hits, double tierRatio) {
        if (tierRatio >= 0.40) {
            accumulator.superChain += hits;
            accumulator.activeSuperChain += hits;
        } else if (tierRatio >= 0.20) {
            accumulator.bigChain += hits;
            accumulator.activeBigChain += hits;
        } else if (tierRatio >= 0.09) {
            accumulator.midChain += hits;
            accumulator.activeMidChain += hits;
        } else {
            accumulator.smallChain += hits;
            accumulator.activeSmallChain += hits;
        }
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
        List<String> profileElements = profile.elements();
        int attackElementMask = profileElements.isEmpty()
                ? StatusCatalog.ELEMENT_NONE
                : StatusCatalog.elementMaskFromNames(profileElements);
        boolean divineMightActive = st.divineMightMask() != 0;
        boolean hasCustomTakenDamageLimit = catalog.hasCustomTakenDamageLimit();
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            int exitCond = st.statusExitCond(index);
            if (exitCond != COUNT_ORDINAL && exitCond != ONE_SHOT_ORDINAL) {
                continue;
            }
            int target = st.statusTarget(index);
            if (target != attackerIndex && target != enemyTargetIndex) {
                continue;
            }
            if (!StatusCatalog.elementMatchesAttack(st.statusElementMask(index), attackElementMask)) {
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
            if (exitCond == ONE_SHOT_ORDINAL) {
                st.removeStatus(index);
            } else {
                decay(st, index);
            }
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
            int exitCond = st.statusExitCond(index);
            if (exitCond != COUNT_ORDINAL && exitCond != ONE_SHOT_ORDINAL) {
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
            if (exitCond == ONE_SHOT_ORDINAL) {
                st.removeStatus(index);
            } else {
                decay(st, index);
            }
        }
    }

    /** OverDrive 结束时清理所有 {@code OVER_DRIVE_END} 状态；若移除的是领域则同步清空领域属性。 */
    @Override
    public void onOverDriveEnd(BattleContext ctx, MutableBattleState st) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        if (st.statusCount() == 0) {
            return;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            if (st.statusExitCond(index) != OVER_DRIVE_END_ORDINAL) {
                continue;
            }
            boolean zone = isPoolZone(catalog, st, index);
            st.removeStatus(index);
            if (zone) {
                st.setZoneElement("");
            }
        }
    }

    /** 判断指定状态 ID 是否属于异常状态（Debuff Ailment）。 */
    public boolean isAilmentStatus(BattleContext ctx, int statusId) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        return StatusCatalog.isAilmentStatus(ctx.statusCatalog().rawById(statusId));
    }

    /**
     * 判断我方成员当前是否无法行动：处于鬼神反噬回合，或持有眩晕/束缚/混乱/压制 SP 等限制行动异常。
     */
    public boolean isActionRestricted(BattleContext ctx, MutableBattleState st, int memberIndex) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        if (memberIndex < 0 || memberIndex >= ctx.partySize()) {
            return false;
        }
        if (st.ogreRecoil(memberIndex)) {
            return true;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) != memberIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            if (ir != null && StatusCatalog.isActionRestrictingAilmentType(ir.type())) {
                return true;
            }
        }
        return false;
    }

    /** 统计目标身上指定类型（typeId）的图标数量；被动状态仅在目录标记显示图标时计入。 */
    public int countSpecialStatusIconsByType(
            BattleContext ctx, MutableBattleState st, int targetIndex, int typeId) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        StatusCatalog catalog = ctx.statusCatalog();
        int count = 0;
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) != targetIndex) {
                continue;
            }
            int statusId = st.statusId(index);
            SpecialStatusIr ir = catalog.rawById(statusId);
            int currentTypeId = ir != null ? ir.typeId() : statusId;
            if (currentTypeId != typeId) {
                continue;
            }
            if (!st.statusPassive(index) || (ir != null && ir.showIconFromPassive())) {
                count++;
            }
        }
        return count;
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
        int defenseOrb = ctx.party().get(memberIndex).orbEnhancement().defenseOrb();
        if (st.statusCount() == 0) {
            if (!mark && defenseOrb <= 0) {
                return IncomingDefenseProfile.EMPTY;
            }
            double[] orbDef = new double[defenseOrb];
            Arrays.fill(orbDef, DEFENSE_ORB_PERCENT_PER_LEVEL);
            return new IncomingDefenseProfile(
                    mark, orbDef.length == 0 ? IncomingDefenseProfile.EMPTY_PERCENTS : orbDef,
                    false, false, false, false, 0.0,
                    false, false, false, false, false,
                    false, false, false);
        }

        StatusCatalog catalog = ctx.statusCatalog();
        double[] defUpBuf = null;
        int defUpCount = 0;
        double[] activeDefUpBuf = null;
        int activeDefUpCount = 0;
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
                    if (st.statusPassive(index)) {
                        if (defUpBuf == null) {
                            defUpBuf = new double[4];
                        } else if (defUpCount == defUpBuf.length) {
                            defUpBuf = Arrays.copyOf(defUpBuf, defUpBuf.length * 2);
                        }
                        defUpBuf[defUpCount++] = value;
                    } else {
                        // 主动加防每次仅生效数值最大的 2 层。
                        if (activeDefUpBuf == null) {
                            activeDefUpBuf = new double[4];
                        } else if (activeDefUpCount == activeDefUpBuf.length) {
                            activeDefUpBuf = Arrays.copyOf(activeDefUpBuf, activeDefUpBuf.length * 2);
                        }
                        activeDefUpBuf[activeDefUpCount++] = value;
                    }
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

        int activeKeep = 0;
        double activeBest1 = 0.0;
        double activeBest2 = 0.0;
        if (activeDefUpCount > 0) {
            for (int i = 0; i < activeDefUpCount; i++) {
                double v = activeDefUpBuf[i];
                if (v > activeBest1) {
                    activeBest2 = activeBest1;
                    activeBest1 = v;
                } else if (v > activeBest2) {
                    activeBest2 = v;
                }
            }
            activeKeep = Math.min(2, activeDefUpCount);
        }
        int totalDefCount = defUpCount + activeKeep + defenseOrb;
        if (!mark
                && totalDefCount == 0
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
        double[] extraDefUpPercents;
        if (totalDefCount == 0) {
            extraDefUpPercents = IncomingDefenseProfile.EMPTY_PERCENTS;
        } else {
            extraDefUpPercents = new double[totalDefCount];
            int cursor = 0;
            for (int i = 0; i < defUpCount; i++) {
                extraDefUpPercents[cursor++] = defUpBuf[i];
            }
            if (activeKeep >= 1) {
                extraDefUpPercents[cursor++] = activeBest1;
            }
            if (activeKeep >= 2) {
                extraDefUpPercents[cursor++] = activeBest2;
            }
            // 防御宝珠按 (1 - 6%)^lv 独立乘算。
            for (int i = 0; i < defenseOrb; i++) {
                extraDefUpPercents[cursor++] = DEFENSE_ORB_PERCENT_PER_LEVEL;
            }
        }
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
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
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
        SpecialStatusIr ir = catalog.rawById(statusId);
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
        SpecialStatusIr ir = catalog.rawById(st.statusId(index));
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
            SpecialStatusIr byId = catalog.rawById(statusId);
            if (byId != null) {
                return byId;
            }
        }
        if (statusLabel == null || statusLabel.isEmpty()) {
            return null;
        }
        SpecialStatusIr byLabel = catalog.rawByLabel(statusLabel);
        if (byLabel != null) {
            return byLabel;
        }
        SpecialStatusIr byType = catalog.firstByType(statusLabel);
        if (byType != null) {
            return byType;
        }
        if (statusLabel.startsWith(LABEL_PREFIX)) {
            SpecialStatusIr stripped = catalog.firstByType(statusLabel.substring(LABEL_PREFIX.length()));
            if (stripped != null) {
                return stripped;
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
            SpecialStatusIr existingIr = catalog.rawById(st.statusId(index));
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
                application.exitCond(),
                application.elementMask());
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
        int elementMask = application.elementMask() & StatusCatalog.ELEMENT_ALL_MASK;
        int exitCondOrdinal = application.exitCond().ordinal();
        SpecialStatusIr incomingIr = catalog.rawById(effectiveId);
        String incomingType = incomingIr != null ? incomingIr.type() : "";
        boolean incomingW1 = isW1BucketedCategory(incomingType, effectiveLimitCategory);
        boolean incomingIsBarrier = effectiveId == BARRIER_STATUS_ID
                || (incomingIr != null && TYPE_BARRIER.equals(incomingIr.type()));

        // 异常残留多条时先归一为数值最高的一条（全程标量扫描，零 List 分配；入参侧 IR 与标志位循环外一次解析）。
        while (true) {
            int poolCount = st.statusCount();
            int matchCount = 0;
            int keep = -1;
            int maxMatch = -1;
            int secondMaxMatch = -1;
            for (int index = 0; index < poolCount; index++) {
                if (!inSameGroup(catalog, st, index, targetIndex, effectiveLimitCategory, effectiveId,
                        passive, elementMask, exitCondOrdinal, incomingType, incomingW1, incomingIsBarrier)) {
                    continue;
                }
                matchCount++;
                if (keep < 0 || isBetter(st, index, keep)) {
                    keep = index;
                }
                if (index > maxMatch) {
                    secondMaxMatch = maxMatch;
                    maxMatch = index;
                } else if (index > secondMaxMatch) {
                    secondMaxMatch = index;
                }
            }
            if (matchCount <= 1) {
                // 循环结束后状态池最多剩余一条，直接找到该槽位索引。
                int existingIndex = -1;
                for (int index = 0; index < poolCount; index++) {
                    if (inSameGroup(catalog, st, index, targetIndex, effectiveLimitCategory, effectiveId,
                            passive, elementMask, exitCondOrdinal, incomingType, incomingW1, incomingIsBarrier)) {
                        existingIndex = index;
                        break;
                    }
                }
                if (existingIndex < 0) {
                    st.addStatus(
                            effectiveId,
                            application.value(),
                            application.remaining(),
                            application.ownerIndex(),
                            targetIndex,
                            passive,
                            application.exitCond(),
                            elementMask);
                    return;
                }
                applyForcedOneValue(st, application, effectiveId, elementMask, exitCondOrdinal, existingIndex);
                return;
            }
            // matches 原按升序排列，最后一个非 keep 元素即 maxMatch（若为 keep 则为次大索引）。
            int victim = maxMatch != keep ? maxMatch : secondMaxMatch;
            st.removeStatus(victim);
        }
    }

    private static void applyForcedOneValue(
            MutableBattleState st,
            StatusApplication application,
            int effectiveId,
            int elementMask,
            int exitCondOrdinal,
            int index) {
        int comparison = Double.compare(application.value(), st.statusValue(index));
        if (comparison < 0) {
            return;
        }

        int existingRemaining = st.statusRemaining(index);
        int existingExitCond = st.statusExitCond(index);
        int nextExitCond = exitCondOrdinal;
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
        st.setStatusElementMask(index, elementMask);
        st.setStatusExitCond(index, exitCondOf(nextExitCond, application.exitCond()));
    }


    /**
     * 常规限类最多保留两层，主动与被动各自独立统计；W1 限类额外按属性桶与永久/非永久独立分组。
     */
    private static void enforceLayerLimit(
            StatusCatalog catalog,
            MutableBattleState st,
            int targetIndex,
            String limitCategory,
            int statusId,
            boolean passive,
            int elementMask,
            int exitCondOrdinal) {
        int poolCount = st.statusCount();
        SpecialStatusIr incomingIr = catalog.rawById(statusId);
        String incomingType = incomingIr != null ? incomingIr.type() : "";
        boolean incomingW1 = isW1BucketedCategory(incomingType, limitCategory);
        boolean incomingIsBarrier = statusId == BARRIER_STATUS_ID
                || (incomingIr != null && TYPE_BARRIER.equals(incomingIr.type()));
        // 先无分配统计命中数：不超过 MAX_LAYERS 时直接返回，绝大多数施加操作走此快路径。
        int count = 0;
        for (int index = 0; index < poolCount; index++) {
            if (inSameGroup(catalog, st, index, targetIndex, limitCategory, statusId, passive, elementMask,
                    exitCondOrdinal, incomingType, incomingW1, incomingIsBarrier)) {
                count++;
            }
        }
        if (count <= MAX_LAYERS) {
            return;
        }
        int[] work = ensureWorkCapacity(INT_WORK_BUFFER.get(), count);
        INT_WORK_BUFFER.set(work);
        int m = 0;
        for (int index = 0; index < poolCount; index++) {
            if (inSameGroup(catalog, st, index, targetIndex, limitCategory, statusId, passive, elementMask,
                    exitCondOrdinal, incomingType, incomingW1, incomingIsBarrier)) {
                work[m++] = index;
            }
        }
        // 按 isBetter 插入排序取前 MAX_LAYERS 保留，其余为待移除槽位。
        for (int i = 1; i < count; i++) {
            int key = work[i];
            int j = i - 1;
            while (j >= 0 && isBetter(st, key, work[j])) {
                work[j + 1] = work[j];
                j--;
            }
            work[j + 1] = key;
        }
        int victimCount = count - MAX_LAYERS;
        int[] victims = new int[victimCount];
        System.arraycopy(work, MAX_LAYERS, victims, 0, victimCount);
        Arrays.sort(victims);
        for (int cursor = victimCount - 1; cursor >= 0; cursor--) {
            st.removeStatus(victims[cursor]);
        }
    }

    private static boolean inSameGroup(
            StatusCatalog catalog,
            MutableBattleState st,
            int index,
            int targetIndex,
            String limitCategory,
            int statusId,
            boolean passive,
            int elementMask,
            int exitCondOrdinal,
            String incomingType,
            boolean incomingW1,
            boolean incomingIsBarrier) {
        if (st.statusTarget(index) != targetIndex || st.statusPassive(index) != passive) {
            return false;
        }
        // Barrier 与 DefenseUp 共享 limitCategory="DefenseUp"，仅在命中相关限类或 ID 时隔离；incoming 标志已在循环外预计算。
        int existingId = st.statusId(index);
        if (TYPE_DEFENSE_UP_PREFIX.equals(limitCategory)
                || existingId == BARRIER_STATUS_ID
                || statusId == BARRIER_STATUS_ID) {
            SpecialStatusIr existingDef = catalog.rawById(existingId);
            boolean existingIsBarrier = existingId == BARRIER_STATUS_ID
                    || (existingDef != null && TYPE_BARRIER.equals(existingDef.type()));
            if (existingIsBarrier != incomingIsBarrier) {
                return false;
            }
        }
        // 状态池不保存限类，分组只能由目录限类或状态 ID 还原；
        // 应用层覆盖限类时退化为按状态 ID 归组，避免同状态被拆成多个分组。
        boolean baseMatch = limitCategory.isEmpty()
                ? existingId == statusId
                : (limitCategory.equals(catalog.limitCategory(existingId)) || existingId == statusId);
        if (!baseMatch) {
            return false;
        }
        if (!incomingW1) {
            return true;
        }
        SpecialStatusIr existingIr = catalog.rawById(existingId);
        String existingType = existingIr != null ? existingIr.type() : "";
        String existingLimit = existingIr == null ? "" : existingIr.limitCategory();
        if (!isW1BucketedCategory(existingType, existingLimit)) {
            return false;
        }
        if ((st.statusElementMask(index) & StatusCatalog.ELEMENT_ALL_MASK)
                != (elementMask & StatusCatalog.ELEMENT_ALL_MASK)) {
            return false;
        }
        return (st.statusExitCond(index) == ETERNAL_ORDINAL) == (exitCondOrdinal == ETERNAL_ORDINAL);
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
     * 基于预解析的标志位判断两个状态槽位在原字符串分组键规则下是否属于同一组（零字符串拼接与查表）。
     */
    private static boolean sameSelectGroup(SelectBuffers buffers, MutableBattleState st, int a, int b) {
        int fa = buffers.bucketFlags[a];
        int fb = buffers.bucketFlags[b];
        // bit0 = passive
        if ((fa & 1) != (fb & 1)) {
            return false;
        }
        String lcA = buffers.limitCategories[a];
        String lcB = buffers.limitCategories[b];
        boolean emptyA = lcA == null || lcA.isEmpty();
        boolean emptyB = lcB == null || lcB.isEmpty();
        if (emptyA != emptyB) {
            return false;
        }
        if (emptyA ? st.statusId(a) != st.statusId(b) : !lcA.equals(lcB)) {
            return false;
        }
        // bit1 = W1 分桶
        boolean w1A = (fa & 2) != 0;
        boolean w1B = (fb & 2) != 0;
        if (!w1A && !w1B) {
            return true;
        }
        int elemA = st.statusElementMask(a) & StatusCatalog.ELEMENT_ALL_MASK;
        int elemB = st.statusElementMask(b) & StatusCatalog.ELEMENT_ALL_MASK;
        if (w1A && w1B) {
            boolean etA = st.statusExitCond(a) == ETERNAL_ORDINAL;
            boolean etB = st.statusExitCond(b) == ETERNAL_ORDINAL;
            return elemA == elemB && etA == etB;
        }
        // 一侧非 W1 桶时无后缀，仅当 W1 一侧也无 "|E.." / "|ET" 后缀（无属性且非永久）时键才相等。
        return w1A
                ? (elemA == 0 && st.statusExitCond(a) != ETERNAL_ORDINAL)
                : (elemB == 0 && st.statusExitCond(b) != ETERNAL_ORDINAL);
    }

    /**
     * 防御性筛选：即使绕过 {@link #apply} 直接写入状态池，也按分组取 top-2（单独发动取 top-1）。
     *
     * <p>暴击伤害的被动层按约定全量参与聚合，不做层数截断。结果槽位下标写入 {@code selectBuffers.selected}
     * 并返回有效长度，保持「承伤上限优先（索引升序），随后按分组首次出现顺序、组内按优先级排序」的精确顺序。</p>
     */
    private static int selectSlots(
            StatusCatalog catalog, MutableBattleState st, int targetIndex, SelectBuffers selectBuffers) {
        int statusCount = st.statusCount();
        if (statusCount == 0) {
            return 0;
        }
        // 先行计数快路径：0 或 1 条命中时跳过分组逻辑。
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
            return 0;
        }
        int[] selected = selectBuffers.selected;
        if (matchCount == 1) {
            SpecialStatusIr ir = catalog.rawById(st.statusId(onlyIndex));
            if (ir == null) {
                return 0;
            }
            selected[0] = onlyIndex;
            return 1;
        }

        int[] groupHead = selectBuffers.groupHead;
        int[] groupTail = selectBuffers.groupTail;
        int[] nextInGroup = selectBuffers.nextInGroup;
        int[] members = selectBuffers.members;
        SpecialStatusIr[] irs = selectBuffers.irs;
        String[] limitCategories = selectBuffers.limitCategories;
        int[] bucketFlags = selectBuffers.bucketFlags;
        // 单遍分组：仅解析属于目标的状态 IR，并用链表按升序串联同组成员，避免 O(组数×槽位数) 重扫。
        int groupCount = 0;
        int outCount = 0;
        for (int index = 0; index < statusCount; index++) {
            if (st.statusTarget(index) != targetIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            irs[index] = ir;
            if (ir == null) {
                continue;
            }
            // 承伤上限保护需要全量参与聚合以取最小正值，按原顺序优先追加到结果头部。
            if (st.statusId(index) == TAKEN_DAMAGE_LIMIT_STATUS_ID
                    || TAKEN_DAMAGE_LIMIT.equals(ir.type())) {
                selected[outCount++] = index;
                continue;
            }
            String lc = ir.limitCategory();
            limitCategories[index] = lc;
            int flags = (st.statusPassive(index) ? 1 : 0)
                    | (isW1BucketedCategory(ir.type(), lc) ? 2 : 0);
            bucketFlags[index] = flags;
            int assignedGroup = -1;
            for (int g = 0; g < groupCount; g++) {
                if (sameSelectGroup(selectBuffers, st, index, groupHead[g])) {
                    assignedGroup = g;
                    break;
                }
            }
            if (assignedGroup < 0) {
                assignedGroup = groupCount++;
                groupHead[assignedGroup] = index;
                groupTail[assignedGroup] = index;
                nextInGroup[index] = -1;
            } else {
                nextInGroup[groupTail[assignedGroup]] = index;
                groupTail[assignedGroup] = index;
                nextInGroup[index] = -1;
            }
        }

        for (int g = 0; g < groupCount; g++) {
            int memberCount = 0;
            for (int index = groupHead[g]; index >= 0; index = nextInGroup[index]) {
                members[memberCount++] = index;
            }
            if (memberCount == 1) {
                selected[outCount++] = members[0];
                continue;
            }
            boolean passive = st.statusPassive(members[0]);
            boolean forcedOne = false;
            boolean critDamage = false;
            boolean funnel = false;
            for (int cursor = 0; cursor < memberCount; cursor++) {
                SpecialStatusIr ir = irs[members[cursor]];
                forcedOne |= ir.forcedOne();
                critDamage |= isCriticalDamageUp(ir.type(), ir.limitCategory());
                funnel |= FUNNEL.equals(ir.type()) || FUNNEL.equals(ir.limitCategory());
            }
            int cap = forcedOne ? 1 : (passive && critDamage ? Integer.MAX_VALUE : MAX_LAYERS);
            // 原地插入排序，避免 new ArrayList 拷贝与装箱排序分配。
            for (int i = 1; i < memberCount; i++) {
                int key = members[i];
                int j = i - 1;
                while (j >= 0 && (funnel
                        ? isBetterFunnel(st, key, members[j])
                        : isBetter(st, key, members[j]))) {
                    members[j + 1] = members[j];
                    j--;
                }
                members[j + 1] = key;
            }
            for (int cursor = 0; cursor < memberCount && cursor < cap; cursor++) {
                selected[outCount++] = members[cursor];
            }
        }
        return outCount;
    }

    private static void resolveZone(StatusCatalog catalog, MutableBattleState st, Accumulator accumulator) {
        // 全局唯一槽：取池中最后一条领域记录作为当前生效领域（仅保留局部变量，零对象分配）。
        int statusCount = st.statusCount();
        if (statusCount == 0) {
            return;
        }
        int latestIndex = -1;
        SpecialStatusIr latestIr = null;
        for (int index = 0; index < statusCount; index++) {
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            if (!isZone(ir, ir == null ? "" : ir.limitCategory())) {
                continue;
            }
            latestIndex = index;
            latestIr = ir;
        }
        if (latestIndex >= 0) {
            String type = latestIr.type();
            double value = st.statusValue(latestIndex);
            accumulator.zone = type.isEmpty() ? latestIr.label() : type;
            accumulator.zoneMultiplier = value > 0.0 ? value : 1.0;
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
        int statusCount = st.statusCount();
        boolean transcendenceAmplifier = ownerIndex >= 0
                && st.elementTranscendenceBurstActive()
                && ctx.isElementTranscendenceMember(ownerIndex)
                && (isAttackBuff || isAnyDebuff);
        boolean highBoostAmplifier = ownerIndex >= 0
                && isHighBoostActive(ctx, st, ownerIndex)
                && (isAttackBuff || isAnyDebuff);
        if (ownerIndex < 0 || (statusCount == 0 && !transcendenceAmplifier && !highBoostAmplifier)) {
            return NO_AMPLIFIER;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        double passiveBonus = 0.0;
        if (transcendenceAmplifier) {
            if (isAttackBuff) {
                passiveBonus += ElementTranscendenceConfig.ATTACK_BUFF_POTENCY_BONUS;
            }
            if (isAnyDebuff) {
                passiveBonus += ElementTranscendenceConfig.DEBUFF_POTENCY_BONUS;
            }
        }
        if (highBoostAmplifier) {
            if (isAttackBuff) {
                passiveBonus += HIGH_BOOST_AMPLIFIER_BONUS;
            }
            if (isAnyDebuff) {
                passiveBonus += HIGH_BOOST_AMPLIFIER_BONUS;
            }
        }
        double maxActiveBonus = 0.0;
        int bestActiveIndex = -1;
        int extraTurns = 0;
        int consumedCount = 0;
        int[] consumed = INT_WORK_BUFFER.get();
        if (consumed.length < statusCount) {
            consumed = Arrays.copyOf(consumed, Math.max(statusCount, consumed.length * 2));
            INT_WORK_BUFFER.set(consumed);
        }
        for (int index = 0; index < statusCount; index++) {
            if (st.statusTarget(index) != ownerIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            if (ir == null) {
                continue;
            }
            String type = ir.type();
            boolean matchedBonus = false;
            boolean matchedTurn = false;
            if (isAttackBuff && (GIVE_ATTACK_BUFF_UP.equals(type) || GIVE_ATTACK_BUFF_UP_FRONT.equals(type))) {
                matchedBonus = true;
            } else if (isDefenseDebuff && GIVE_DEFENSE_DEBUFF_UP.equals(type)) {
                matchedBonus = true;
            } else if (isAnyDebuff && GIVE_DEBUFF_UP.equals(type)) {
                matchedBonus = true;
            } else if (isAnyDebuff && GIVE_DEBUFF_TURN_UP.equals(type)) {
                extraTurns += Math.max(0, (int) Math.round(st.statusValue(index)));
                matchedTurn = true;
            }
            int exitCond = st.statusExitCond(index);
            if (matchedTurn) {
                if (exitCond == COUNT_ORDINAL || exitCond == ONE_SHOT_ORDINAL) {
                    consumed[consumedCount++] = index;
                }
            } else if (matchedBonus) {
                double val = st.statusValue(index);
                if (st.statusPassive(index)) {
                    passiveBonus += val;
                    if (exitCond == COUNT_ORDINAL || exitCond == ONE_SHOT_ORDINAL) {
                        consumed[consumedCount++] = index;
                    }
                } else {
                    // 主动加深仅取最高的一层；同数值时按状态池保留优先级择优消耗。
                    if (bestActiveIndex < 0
                            || val > maxActiveBonus
                            || (Double.compare(val, maxActiveBonus) == 0
                                    && isBetter(st, index, bestActiveIndex))) {
                        maxActiveBonus = val;
                        bestActiveIndex = index;
                    }
                }
            }
        }
        if (bestActiveIndex >= 0) {
            int exitCond = st.statusExitCond(bestActiveIndex);
            if (exitCond == COUNT_ORDINAL || exitCond == ONE_SHOT_ORDINAL) {
                consumed[consumedCount++] = bestActiveIndex;
            }
        }
        if (consumedCount > 1) {
            Arrays.sort(consumed, 0, consumedCount);
        }
        for (int cursor = consumedCount - 1; cursor >= 0; cursor--) {
            int index = consumed[cursor];
            if (st.statusExitCond(index) == ONE_SHOT_ORDINAL) {
                st.removeStatus(index);
            } else {
                decay(st, index);
            }
        }
        double bonus = passiveBonus + maxActiveBonus;
        if (bonus <= 0.0 && extraTurns == 0) {
            return NO_AMPLIFIER;
        }
        return new AmplifierEffect(1.0 + Math.max(0.0, bonus), extraTurns);
    }

    /** 判断状态池中当前是否存在不可覆盖的领域。 */
    public static boolean hasUnoverwritableZone(BattleContext ctx, MutableBattleState st) {
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = 0; index < st.statusCount(); index++) {
            if (isPoolZone(catalog, st, index)) {
                SpecialStatusIr ir = catalog.rawById(st.statusId(index));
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
    private static boolean hasPointUpByHitPassive(com.hbr.planner.simulator.PartyMember member) {
        if (member == null || member.passives().isEmpty()) {
            return false;
        }
        for (var passive : member.passives()) {
            if (passive == null) {
                continue;
            }
            for (var part : passive.parts()) {
                if (part != null
                        && part.primitive() instanceof com.hbr.planner.model.ir.EffectPrimitive.ModifyOverDrive mod
                        && mod.mode() == com.hbr.planner.model.ir.OdModifyMode.POINT_UP_BY_HIT) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void mapAttackerSlot(
            StatusCatalog catalog,
            Accumulator accumulator,
            MutableBattleState st,
            int slotIndex,
            boolean normalAttack,
            boolean skipOdRiseByHit,
            boolean hasDriveEarringPassive,
            int attackHitCount) {
        int statusId = st.statusId(slotIndex);
        SpecialStatusIr ir = catalog.rawById(statusId);
        if (ir == null) {
            return;
        }
        String type = ir.type();
        String limitCategory = ir.limitCategory();
        double value = st.statusValue(slotIndex);
        boolean passive = st.statusPassive(slotIndex);

        if (isAttackUp(type, limitCategory)) {
            if (!attackUpEffective(type, normalAttack)) {
                return;
            }
            if (passive) {
                accumulator.passiveAtk += value;
            } else if (value > 0.0) {
                accumulator.buffs().add(buffRow(displayName(ir, statusId), value));
            }
            return;
        }
        if (isCriticalDamageUp(type, limitCategory)) {
            if (!passive && st.statusElementMask(slotIndex) == StatusCatalog.ELEMENT_NONE) {
                accumulator.activeNormalCritDmg += value;
            } else {
                accumulator.otherCritDmg += value;
            }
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
            } else if (frac >= 0.40) {
                tierRatio = 0.50;
            } else if (frac >= 0.20) {
                tierRatio = 0.25;
            } else if (frac >= 0.09) {
                tierRatio = 0.12;
            } else {
                tierRatio = 0.06;
            }
            if (passive) {
                if (tierRatio >= 0.40) {
                    accumulator.superChain += hits;
                } else if (tierRatio >= 0.20) {
                    accumulator.bigChain += hits;
                } else if (tierRatio >= 0.09) {
                    accumulator.midChain += hits;
                } else {
                    accumulator.smallChain += hits;
                }
            } else if (hits > 0) {
                // 主动浮游炮区分普通次数型（最多叠加 2 层）与单独发动（互斥取高）。
                double score = hits * tierRatio;
                if (ir.forcedOne()) {
                    double bestForced = accumulator.forcedFunnelHits * accumulator.forcedFunnelTierRatio;
                    if (score > bestForced || (score == bestForced && tierRatio > accumulator.forcedFunnelTierRatio)) {
                        accumulator.forcedFunnelHits = hits;
                        accumulator.forcedFunnelTierRatio = tierRatio;
                    }
                } else {
                    double score1 = accumulator.activeFunnelHits1 * accumulator.activeFunnelTierRatio1;
                    double score2 = accumulator.activeFunnelHits2 * accumulator.activeFunnelTierRatio2;
                    if (score > score1 || (score == score1 && tierRatio > accumulator.activeFunnelTierRatio1)) {
                        accumulator.activeFunnelHits2 = accumulator.activeFunnelHits1;
                        accumulator.activeFunnelTierRatio2 = accumulator.activeFunnelTierRatio1;
                        accumulator.activeFunnelHits1 = hits;
                        accumulator.activeFunnelTierRatio1 = tierRatio;
                    } else if (score > score2 || (score == score2 && tierRatio > accumulator.activeFunnelTierRatio2)) {
                        accumulator.activeFunnelHits2 = hits;
                        accumulator.activeFunnelTierRatio2 = tierRatio;
                    }
                }
            }
            return;
        }
        if (MIND_EYE.equals(type) || MIND_EYE.equals(limitCategory)) {
            accumulator.mindEye = true;
            // selectSlots 已对普通心眼截断至最多 2 层、单独发动截断至 1 层，直接累加支持双层叠乘。
            accumulator.mindEyeBonus += value;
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
                double effectiveRise = value;
                if (attackHitCount > 0
                        && value > 0.0
                        && (OD_RISE_BY_HIT.equals(type)
                                || (passive && hasDriveEarringPassive && OD_RISE.equals(type)))) {
                    effectiveRise = com.hbr.planner.core.od.OverdriveCalculator.earringBonusPercent(
                            attackHitCount, value);
                }
                accumulator.odRiseBonus += effectiveRise;
            }
            return;
        }
        if (WHITE_BONUS_TYPES.contains(type)) {
            double effectiveVal = ("FightingSpirit".equals(type) && value <= 1.0) ? 20.0 : value;
            // 除部队同步外，同种白值增益取最高值，不累加。
            accumulator.whiteBonus = Math.max(accumulator.whiteBonus, effectiveVal);
            return;
        }
        if (SUPER_BREAK.equals(type) || DAMAGE_RATE_LIMIT_UP.equals(type)) {
            accumulator.superBreakBonus = Math.max(
                    accumulator.superBreakBonus, normalizeBreakCapBonus(value, DEFAULT_BREAK_CAP_BONUS));
            return;
        }
        if (SUPER_BREAK_DOWN.equals(type)) {
            accumulator.superDownBonus = Math.max(
                    accumulator.superDownBonus, normalizeBreakCapBonus(value, DEFAULT_BREAK_CAP_BONUS));
            return;
        }
        if (ATTACK_DOWN.equals(type) || ATTACK_DOWN.equals(limitCategory)) {
            // 敌方对我方施加减攻按 (1 - X) 无上限乘算。
            accumulator.outgoingDamageMultiplier *= (1.0 - normalizeReductionRate(value));
        }
    }

    /**
     * 敌方目标状态映射。
     */
    private static void mapEnemySlot(
            StatusCatalog catalog, Accumulator accumulator, MutableBattleState st, int slotIndex) {
        int statusId = st.statusId(slotIndex);
        SpecialStatusIr ir = catalog.rawById(statusId);
        if (ir == null) {
            return;
        }
        String type = ir.type();
        String limitCategory = ir.limitCategory();
        double value = st.statusValue(slotIndex);

        if ((TAKEN_DAMAGE_LIMIT.equals(type) || statusId == TAKEN_DAMAGE_LIMIT_STATUS_ID)
                && value > 0.0) {
            // 多条承伤上限并存时取最小正值作为实际封顶值。
            accumulator.takenDamageLimit = accumulator.takenDamageLimit == 0.0
                    ? value
                    : Math.min(accumulator.takenDamageLimit, value);
            return;
        }
        if (DEFENSE_DOWN.equals(type) || DEFENSE_DOWN.equals(limitCategory)) {
            if (st.statusPassive(slotIndex)) {
                accumulator.passiveDef += value;
            } else if (value > 0.0) {
                accumulator.debuffs().add(debuffRow(displayName(ir, statusId), value));
            }
            return;
        }
        if (FRAGILE.equals(type) || FRAGILE.equals(limitCategory)) {
            if (value > 0.0) {
                // 脆弱归属减防乘区，仅在命中弱点时由 ActionResolver 并入减防乘区结算。
                accumulator.fragiles().add(debuffRow(displayName(ir, statusId), value));
            }
            return;
        }
        if (RESIST_DOWN.equals(type) || RESIST_DOWN.equals(limitCategory)) {
            if (value > 0.0) {
                accumulator.weaknesses().add(debuffRow(displayName(ir, statusId), value));
            }
            return;
        }
        if (DAMAGE_RATE_RESIST_DOWN.equals(type)) {
            accumulator.breakRateBonus += value;
            return;
        }
        if (DAMAGE_RATE_RESIST_UP.equals(type)) {
            // 敌人破坏率耐性按 (1 - 耐性) 独立乘算，不与破坏率上升 Buff 加减抵消。
            accumulator.enemyDrResist = Math.min(1.0, accumulator.enemyDrResist + normalizeReductionRate(value));
            return;
        }
        if (type.startsWith(TYPE_DEFENSE_UP_PREFIX) && !TYPE_BARRIER.equals(type)) {
            // 敌方加防对我方输出按 (1 - X) 无上限乘算。
            accumulator.outgoingDamageMultiplier *= (1.0 - normalizeReductionRate(value));
            return;
        }
        if (SUPER_BREAK.equals(type) || DAMAGE_RATE_LIMIT_UP.equals(type)) {
            accumulator.superBreakBonus = Math.max(
                    accumulator.superBreakBonus, normalizeBreakCapBonus(value, DEFAULT_BREAK_CAP_BONUS));
            return;
        }
        if (SUPER_BREAK_DOWN.equals(type)) {
            accumulator.superDownBonus = Math.max(
                    accumulator.superDownBonus, normalizeBreakCapBonus(value, DEFAULT_BREAK_CAP_BONUS));
            return;
        }
        // 敌方白值减益：灾厄(-20)、祸(每级-7，最高-70)、大灾厄/骇客/灵符(-100)，同种取幅度最大者。
        if ("Disaster".equals(type)) {
            double debuffVal = value > 1.0 ? value : 20.0;
            accumulator.enemyWhiteDebuff = Math.max(accumulator.enemyWhiteDebuff, debuffVal);
            return;
        }
        if ("Misfortune".equals(type)) {
            double debuffVal = value <= 10.0
                    ? Math.min(70.0, Math.max(1.0, value) * 7.0)
                    : Math.min(70.0, value);
            accumulator.enemyWhiteDebuff = Math.max(accumulator.enemyWhiteDebuff, debuffVal);
            return;
        }
        if ("Hacking".equals(type)
                || "GreatDisaster".equals(type)
                || "Calamity".equals(type)
                || "Talisman".equals(type)) {
            double debuffVal = value > 1.0 ? value : 100.0;
            accumulator.enemyWhiteDebuff = Math.max(accumulator.enemyWhiteDebuff, debuffVal);
        }
    }

    private static boolean isAttackUp(String type, String limitCategory) {
        return ATTACK_UP_LIMIT.equals(limitCategory) || ATTACK_UP_TYPES.contains(type);
    }

    /** W1 独立双层分桶限类：加攻、暴击率、爆伤、减防、属性减抗与脆弱。 */
    private static boolean isW1BucketedCategory(String type, String limitCategory) {
        String safeType = type == null ? "" : type;
        String safeLimit = limitCategory == null ? "" : limitCategory;
        return isAttackUp(safeType, safeLimit)
                || CRITICAL_RATE_UP.equals(safeType)
                || CRITICAL_RATE_UP.equals(safeLimit)
                || isCriticalDamageUp(safeType, safeLimit)
                || DEFENSE_DOWN.equals(safeType)
                || DEFENSE_DOWN.equals(safeLimit)
                || RESIST_DOWN.equals(safeType)
                || RESIST_DOWN.equals(safeLimit)
                || FRAGILE.equals(safeType)
                || FRAGILE.equals(safeLimit);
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

    // 线程局部复用 Accumulator；ModifierSnapshot 构造时 List.copyOf 冻结列表，清空内部列表不影响已返回快照。
    private static final ThreadLocal<Accumulator> MODIFIER_ACCUMULATOR =
            ThreadLocal.withInitial(Accumulator::new);

    /** 单次修正量聚合的局部累加器，三个列表延迟初始化以避免空列表分配。 */
    private static final class Accumulator {

        private List<BuffSkillInput> buffs;
        private List<DebuffSkillInput> debuffs;
        private List<DebuffSkillInput> weaknesses;
        private List<DebuffSkillInput> fragiles;

        void reset() {
            if (buffs != null) {
                buffs.clear();
            }
            if (debuffs != null) {
                debuffs.clear();
            }
            if (weaknesses != null) {
                weaknesses.clear();
            }
            if (fragiles != null) {
                fragiles.clear();
            }
            passiveAtk = 0.0;
            passiveDef = 0.0;
            activeNormalCritDmg = 0.0;
            otherCritDmg = 0.0;
            burstCritDmg = 0.0;
            critRateBonus = 0.0;
            forceCrit = false;
            superChain = 0;
            bigChain = 0;
            midChain = 0;
            smallChain = 0;
            mindEye = false;
            mindEyeBonus = 0.0;
            charged = false;
            chargeBonus = 0.0;
            breakRateBonus = 0.0;
            whiteBonus = 0.0;
            enemyWhiteDebuff = 0.0;
            superBreakBonus = 0.0;
            superDownBonus = 0.0;
            outgoingDamageMultiplier = 1.0;
            enemyDrResist = 0.0;
            odRiseBonus = 0.0;
            zone = BattleDslState.NO_ZONE;
            zoneMultiplier = 1.0;
            zoneElement = "";
            takenDamageLimit = 0.0;
            activeFunnelHits1 = 0;
            activeFunnelTierRatio1 = 0.0;
            activeFunnelHits2 = 0;
            activeFunnelTierRatio2 = 0.0;
            forcedFunnelHits = 0;
            forcedFunnelTierRatio = 0.0;
            activeSuperChain = 0;
            activeBigChain = 0;
            activeMidChain = 0;
            activeSmallChain = 0;
        }

        List<BuffSkillInput> buffs() {
            if (buffs == null) {
                buffs = new ArrayList<>();
            }
            return buffs;
        }

        List<DebuffSkillInput> debuffs() {
            if (debuffs == null) {
                debuffs = new ArrayList<>();
            }
            return debuffs;
        }

        List<DebuffSkillInput> weaknesses() {
            if (weaknesses == null) {
                weaknesses = new ArrayList<>();
            }
            return weaknesses;
        }

        List<DebuffSkillInput> fragiles() {
            if (fragiles == null) {
                fragiles = new ArrayList<>();
            }
            return fragiles;
        }

        List<BuffSkillInput> buffsOrEmpty() {
            return buffs == null ? List.of() : buffs;
        }

        List<DebuffSkillInput> debuffsOrEmpty() {
            return debuffs == null ? List.of() : debuffs;
        }

        List<DebuffSkillInput> weaknessesOrEmpty() {
            return weaknesses == null ? List.of() : weaknesses;
        }

        List<DebuffSkillInput> fragilesOrEmpty() {
            return fragiles == null ? List.of() : fragiles;
        }

        private double passiveAtk;
        private double passiveDef;
        private double activeNormalCritDmg;
        private double otherCritDmg;
        private double burstCritDmg;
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
        private double enemyWhiteDebuff;
        private double superBreakBonus;
        private double superDownBonus;
        private double outgoingDamageMultiplier = 1.0;
        private double enemyDrResist;
        private double odRiseBonus;
        private String zone = BattleDslState.NO_ZONE;
        private double zoneMultiplier = 1.0;
        private String zoneElement = "";
        /** 敌方承伤上限封顶值，取多条保护中的最小正值；0.0 表示无上限。 */
        private double takenDamageLimit = 0.0;
        /** 主动浮游炮普通次数型最强两条的 hit 数与档位倍率。 */
        private int activeFunnelHits1 = 0;
        private double activeFunnelTierRatio1 = 0.0;
        private int activeFunnelHits2 = 0;
        private double activeFunnelTierRatio2 = 0.0;
        /** 主动浮游炮单独发动最强一条的 hit 数与档位倍率。 */
        private int forcedFunnelHits = 0;
        private double forcedFunnelTierRatio = 0.0;
        /** 各档位主动浮游炮 hit 数，被动浮游炮不计入。 */
        private int activeSuperChain = 0;
        private int activeBigChain = 0;
        private int activeMidChain = 0;
        private int activeSmallChain = 0;
    }
}
