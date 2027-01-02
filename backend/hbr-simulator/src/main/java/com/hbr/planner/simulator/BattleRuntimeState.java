package com.hbr.planner.simulator;

import java.util.Arrays;
import java.util.Objects;

/** 不可变战斗状态公开视图。 */
public final class BattleRuntimeState {

    public static final int PARTY_SLOTS = 6;
    public static final int FRONT_SLOTS = 3;
    public static final int MAX_ENEMY_SLOTS = 3;
    public static final int ENEMY_SLOT_0 = -1;
    public static final int ENEMY_SLOT_1 = -2;
    public static final int ENEMY_SLOT_2 = -3;
    public static final int ENEMY_TARGET_INDEX = ENEMY_SLOT_0;
    /** 空数组常量，供待执行 OD 队列为空及空状态池共享，避免无谓分配。 */
    static final int[] EMPTY_INTS = new int[0];
    static final double[] EMPTY_DOUBLES = new double[0];
    static final boolean[] EMPTY_BOOLEANS = new boolean[0];

    /** 判断目标索引是否指向敌方槽位（-1 / -2 / -3）。 */
    public static boolean isEnemyTarget(int targetIndex) {
        return targetIndex <= ENEMY_SLOT_0 && targetIndex >= -MAX_ENEMY_SLOTS;
    }

    /** 将敌方目标索引（-1/-2/-3）映射为槽位索引（0/1/2）；非法索引返回 -1。 */
    public static int enemySlotFromTargetIndex(int targetIndex) {
        return isEnemyTarget(targetIndex) ? -(targetIndex + 1) : -1;
    }

    /** 将敌方槽位索引（0/1/2）映射为状态池目标索引（-1/-2/-3）。 */
    public static int targetIndexForEnemySlot(int slot) {
        if (slot < 0 || slot >= MAX_ENEMY_SLOTS) {
            throw new IndexOutOfBoundsException("敌方槽位越界: " + slot);
        }
        return -(slot + 1);
    }

    private final int turn;
    private final int subTurn;
    private final TurnKind turnKind;
    private final int[] sp;
    private final int[] ep;
    private final double[] dp;
    private final double[] hp;
    private final int[] token;
    private final int[] morale;
    private final int[] motivation;
    private final int[] fireMark;
    private final int[] iceMark;
    private final int[] lightMark;
    private final int[] thunderMark;
    private final int[] darkMark;
    private final int[] specialGauge;
    private final int[] order;
    private final int[] skillUses;
    private final int[] skillCastCounts;
    private final int[] skillUseOffsets;
    private final int[] skillCooldowns;
    private final double odGauge;
    private final int activeOdLevel;
    private final int odTurnsRemaining;
    private final int[] pendingOdQueue;
    private final int pendingOdCount;
    private final int extraTurnMask;
    private final boolean suspendedNormalTurn;
    private final boolean[] enemyAlive;
    private final String[] enemyLabels;
    private final int[] enemyBarIndices;
    private final double[] enemyDps;
    private final double[] enemyHps;
    private final double[] enemyBreakRates;
    private final boolean[] enemyBrokens;
    private final int[] enemyElementShieldRemainings;
    private final int[] enemyBreakDownTurns;
    private final int[] enemyChargeSteps;
    private final int[] enemyPatternCursors;
    private final long[] enemyOncePatternMasks;
    private final String zoneElement;
    private final int paramBorderBonus;
    private final double maxBreakRateOverride;
    private final int minOdLevel;
    private final int skillUseLimit;
    private final int odSpHealReductionBps;
    private final int turnLimitOverride;
    private final int[] statusIds;
    private final double[] statusValues;
    private final int[] statusRemainings;
    private final int[] statusOwners;
    private final int[] statusTargets;
    private final boolean[] statusIsPassive;
    private final int[] statusExitConds;
    private final int[] statusElementMasks;
    private final int statusCount;
    // 运行时技能形态覆盖表：不可变快照持有精确长度数组（空表共享 EMPTY_INTS）。
    private final int[] skillFormOverrideKeys;
    private final int[] skillFormOverrideValues;
    private final int skillFormOverrideCount;
    // RoleAbility 运行时标记与 DSL/机制计数器（定长数组允许为 null，语义等价全 0）。
    private final int ogreModeMask;
    private final int ogreRecoilMask;
    private final boolean allOutAttackAvailable;
    private final boolean allOutAttackUsed;
    private final int machinaDemonUsesBits;
    private final int[] breakHitCounts;
    private final int[] removeDebuffCounts;
    private final int[] additionalHitCountKeys;
    private final int[] additionalHitCountValues;
    private final int additionalHitCountSize;
    private final int[] enemyCountdownTurns;
    private final int[] infantilizedLevels;
    private final double totalDamage;
    private final double maxSingleDamage;
    private final int reinforcedMask;
    private final String[] reinforcedElement;
    private final int divineMightMask;
    private final double[] enemyInscriptionDamages;
    private final int[] enemyInscriptionHitsArr;
    private final double synchroGauge;
    private final boolean synchroBurstActive;
    private final boolean synchroFullOdGranted;
    private final boolean synchroBacklineActionUnlocked;
    private final double elementTranscendenceGauge;
    private final boolean elementTranscendenceBurstActive;
    private final boolean elementTranscendenceFullOdGranted;

    BattleRuntimeState(MutableBattleState source) {
        this.turn = source.turn();
        this.subTurn = source.subTurn();
        this.turnKind = source.turnKind();
        this.sp = source.rawSp();
        source.markSpShared();
        // 较少变动的队伍数组与状态池通过写时复制直接共享不可变数组，dp/hp/statusValues 在写入时已执行 canonical。
        this.ep = source.rawEp();
        this.dp = source.rawDp();
        this.hp = source.rawHp();
        this.token = source.rawToken();
        source.markPartyVitalsShared();
        this.morale = source.rawMorale();
        this.motivation = source.rawMotivation();
        this.fireMark = source.rawFireMark();
        this.iceMark = source.rawIceMark();
        int[] sourceLightMark = source.rawLightMark();
        this.lightMark = sourceLightMark == null ? null : sourceLightMark.clone();
        int[] sourceThunderMark = source.rawThunderMark();
        this.thunderMark = sourceThunderMark == null ? null : sourceThunderMark.clone();
        int[] sourceDarkMark = source.rawDarkMark();
        this.darkMark = sourceDarkMark == null ? null : sourceDarkMark.clone();
        this.specialGauge = source.rawSpecialGauge();
        source.markPartyGaugesShared();
        this.order = source.rawOrder();
        source.markOrderShared();
        this.skillUses = source.rawSkillUses();
        this.skillCastCounts = source.rawSkillCastCounts();
        source.markSkillCountersShared();
        this.skillUseOffsets = source.rawSkillUseOffsets();
        this.skillCooldowns = source.rawSkillCooldowns();
        if (this.skillCooldowns != null) {
            source.markSkillCooldownsShared();
        }
        this.odGauge = canonical(source.odGauge());
        this.activeOdLevel = source.activeOdLevel();
        this.odTurnsRemaining = source.odTurnsRemaining();
        this.pendingOdCount = source.pendingOdCount();
        this.pendingOdQueue = this.pendingOdCount == 0
                ? EMPTY_INTS
                : Arrays.copyOf(source.rawPendingOdQueue(), this.pendingOdCount);
        this.extraTurnMask = source.extraTurnMask();
        this.suspendedNormalTurn = source.suspendedNormalTurn();
        this.enemyAlive = source.rawEnemyAlive();
        this.enemyLabels = source.rawEnemyLabels();
        this.enemyBarIndices = source.rawEnemyBarIndices();
        // MutableBattleState 写入这三个数组时已执行 canonical，通过写时复制直接共享不可变数组。
        this.enemyDps = source.rawEnemyDps();
        this.enemyHps = source.rawEnemyHps();
        this.enemyBreakRates = source.rawEnemyBreakRates();
        source.markEnemyStatsShared();
        this.enemyBrokens = source.rawEnemyBrokens();
        this.enemyElementShieldRemainings = source.rawEnemyElementShieldRemainings();
        this.enemyBreakDownTurns = source.rawEnemyBreakDownTurns();
        this.enemyChargeSteps = source.rawEnemyChargeSteps();
        this.enemyPatternCursors = source.rawEnemyPatternCursors();
        this.enemyOncePatternMasks = source.rawEnemyOncePatternMasks();
        source.markEnemyMetaShared();
        this.zoneElement = source.zoneElement();
        this.paramBorderBonus = source.paramBorderBonus();
        this.maxBreakRateOverride = canonical(source.maxBreakRateOverride());
        this.minOdLevel = source.minOdLevel();
        this.skillUseLimit = source.skillUseLimit();
        this.odSpHealReductionBps = source.odSpHealReductionBps();
        this.turnLimitOverride = source.turnLimitOverride();
        this.statusCount = source.statusCount();
        if (this.statusCount == 0) {
            this.statusIds = EMPTY_INTS;
            this.statusValues = EMPTY_DOUBLES;
            this.statusRemainings = EMPTY_INTS;
            this.statusOwners = EMPTY_INTS;
            this.statusTargets = EMPTY_INTS;
            this.statusIsPassive = EMPTY_BOOLEANS;
            this.statusExitConds = EMPTY_INTS;
            this.statusElementMasks = EMPTY_INTS;
        } else if (source.rawStatusIds().length == this.statusCount) {
            this.statusIds = source.rawStatusIds();
            this.statusValues = source.rawStatusValues();
            this.statusRemainings = source.rawStatusRemainings();
            this.statusOwners = source.rawStatusOwners();
            this.statusTargets = source.rawStatusTargets();
            this.statusIsPassive = source.rawStatusIsPassive();
            this.statusExitConds = source.rawStatusExitConds();
            this.statusElementMasks = source.rawStatusElementMasks();
            source.markStatusShared();
        } else {
            this.statusIds = Arrays.copyOf(source.rawStatusIds(), this.statusCount);
            this.statusValues = Arrays.copyOf(source.rawStatusValues(), this.statusCount);
            this.statusRemainings = Arrays.copyOf(source.rawStatusRemainings(), this.statusCount);
            this.statusOwners = Arrays.copyOf(source.rawStatusOwners(), this.statusCount);
            this.statusTargets = Arrays.copyOf(source.rawStatusTargets(), this.statusCount);
            this.statusIsPassive = Arrays.copyOf(source.rawStatusIsPassive(), this.statusCount);
            this.statusExitConds = Arrays.copyOf(source.rawStatusExitConds(), this.statusCount);
            this.statusElementMasks = Arrays.copyOf(source.rawStatusElementMasks(), this.statusCount);
        }
        this.skillFormOverrideCount = source.skillFormOverrideCount();
        if (this.skillFormOverrideCount == 0) {
            this.skillFormOverrideKeys = EMPTY_INTS;
            this.skillFormOverrideValues = EMPTY_INTS;
        } else {
            // 与状态池一致走写时复制共享，仅比较逻辑前缀，避免每次冻结复制覆盖表。
            this.skillFormOverrideKeys = source.rawSkillFormOverrideKeys();
            this.skillFormOverrideValues = source.rawSkillFormOverrideValues();
            source.markSkillFormOverrideShared();
        }
        this.ogreModeMask = source.ogreModeMask();
        this.ogreRecoilMask = source.ogreRecoilMask();
        this.allOutAttackAvailable = source.allOutAttackAvailable();
        this.allOutAttackUsed = source.allOutAttackUsed();
        this.machinaDemonUsesBits = source.machinaDemonUsesBits();
        this.breakHitCounts = source.rawBreakHitCounts();
        this.removeDebuffCounts = source.rawRemoveDebuffCounts();
        this.enemyCountdownTurns = source.rawEnemyCountdownTurns();
        this.infantilizedLevels = source.rawInfantilizedLevels();
        source.markGimmickCountersShared();
        this.additionalHitCountSize = source.additionalHitCountSize();
        if (this.additionalHitCountSize == 0) {
            this.additionalHitCountKeys = EMPTY_INTS;
            this.additionalHitCountValues = EMPTY_INTS;
        } else {
            this.additionalHitCountKeys = source.rawAdditionalHitCountKeys();
            this.additionalHitCountValues = source.rawAdditionalHitCountValues();
            source.markAdditionalHitCountsShared();
        }
        this.totalDamage = canonical(source.totalDamage());
        this.maxSingleDamage = canonical(source.maxSingleDamage());
        this.reinforcedMask = source.reinforcedMask();
        String[] sourceReinforcedElement = source.rawReinforcedElement();
        this.reinforcedElement = sourceReinforcedElement == null ? null : sourceReinforcedElement.clone();
        this.divineMightMask = source.divineMightMask();
        double[] sourceInscriptionDamages = source.rawEnemyInscriptionDamages();
        this.enemyInscriptionDamages = sourceInscriptionDamages == null ? null : sourceInscriptionDamages.clone();
        int[] sourceInscriptionHits = source.rawEnemyInscriptionHits();
        this.enemyInscriptionHitsArr = sourceInscriptionHits == null ? null : sourceInscriptionHits.clone();
        this.synchroGauge = canonical(source.synchroGauge());
        this.synchroBurstActive = source.synchroBurstActive();
        this.synchroFullOdGranted = source.synchroFullOdGranted();
        this.synchroBacklineActionUnlocked = source.synchroBacklineActionUnlocked();
        this.elementTranscendenceGauge = canonical(source.elementTranscendenceGauge());
        this.elementTranscendenceBurstActive = source.elementTranscendenceBurstActive();
        this.elementTranscendenceFullOdGranted = source.elementTranscendenceFullOdGranted();
    }

    /** 不可变快照之间共享内部只读数组的浅拷贝，绝不克隆空数组。 */
    private BattleRuntimeState(BattleRuntimeState source) {
        this.turn = source.turn;
        this.subTurn = source.subTurn;
        this.turnKind = source.turnKind;
        this.sp = source.sp;
        this.ep = source.ep;
        this.dp = source.dp;
        this.hp = source.hp;
        this.token = source.token;
        this.morale = source.morale;
        this.motivation = source.motivation;
        this.fireMark = source.fireMark;
        this.iceMark = source.iceMark;
        this.lightMark = source.lightMark;
        this.thunderMark = source.thunderMark;
        this.darkMark = source.darkMark;
        this.specialGauge = source.specialGauge;
        this.order = source.order;
        this.skillUses = source.skillUses;
        this.skillCastCounts = source.skillCastCounts;
        this.skillUseOffsets = source.skillUseOffsets;
        this.skillCooldowns = source.skillCooldowns;
        this.odGauge = source.odGauge;
        this.activeOdLevel = source.activeOdLevel;
        this.odTurnsRemaining = source.odTurnsRemaining;
        this.pendingOdQueue = source.pendingOdQueue;
        this.pendingOdCount = source.pendingOdCount;
        this.extraTurnMask = source.extraTurnMask;
        this.suspendedNormalTurn = source.suspendedNormalTurn;
        this.enemyAlive = source.enemyAlive;
        this.enemyLabels = source.enemyLabels;
        this.enemyBarIndices = source.enemyBarIndices;
        this.enemyDps = source.enemyDps;
        this.enemyHps = source.enemyHps;
        this.enemyBreakRates = source.enemyBreakRates;
        this.enemyBrokens = source.enemyBrokens;
        this.enemyElementShieldRemainings = source.enemyElementShieldRemainings;
        this.enemyBreakDownTurns = source.enemyBreakDownTurns;
        this.enemyChargeSteps = source.enemyChargeSteps;
        this.enemyPatternCursors = source.enemyPatternCursors;
        this.enemyOncePatternMasks = source.enemyOncePatternMasks;
        this.zoneElement = source.zoneElement;
        this.paramBorderBonus = source.paramBorderBonus;
        this.maxBreakRateOverride = source.maxBreakRateOverride;
        this.minOdLevel = source.minOdLevel;
        this.skillUseLimit = source.skillUseLimit;
        this.odSpHealReductionBps = source.odSpHealReductionBps;
        this.turnLimitOverride = source.turnLimitOverride;
        this.statusIds = source.statusIds;
        this.statusValues = source.statusValues;
        this.statusRemainings = source.statusRemainings;
        this.statusOwners = source.statusOwners;
        this.statusTargets = source.statusTargets;
        this.statusIsPassive = source.statusIsPassive;
        this.statusExitConds = source.statusExitConds;
        this.statusElementMasks = source.statusElementMasks;
        this.statusCount = source.statusCount;
        this.skillFormOverrideKeys = source.skillFormOverrideKeys;
        this.skillFormOverrideValues = source.skillFormOverrideValues;
        this.skillFormOverrideCount = source.skillFormOverrideCount;
        this.ogreModeMask = source.ogreModeMask;
        this.ogreRecoilMask = source.ogreRecoilMask;
        this.allOutAttackAvailable = source.allOutAttackAvailable;
        this.allOutAttackUsed = source.allOutAttackUsed;
        this.machinaDemonUsesBits = source.machinaDemonUsesBits;
        this.breakHitCounts = source.breakHitCounts;
        this.removeDebuffCounts = source.removeDebuffCounts;
        this.additionalHitCountKeys = source.additionalHitCountKeys;
        this.additionalHitCountValues = source.additionalHitCountValues;
        this.additionalHitCountSize = source.additionalHitCountSize;
        this.enemyCountdownTurns = source.enemyCountdownTurns;
        this.infantilizedLevels = source.infantilizedLevels;
        this.totalDamage = source.totalDamage;
        this.maxSingleDamage = source.maxSingleDamage;
        this.reinforcedMask = source.reinforcedMask;
        this.reinforcedElement = source.reinforcedElement;
        this.divineMightMask = source.divineMightMask;
        this.enemyInscriptionDamages = source.enemyInscriptionDamages;
        this.enemyInscriptionHitsArr = source.enemyInscriptionHitsArr;
        this.synchroGauge = source.synchroGauge;
        this.synchroBurstActive = source.synchroBurstActive;
        this.synchroFullOdGranted = source.synchroFullOdGranted;
        this.synchroBacklineActionUnlocked = source.synchroBacklineActionUnlocked;
        this.elementTranscendenceGauge = source.elementTranscendenceGauge;
        this.elementTranscendenceBurstActive = source.elementTranscendenceBurstActive;
        this.elementTranscendenceFullOdGranted = source.elementTranscendenceFullOdGranted();
    }

    private static double[] canonical(double[] values) {
        double[] result = values.clone();
        for (int index = 0; index < result.length; index++) {
            result[index] = canonical(result[index]);
        }
        return result;
    }

    private static double[] canonical(double[] values, int length) {
        double[] result = Arrays.copyOf(values, length);
        for (int index = 0; index < result.length; index++) {
            result[index] = canonical(result[index]);
        }
        return result;
    }

    private static double canonical(double value) {
        return value == 0.0 ? 0.0 : value;
    }

    public int turn() {
        return turn;
    }

    public int subTurn() {
        return subTurn;
    }

    public TurnKind turnKind() {
        return turnKind;
    }

    public int partySize() {
        return sp.length;
    }

    public int[] sp() {
        return sp.clone();
    }

    public int sp(int index) {
        return sp[index];
    }

    public int[] ep() {
        return ep.clone();
    }

    public int ep(int index) {
        return ep[index];
    }

    public double[] dp() {
        return dp.clone();
    }

    public double dp(int index) {
        return dp[index];
    }

    public double[] hp() {
        return hp.clone();
    }

    public double hp(int index) {
        return hp[index];
    }

    public int[] token() {
        return token.clone();
    }

    public int token(int index) {
        return token[index];
    }

    public int[] morale() {
        return morale.clone();
    }

    public int morale(int index) {
        return morale[index];
    }

    public int[] motivation() {
        return motivation.clone();
    }

    public int motivation(int index) {
        return motivation[index];
    }

    public int[] fireMark() {
        return fireMark.clone();
    }

    public int fireMark(int index) {
        return fireMark[index];
    }

    public int[] iceMark() {
        return iceMark.clone();
    }

    public int iceMark(int index) {
        return iceMark[index];
    }

    /** 返回内部光/雷/暗印记数组引用，可能为 {@code null}，仅供同包状态拷贝使用。 */
    int[] rawLightMark() {
        return lightMark;
    }

    int[] rawThunderMark() {
        return thunderMark;
    }

    int[] rawDarkMark() {
        return darkMark;
    }

    public int[] lightMark() {
        return lightMark == null ? new int[sp.length] : lightMark.clone();
    }

    public int lightMark(int index) {
        checkPartyIndex(index);
        return lightMark == null ? 0 : lightMark[index];
    }

    public int[] thunderMark() {
        return thunderMark == null ? new int[sp.length] : thunderMark.clone();
    }

    public int thunderMark(int index) {
        checkPartyIndex(index);
        return thunderMark == null ? 0 : thunderMark[index];
    }

    public int[] darkMark() {
        return darkMark == null ? new int[sp.length] : darkMark.clone();
    }

    public int darkMark(int index) {
        checkPartyIndex(index);
        return darkMark == null ? 0 : darkMark[index];
    }

    /** 返回成员当前五种属性印记中的最高等级。 */
    public int maxElementMark(int index) {
        int max = fireMark[index];
        if (iceMark[index] > max) {
            max = iceMark[index];
        }
        if (lightMark != null && lightMark[index] > max) {
            max = lightMark[index];
        }
        if (thunderMark != null && thunderMark[index] > max) {
            max = thunderMark[index];
        }
        if (darkMark != null && darkMark[index] > max) {
            max = darkMark[index];
        }
        return max;
    }

    public int[] specialGauge() {
        return specialGauge.clone();
    }

    public int specialGauge(int index) {
        return specialGauge[index];
    }

    public int[] order() {
        return order.clone();
    }

    public int order(int position) {
        return order[position];
    }

    public int[] skillUses() {
        return skillUses.clone();
    }

    /** 返回扁平技能槽位的剩余使用次数，零分配读取。 */
    public int skillUse(int flatIndex) {
        return skillUses[flatIndex];
    }

    /** 返回扁平技能使用次数数组长度，零分配读取。 */
    public int skillUseLength() {
        return skillUses.length;
    }

    /** 返回成员在扁平技能数组中的起始偏移，零分配读取。 */
    public int skillUseOffset(int memberIndex) {
        return skillUseOffsets[memberIndex];
    }

    public int[] skillCastCounts() {
        return skillCastCounts.clone();
    }

    public int skillCastCount(int memberIndex, int skillIndex) {
        return skillCastCounts[skillUseOffsets[memberIndex] + skillIndex];
    }

    public int[] skillUseOffsets() {
        return skillUseOffsets.clone();
    }

    /** 返回内部技能再释放冷却数组引用，可能为 {@code null}，仅供同包状态拷贝使用。 */
    int[] rawSp() {
        return sp;
    }

    int[] rawSkillUses() {
        return skillUses;
    }

    int[] rawSkillCastCounts() {
        return skillCastCounts;
    }

    int[] rawSkillCooldowns() {
        return skillCooldowns;
    }

    /** 返回指定成员技能当前的再释放冷却回合数；未处于冷却返回 0。 */
    public int skillCooldown(int memberIndex, int skillIndex) {
        return skillCooldowns == null ? 0 : skillCooldowns[skillUseOffsets[memberIndex] + skillIndex];
    }

    public double odGauge() {
        return odGauge;
    }

    public int activeOdLevel() {
        return activeOdLevel;
    }

    public int odTurnsRemaining() {
        return odTurnsRemaining;
    }

    public int[] pendingOdQueue() {
        return pendingOdQueue.clone();
    }

    public int pendingOdCount() {
        return pendingOdCount;
    }

    /** 读取待执行 OD 队列指定位置的值，零分配。 */
    public int pendingOdAt(int index) {
        return pendingOdQueue[index];
    }

    public int extraTurnMask() {
        return extraTurnMask;
    }

    /** 返回是否存在因开启前置 OD 而挂起、尚未恢复行动的主回合。 */
    public boolean suspendedNormalTurn() {
        return suspendedNormalTurn;
    }

    private static void checkEnemySlot(int slot) {
        if (slot < 0 || slot >= MAX_ENEMY_SLOTS) {
            throw new IndexOutOfBoundsException("敌方槽位越界: " + slot);
        }
    }

    public boolean[] enemyAlive() {
        return enemyAlive.clone();
    }

    public boolean enemyAlive(int slot) {
        checkEnemySlot(slot);
        return enemyAlive[slot];
    }

    public int aliveEnemyCount() {
        int count = 0;
        for (boolean alive : enemyAlive) {
            if (alive) {
                count++;
            }
        }
        return count;
    }

    public String[] enemyLabels() {
        return enemyLabels.clone();
    }

    public String enemyLabel(int slot) {
        checkEnemySlot(slot);
        return enemyLabels[slot];
    }

    public int[] enemyBarIndices() {
        return enemyBarIndices.clone();
    }

    public int enemyBarIndex(int slot) {
        checkEnemySlot(slot);
        return enemyBarIndices[slot];
    }

    public double[] enemyDps() {
        return enemyDps.clone();
    }

    public double enemyDp(int slot) {
        checkEnemySlot(slot);
        return enemyDps[slot];
    }

    public double[] enemyHps() {
        return enemyHps.clone();
    }

    public double enemyHp(int slot) {
        checkEnemySlot(slot);
        return enemyHps[slot];
    }

    public double[] enemyBreakRates() {
        return enemyBreakRates.clone();
    }

    public double enemyBreakRate(int slot) {
        checkEnemySlot(slot);
        return enemyBreakRates[slot];
    }

    public boolean[] enemyBrokens() {
        return enemyBrokens.clone();
    }

    public boolean enemyBroken(int slot) {
        checkEnemySlot(slot);
        return enemyBrokens[slot];
    }

    public int[] enemyElementShieldRemainings() {
        return enemyElementShieldRemainings.clone();
    }

    public int enemyElementShieldRemaining(int slot) {
        checkEnemySlot(slot);
        return enemyElementShieldRemainings[slot];
    }

    /** 返回全部敌方槽位的破盾倒地剩余回合数组拷贝。 */
    public int[] enemyBreakDownTurns() {
        return enemyBreakDownTurns == null ? new int[MAX_ENEMY_SLOTS] : enemyBreakDownTurns.clone();
    }

    /** 返回指定敌方槽位的破盾倒地剩余回合数。 */
    public int enemyBreakDownTurn(int slot) {
        checkEnemySlot(slot);
        return enemyBreakDownTurns == null ? 0 : enemyBreakDownTurns[slot];
    }

    /** 返回全部敌方槽位的蓄力段数数组拷贝。 */
    public int[] enemyChargeSteps() {
        return enemyChargeSteps == null ? new int[MAX_ENEMY_SLOTS] : enemyChargeSteps.clone();
    }

    /** 返回指定敌方槽位的蓄力段数。 */
    public int enemyChargeStep(int slot) {
        checkEnemySlot(slot);
        return enemyChargeSteps == null ? 0 : enemyChargeSteps[slot];
    }

    /** 返回全部敌方槽位的行动模式游标数组拷贝。 */
    public int[] enemyPatternCursors() {
        return enemyPatternCursors == null ? new int[MAX_ENEMY_SLOTS] : enemyPatternCursors.clone();
    }

    /** 返回指定敌方槽位的行动模式游标。 */
    public int enemyPatternCursor(int slot) {
        checkEnemySlot(slot);
        return enemyPatternCursors == null ? 0 : enemyPatternCursors[slot];
    }

    /** 返回全部敌方槽位的单次行动条目位掩码数组拷贝。 */
    public long[] enemyOncePatternMasks() {
        return enemyOncePatternMasks == null ? new long[MAX_ENEMY_SLOTS] : enemyOncePatternMasks.clone();
    }

    /** 返回指定敌方槽位的单次行动条目位掩码。 */
    public long enemyOncePatternMask(int slot) {
        checkEnemySlot(slot);
        return enemyOncePatternMasks == null ? 0L : enemyOncePatternMasks[slot];
    }

    public int barIndex() {
        return enemyBarIndices[0];
    }

    public double enemyDp() {
        return enemyDps[0];
    }

    public double enemyHp() {
        return enemyHps[0];
    }

    public double breakRate() {
        return enemyBreakRates[0];
    }

    public boolean broken() {
        return enemyBrokens[0];
    }

    public int elementShieldRemaining() {
        return enemyElementShieldRemainings[0];
    }

    public String zoneElement() {
        return zoneElement;
    }

    public int paramBorderBonus() {
        return paramBorderBonus;
    }

    public double maxBreakRateOverride() {
        return maxBreakRateOverride;
    }

    public int minOdLevel() {
        return minOdLevel;
    }

    public int skillUseLimit() {
        return skillUseLimit;
    }

    public int odSpHealReductionBps() {
        return odSpHealReductionBps;
    }

    public int turnLimitOverride() {
        return turnLimitOverride;
    }

    public int statusCount() {
        return statusCount;
    }

    /** 读取状态池指定槽位的状态 ID，零分配。 */
    public int statusId(int index) {
        return statusIds[index];
    }

    /** 读取状态池指定槽位的数值，零分配。 */
    public double statusValue(int index) {
        return statusValues[index];
    }

    /** 读取状态池指定槽位的剩余回合，零分配。 */
    public int statusRemaining(int index) {
        return statusRemainings[index];
    }

    /** 读取状态池指定槽位的施加者索引，零分配。 */
    public int statusOwner(int index) {
        return statusOwners[index];
    }

    /** 读取状态池指定槽位的目标索引，零分配。 */
    public int statusTarget(int index) {
        return statusTargets[index];
    }

    /** 读取状态池指定槽位是否被动，零分配。 */
    public boolean statusIsPassive(int index) {
        return statusIsPassive[index];
    }

    /** 读取状态池指定槽位的离场条件编码，零分配。 */
    public int statusExitCond(int index) {
        return statusExitConds[index];
    }

    public int[] statusIds() {
        return statusIds.clone();
    }

    public double[] statusValues() {
        return statusValues.clone();
    }

    public int[] statusRemainings() {
        return statusRemainings.clone();
    }

    public int[] statusOwners() {
        return statusOwners.clone();
    }

    public int[] statusTargets() {
        return statusTargets.clone();
    }

    public boolean[] statusIsPassive() {
        return statusIsPassive.clone();
    }

    public int[] statusExitConds() {
        return statusExitConds.clone();
    }

    /** 返回当前生效状态对应的属性位掩码数组。 */
    public int[] statusElementMasks() {
        return statusElementMasks.clone();
    }

    /** 返回指定状态槽位的属性位掩码。 */
    public int statusElementMask(int index) {
        return statusElementMasks[index];
    }

    /** 读取指定成员某基础技能当前的形态覆盖技能 ID，未覆盖时返回 0。 */
    public int skillFormOverride(int memberIndex, int baseSkillId) {
        int key = MutableBattleState.skillFormKey(memberIndex, baseSkillId);
        for (int i = 0; i < skillFormOverrideCount; i++) {
            if (skillFormOverrideKeys[i] == key) {
                return skillFormOverrideValues[i];
            }
        }
        return 0;
    }

    public int skillFormOverrideCount() {
        return skillFormOverrideCount;
    }

    /** 读取覆盖表指定位置的编码键，零分配。 */
    public int skillFormOverrideKeyAt(int index) {
        return skillFormOverrideKeys[index];
    }

    /** 读取覆盖表指定位置的覆盖技能 ID，零分配。 */
    public int skillFormOverrideValueAt(int index) {
        return skillFormOverrideValues[index];
    }

    public int[] skillFormOverrideKeys() {
        return skillFormOverrideCount == 0 ? EMPTY_INTS : Arrays.copyOf(skillFormOverrideKeys, skillFormOverrideCount);
    }

    public int[] skillFormOverrideValues() {
        return skillFormOverrideCount == 0 ? EMPTY_INTS : Arrays.copyOf(skillFormOverrideValues, skillFormOverrideCount);
    }

    public int ogreModeMask() {
        return ogreModeMask;
    }

    public boolean ogreMode(int memberIndex) {
        checkPartyIndex(memberIndex);
        return (ogreModeMask & (1 << memberIndex)) != 0;
    }

    public int ogreRecoilMask() {
        return ogreRecoilMask;
    }

    public boolean ogreRecoil(int memberIndex) {
        checkPartyIndex(memberIndex);
        return (ogreRecoilMask & (1 << memberIndex)) != 0;
    }

    public boolean allOutAttackAvailable() {
        return allOutAttackAvailable;
    }

    public boolean allOutAttackUsed() {
        return allOutAttackUsed;
    }

    public int machinaDemonUsesBits() {
        return machinaDemonUsesBits;
    }

    /** 返回指定成员「魔界骑兵启动」Alt 按钮剩余可用次数（0..3）。 */
    public int machinaDemonRemaining(int memberIndex) {
        checkPartyIndex(memberIndex);
        return (machinaDemonUsesBits >>> (memberIndex * 2)) & 0b11;
    }

    public int breakHitCount(int memberIndex) {
        checkPartyIndex(memberIndex);
        return breakHitCounts == null ? 0 : breakHitCounts[memberIndex];
    }

    public int[] breakHitCounts() {
        return breakHitCounts == null ? new int[sp.length] : breakHitCounts.clone();
    }

    public int removeDebuffCount(int memberIndex) {
        checkPartyIndex(memberIndex);
        return removeDebuffCounts == null ? 0 : removeDebuffCounts[memberIndex];
    }

    public int[] removeDebuffCounts() {
        return removeDebuffCounts == null ? new int[sp.length] : removeDebuffCounts.clone();
    }

    public int additionalHitCount(int memberIndex, int triggerTypeId) {
        int key = (memberIndex << 24) | (triggerTypeId & 0x00FFFFFF);
        for (int i = 0; i < additionalHitCountSize; i++) {
            if (additionalHitCountKeys[i] == key) {
                return additionalHitCountValues[i];
            }
        }
        return 0;
    }

    public int additionalHitCountSize() {
        return additionalHitCountSize;
    }

    /** 读取追击计数表指定位置的编码键，零分配。 */
    public int additionalHitCountKeyAt(int index) {
        return additionalHitCountKeys[index];
    }

    /** 读取追击计数表指定位置的计数值，零分配。 */
    public int additionalHitCountValueAt(int index) {
        return additionalHitCountValues[index];
    }

    public int[] additionalHitCountKeys() {
        return additionalHitCountSize == 0 ? EMPTY_INTS : Arrays.copyOf(additionalHitCountKeys, additionalHitCountSize);
    }

    public int[] additionalHitCountValues() {
        return additionalHitCountSize == 0 ? EMPTY_INTS : Arrays.copyOf(additionalHitCountValues, additionalHitCountSize);
    }

    public int enemyCountdownTurn(int slot) {
        checkEnemySlot(slot);
        return enemyCountdownTurns == null ? 0 : enemyCountdownTurns[slot];
    }

    public int[] enemyCountdownTurns() {
        return enemyCountdownTurns == null ? new int[MAX_ENEMY_SLOTS] : enemyCountdownTurns.clone();
    }

    private int infantilizedArrayIndex(int targetIndex) {
        if (targetIndex >= 0 && targetIndex < sp.length) {
            return targetIndex;
        }
        if (targetIndex < 0 && targetIndex >= -MAX_ENEMY_SLOTS) {
            return sp.length + (-targetIndex - 1);
        }
        throw new IndexOutOfBoundsException("退化等级目标索引越界: " + targetIndex);
    }

    /** 读取目标退化等级；目标索引为我方 {@code 0..partySize-1} 或敌方 {@code -1/-2/-3}。 */
    public int infantilizedLevel(int targetIndex) {
        int index = infantilizedArrayIndex(targetIndex);
        return infantilizedLevels == null ? 0 : infantilizedLevels[index];
    }

    public int[] infantilizedLevels() {
        return infantilizedLevels == null ? new int[sp.length + MAX_ENEMY_SLOTS] : infantilizedLevels.clone();
    }

    public double totalDamage() {
        return totalDamage;
    }

    public double maxSingleDamage() {
        return maxSingleDamage;
    }

    /** 返回内部强化属性数组引用，可能为 {@code null}，仅供同包状态拷贝使用。 */
    String[] rawReinforcedElement() {
        return reinforcedElement;
    }

    /** 强化模式位掩码，仅供内部快路径读取。 */
    public int reinforcedMask() {
        return reinforcedMask;
    }

    /** 神威模式位掩码，仅供内部快路径读取。 */
    public int divineMightMask() {
        return divineMightMask;
    }

    private void checkPartyIndex(int index) {
        if (index < 0 || index >= sp.length) {
            throw new ArrayIndexOutOfBoundsException(index);
        }
    }

    public boolean[] reinforcedMode() {
        int length = sp.length;
        boolean[] result = new boolean[length];
        for (int index = 0; index < length; index++) {
            result[index] = (reinforcedMask & (1 << index)) != 0;
        }
        return result;
    }

    public boolean reinforcedMode(int index) {
        checkPartyIndex(index);
        return (reinforcedMask & (1 << index)) != 0;
    }

    public String[] reinforcedElement() {
        if (reinforcedElement == null) {
            String[] result = new String[sp.length];
            Arrays.fill(result, "");
            return result;
        }
        return reinforcedElement.clone();
    }

    public String reinforcedElement(int index) {
        checkPartyIndex(index);
        if (reinforcedElement == null) {
            return "";
        }
        String value = reinforcedElement[index];
        return value == null ? "" : value;
    }

    public boolean[] divineMightMode() {
        int length = sp.length;
        boolean[] result = new boolean[length];
        for (int index = 0; index < length; index++) {
            result[index] = (divineMightMask & (1 << index)) != 0;
        }
        return result;
    }

    public boolean divineMightMode(int index) {
        checkPartyIndex(index);
        return (divineMightMask & (1 << index)) != 0;
    }

    /** 返回内部数组引用，仅供同包状态写时复制共享使用，严禁外部直接修改。 */
    int[] rawEp() {
        return ep;
    }

    double[] rawDp() {
        return dp;
    }

    double[] rawHp() {
        return hp;
    }

    int[] rawToken() {
        return token;
    }

    int[] rawMorale() {
        return morale;
    }

    int[] rawMotivation() {
        return motivation;
    }

    int[] rawFireMark() {
        return fireMark;
    }

    int[] rawIceMark() {
        return iceMark;
    }

    int[] rawSpecialGauge() {
        return specialGauge;
    }

    int[] rawOrder() {
        return order;
    }

    int[] rawSkillUseOffsets() {
        return skillUseOffsets;
    }

    int[] rawPendingOdQueue() {
        return pendingOdQueue;
    }

    int[] rawStatusIds() {
        return statusIds;
    }

    double[] rawStatusValues() {
        return statusValues;
    }

    int[] rawStatusRemainings() {
        return statusRemainings;
    }

    int[] rawStatusOwners() {
        return statusOwners;
    }

    int[] rawStatusTargets() {
        return statusTargets;
    }

    boolean[] rawStatusIsPassive() {
        return statusIsPassive;
    }

    int[] rawStatusExitConds() {
        return statusExitConds;
    }

    int[] rawStatusElementMasks() {
        return statusElementMasks;
    }

    int[] rawSkillFormOverrideKeys() {
        return skillFormOverrideKeys;
    }

    int[] rawSkillFormOverrideValues() {
        return skillFormOverrideValues;
    }

    int[] rawBreakHitCounts() {
        return breakHitCounts;
    }

    int[] rawRemoveDebuffCounts() {
        return removeDebuffCounts;
    }

    int[] rawAdditionalHitCountKeys() {
        return additionalHitCountKeys;
    }

    int[] rawAdditionalHitCountValues() {
        return additionalHitCountValues;
    }

    int[] rawEnemyCountdownTurns() {
        return enemyCountdownTurns;
    }

    int[] rawInfantilizedLevels() {
        return infantilizedLevels;
    }

    /** 返回内部敌方元数据数组引用（不可变视图，仅供同包写时复制共享使用）。 */
    boolean[] rawEnemyAlive() {
        return enemyAlive;
    }

    String[] rawEnemyLabels() {
        return enemyLabels;
    }

    int[] rawEnemyBarIndices() {
        return enemyBarIndices;
    }

    double[] rawEnemyDps() {
        return enemyDps;
    }

    double[] rawEnemyHps() {
        return enemyHps;
    }

    double[] rawEnemyBreakRates() {
        return enemyBreakRates;
    }

    boolean[] rawEnemyBrokens() {
        return enemyBrokens;
    }

    int[] rawEnemyElementShieldRemainings() {
        return enemyElementShieldRemainings;
    }

    int[] rawEnemyBreakDownTurns() {
        return enemyBreakDownTurns;
    }

    int[] rawEnemyChargeSteps() {
        return enemyChargeSteps;
    }

    int[] rawEnemyPatternCursors() {
        return enemyPatternCursors;
    }

    long[] rawEnemyOncePatternMasks() {
        return enemyOncePatternMasks;
    }

    /** 返回内部敌方刻印伤害数组引用，可能为 {@code null}，仅供同包状态拷贝使用。 */
    double[] rawEnemyInscriptionDamages() {
        return enemyInscriptionDamages;
    }

    /** 返回内部敌方刻印命中数数组引用，可能为 {@code null}，仅供同包状态拷贝使用。 */
    int[] rawEnemyInscriptionHits() {
        return enemyInscriptionHitsArr;
    }

    public double[] enemyInscriptionDamages() {
        return enemyInscriptionDamages == null ? new double[MAX_ENEMY_SLOTS] : enemyInscriptionDamages.clone();
    }

    public double enemyInscriptionDamage(int slot) {
        checkEnemySlot(slot);
        return enemyInscriptionDamages == null ? 0.0 : enemyInscriptionDamages[slot];
    }

    public double enemyInscriptionDamage() {
        return enemyInscriptionDamages == null ? 0.0 : enemyInscriptionDamages[0];
    }

    public int[] enemyInscriptionHitsArr() {
        return enemyInscriptionHitsArr == null ? new int[MAX_ENEMY_SLOTS] : enemyInscriptionHitsArr.clone();
    }

    public int enemyInscriptionHits(int slot) {
        checkEnemySlot(slot);
        return enemyInscriptionHitsArr == null ? 0 : enemyInscriptionHitsArr[slot];
    }

    public int enemyInscriptionHits() {
        return enemyInscriptionHitsArr == null ? 0 : enemyInscriptionHitsArr[0];
    }

    public double synchroGauge() {
        return synchroGauge;
    }

    public boolean synchroBurstActive() {
        return synchroBurstActive;
    }

    public boolean synchroFullOdGranted() {
        return synchroFullOdGranted;
    }

    public boolean synchroBacklineActionUnlocked() {
        return synchroBacklineActionUnlocked;
    }

    public double elementTranscendenceGauge() {
        return elementTranscendenceGauge;
    }

    public boolean elementTranscendenceBurstActive() {
        return elementTranscendenceBurstActive;
    }

    public boolean elementTranscendenceFullOdGranted() {
        return elementTranscendenceFullOdGranted;
    }

    public BattleRuntimeState copy() {
        return new BattleRuntimeState(this);
    }

    public MutableBattleState toMutable() {
        return new MutableBattleState(this);
    }

    public long stateHash() {
        long hash = 0x9E3779B97F4A7C15L;
        hash = mix(hash, turn);
        hash = mix(hash, subTurn);
        hash = mix(hash, turnKind.ordinal());
        hash = mix(hash, sp);
        hash = mix(hash, ep);
        hash = mix(hash, dp);
        hash = mix(hash, hp);
        hash = mix(hash, token);
        hash = mix(hash, morale);
        hash = mix(hash, motivation);
        hash = mix(hash, fireMark);
        hash = mix(hash, iceMark);
        hash = mixIntArrayOrZeros(hash, lightMark, sp.length);
        hash = mixIntArrayOrZeros(hash, thunderMark, sp.length);
        hash = mixIntArrayOrZeros(hash, darkMark, sp.length);
        hash = mix(hash, specialGauge);
        hash = mix(hash, order);
        hash = mix(hash, skillUses);
        hash = mix(hash, skillCastCounts);
        hash = mix(hash, skillUseOffsets);
        hash = mixIntArrayOrZeros(hash, skillCooldowns, skillUses.length);
        hash = mix(hash, Double.doubleToLongBits(odGauge));
        hash = mix(hash, activeOdLevel);
        hash = mix(hash, odTurnsRemaining);
        hash = mix(hash, pendingOdCount);
        for (int index = 0; index < pendingOdCount; index++) {
            hash = mix(hash, pendingOdQueue[index]);
        }
        hash = mix(hash, extraTurnMask);
        hash = mix(hash, suspendedNormalTurn ? 1 : 0);
        for (int slot = 0; slot < MAX_ENEMY_SLOTS; slot++) {
            hash = mix(hash, enemyAlive[slot] ? 1 : 0);
            hash = mix(hash, enemyLabels[slot] == null ? 0 : enemyLabels[slot].hashCode());
            hash = mix(hash, enemyBarIndices[slot]);
            hash = mix(hash, Double.doubleToLongBits(enemyDps[slot]));
            hash = mix(hash, Double.doubleToLongBits(enemyHps[slot]));
            hash = mix(hash, Double.doubleToLongBits(enemyBreakRates[slot]));
            hash = mix(hash, enemyBrokens[slot] ? 1 : 0);
            hash = mix(hash, enemyElementShieldRemainings[slot]);
        }
        hash = mix(hash, zoneElement.hashCode());
        hash = mix(hash, paramBorderBonus);
        hash = mix(hash, Double.doubleToLongBits(maxBreakRateOverride));
        hash = mix(hash, minOdLevel);
        hash = mix(hash, skillUseLimit);
        hash = mix(hash, odSpHealReductionBps);
        hash = mix(hash, turnLimitOverride);
        hash = mix(hash, statusCount);
        for (int index = 0; index < statusCount; index++) {
            hash = mix(hash, statusIds[index]);
            hash = mix(hash, Double.doubleToLongBits(statusValues[index]));
            hash = mix(hash, statusRemainings[index]);
            hash = mix(hash, statusOwners[index]);
            hash = mix(hash, statusTargets[index]);
            hash = mix(hash, statusIsPassive[index] ? 1 : 0);
            hash = mix(hash, statusExitConds[index]);
            hash = mix(hash, statusElementMasks[index]);
        }
        hash = mix(hash, skillFormOverrideCount);
        hash = mixIntPrefix(hash, skillFormOverrideKeys, skillFormOverrideCount);
        hash = mixIntPrefix(hash, skillFormOverrideValues, skillFormOverrideCount);
        hash = mix(hash, ogreModeMask);
        hash = mix(hash, ogreRecoilMask);
        hash = mix(hash, allOutAttackAvailable ? 1 : 0);
        hash = mix(hash, allOutAttackUsed ? 1 : 0);
        hash = mix(hash, machinaDemonUsesBits);
        hash = mixIntArrayOrZeros(hash, breakHitCounts, sp.length);
        hash = mixIntArrayOrZeros(hash, removeDebuffCounts, sp.length);
        hash = mix(hash, additionalHitCountSize);
        hash = mixIntPrefix(hash, additionalHitCountKeys, additionalHitCountSize);
        hash = mixIntPrefix(hash, additionalHitCountValues, additionalHitCountSize);
        hash = mixIntArrayOrZeros(hash, enemyCountdownTurns, MAX_ENEMY_SLOTS);
        hash = mixIntArrayOrZeros(hash, infantilizedLevels, sp.length + MAX_ENEMY_SLOTS);
        hash = mix(hash, Double.doubleToLongBits(totalDamage));
        hash = mix(hash, Double.doubleToLongBits(maxSingleDamage));
        hash = mixReinforcedMask(hash, reinforcedMask, sp.length);
        hash = mixReinforcedElement(hash, reinforcedElement, sp.length);
        hash = mixReinforcedMask(hash, divineMightMask, sp.length);
        hash = mixDoubleArrayOrZeros(hash, enemyInscriptionDamages, MAX_ENEMY_SLOTS);
        hash = mixIntArrayOrZeros(hash, enemyInscriptionHitsArr, MAX_ENEMY_SLOTS);
        hash = mixIntArrayOrZeros(hash, enemyBreakDownTurns, MAX_ENEMY_SLOTS);
        hash = mixIntArrayOrZeros(hash, enemyChargeSteps, MAX_ENEMY_SLOTS);
        hash = mixIntArrayOrZeros(hash, enemyPatternCursors, MAX_ENEMY_SLOTS);
        hash = mixLongArrayOrZeros(hash, enemyOncePatternMasks, MAX_ENEMY_SLOTS);
        hash = mix(hash, Double.doubleToLongBits(synchroGauge));
        hash = mix(hash, synchroBurstActive ? 1 : 0);
        hash = mix(hash, synchroFullOdGranted ? 1 : 0);
        hash = mix(hash, synchroBacklineActionUnlocked ? 1 : 0);
        hash = mix(hash, Double.doubleToLongBits(elementTranscendenceGauge));
        hash = mix(hash, elementTranscendenceBurstActive ? 1 : 0);
        hash = mix(hash, elementTranscendenceFullOdGranted ? 1 : 0);
        return hash;
    }

    /** 零分配比较双精度数组，null 等价于全 0.0 数组。 */
    private static boolean doubleArrayEqualsOrZeros(double[] left, double[] right) {
        if (left == right) {
            return true;
        }
        if (left == null) {
            return allZeroDoubles(right);
        }
        if (right == null) {
            return allZeroDoubles(left);
        }
        return Arrays.equals(left, right);
    }

    private static boolean allZeroDoubles(double[] values) {
        for (double value : values) {
            if (Double.doubleToLongBits(value) != 0L) {
                return false;
            }
        }
        return true;
    }

    /** 零分配比较整型数组，null 等价于全 0 数组。 */
    private static boolean intArrayEqualsOrZeros(int[] left, int[] right) {
        if (left == right) {
            return true;
        }
        if (left == null) {
            return allZeroInts(right);
        }
        if (right == null) {
            return allZeroInts(left);
        }
        return Arrays.equals(left, right);
    }

    private static boolean allZeroInts(int[] values) {
        for (int value : values) {
            if (value != 0) {
                return false;
            }
        }
        return true;
    }

    /** 按 Arrays.hashCode(double[]) 的精确算法计算哈希，null 等价于全 0.0。 */
    private static int doubleArrayHashOrZeros(double[] values, int length) {
        if (values != null) {
            return Arrays.hashCode(values);
        }
        int result = 1;
        for (int index = 0; index < length; index++) {
            result = 31 * result;
        }
        return result;
    }

    /** 按 Arrays.hashCode(int[]) 的精确算法计算哈希，null 等价于全 0。 */
    private static int intArrayHashOrZeros(int[] values, int length) {
        if (values != null) {
            return Arrays.hashCode(values);
        }
        int result = 1;
        for (int index = 0; index < length; index++) {
            result = 31 * result;
        }
        return result;
    }

    /** 按长度与逐项位值混入指纹；null 等价于全 0.0 数组。 */
    private static long mixDoubleArrayOrZeros(long hash, double[] values, int length) {
        if (values != null) {
            return mix(hash, values);
        }
        long result = mix(hash, length);
        for (int index = 0; index < length; index++) {
            result = mix(result, 0L);
        }
        return result;
    }

    /** 按长度与逐项整型值混入指纹；null 等价于全 0 数组。 */
    private static long mixIntArrayOrZeros(long hash, int[] values, int length) {
        if (values != null) {
            return mix(hash, values);
        }
        long result = mix(hash, length);
        for (int index = 0; index < length; index++) {
            result = mix(result, 0);
        }
        return result;
    }

    /** 零分配比较长整型数组，null 等价于全 0L 数组。 */
    private static boolean longArrayEqualsOrZeros(long[] left, long[] right) {
        if (left == right) {
            return true;
        }
        if (left == null) {
            return allZeroLongs(right);
        }
        if (right == null) {
            return allZeroLongs(left);
        }
        return Arrays.equals(left, right);
    }

    private static boolean allZeroLongs(long[] values) {
        for (long value : values) {
            if (value != 0L) {
                return false;
            }
        }
        return true;
    }

    /** 按 Arrays.hashCode(long[]) 的精确算法计算哈希，null 等价于全 0L。 */
    private static int longArrayHashOrZeros(long[] values, int length) {
        if (values != null) {
            return Arrays.hashCode(values);
        }
        int result = 1;
        for (int index = 0; index < length; index++) {
            result = 31 * result;
        }
        return result;
    }

    /** 按长度与逐项长整型值混入指纹；null 等价于全 0L 数组。 */
    private static long mixLongArrayOrZeros(long hash, long[] values, int length) {
        long result = mix(hash, length);
        if (values != null) {
            for (long value : values) {
                result = mix(result, value);
            }
            return result;
        }
        for (int index = 0; index < length; index++) {
            result = mix(result, 0L);
        }
        return result;
    }

    /** 零分配比较强化属性数组，null 内部数组等价于全空串数组。 */
    private static boolean reinforcedElementEquals(String[] left, String[] right) {
        if (left == right) {
            return true;
        }
        if (left == null) {
            return allBlankElements(right);
        }
        if (right == null) {
            return allBlankElements(left);
        }
        return Arrays.equals(left, right);
    }

    private static boolean allBlankElements(String[] values) {
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** 按 Arrays.hashCode(boolean[]) 的精确算法计算位掩码哈希，零分配。 */
    private static int reinforcedMaskHash(int mask, int length) {
        int result = 1;
        for (int index = 0; index < length; index++) {
            result = 31 * result + ((mask & (1 << index)) != 0 ? 1231 : 1237);
        }
        return result;
    }

    /** 按 Arrays.hashCode(String[]) 的精确算法计算强化属性哈希，零分配。 */
    private static int reinforcedElementHash(String[] values, int length) {
        int result = 1;
        if (values == null) {
            for (int index = 0; index < length; index++) {
                result = 31 * result;
            }
            return result;
        }
        for (int index = 0; index < length; index++) {
            String value = values[index];
            result = 31 * result + (value == null ? 0 : value.hashCode());
        }
        return result;
    }

    /** 按长度与逐位布尔值混入哈希，与原 boolean[] 哈希结果一致且零分配。 */
    private static long mixReinforcedMask(long hash, int mask, int length) {
        long result = mix(hash, length);
        for (int index = 0; index < length; index++) {
            result = mix(result, (mask & (1 << index)) != 0 ? 1 : 0);
        }
        return result;
    }

    /** 按长度与逐项字符串哈希混入指纹；内部数组为 null 时等价于全空串。 */
    private static long mixReinforcedElement(long hash, String[] values, int length) {
        long result = mix(hash, length);
        if (values == null) {
            for (int index = 0; index < length; index++) {
                result = mix(result, 0);
            }
            return result;
        }
        for (int index = 0; index < length; index++) {
            String value = values[index];
            result = mix(result, value == null ? 0 : value.hashCode());
        }
        return result;
    }

    private static long mix(long hash, int[] values) {
        long result = mix(hash, values.length);
        for (int value : values) {
            result = mix(result, value);
        }
        return result;
    }

    /** 零分配按逻辑前缀比较整型数组，未使用的尾部容量不影响相等性。 */
    private static boolean intPrefixEquals(int[] left, int leftCount, int[] right, int rightCount) {
        if (leftCount != rightCount) {
            return false;
        }
        if (left == right || leftCount == 0) {
            return true;
        }
        return Arrays.equals(left, 0, leftCount, right, 0, rightCount);
    }

    /** 零分配按 Arrays.hashCode(int[]) 规则计算逻辑前缀哈希。 */
    private static int intPrefixHash(int[] values, int count) {
        int result = 1;
        for (int i = 0; i < count; i++) {
            result = 31 * result + values[i];
        }
        return result;
    }

    /** 按逻辑前缀长度与逐项整型值混入指纹。 */
    private static long mixIntPrefix(long hash, int[] values, int count) {
        long result = mix(hash, count);
        for (int i = 0; i < count; i++) {
            result = mix(result, values[i]);
        }
        return result;
    }

    private static long mix(long hash, double[] values) {
        long result = mix(hash, values.length);
        for (double value : values) {
            result = mix(result, Double.doubleToLongBits(canonical(value)));
        }
        return result;
    }

    private static long mix(long hash, long value) {
        long mixed = hash ^ value;
        return Long.rotateLeft(mixed, 27) * 0x165667B19E3779F9L + 0x27D4EB2F165667C5L;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof BattleRuntimeState that)) {
            return false;
        }
        return turn == that.turn
                && subTurn == that.subTurn
                && turnKind == that.turnKind
                && Double.compare(odGauge, that.odGauge) == 0
                && activeOdLevel == that.activeOdLevel
                && odTurnsRemaining == that.odTurnsRemaining
                && pendingOdCount == that.pendingOdCount
                && extraTurnMask == that.extraTurnMask
                && suspendedNormalTurn == that.suspendedNormalTurn
                && Arrays.equals(enemyAlive, that.enemyAlive)
                && Arrays.equals(enemyLabels, that.enemyLabels)
                && Arrays.equals(enemyBarIndices, that.enemyBarIndices)
                && Arrays.equals(enemyDps, that.enemyDps)
                && Arrays.equals(enemyHps, that.enemyHps)
                && Arrays.equals(enemyBreakRates, that.enemyBreakRates)
                && Arrays.equals(enemyBrokens, that.enemyBrokens)
                && Arrays.equals(enemyElementShieldRemainings, that.enemyElementShieldRemainings)
                && intArrayEqualsOrZeros(enemyBreakDownTurns, that.enemyBreakDownTurns)
                && intArrayEqualsOrZeros(enemyChargeSteps, that.enemyChargeSteps)
                && intArrayEqualsOrZeros(enemyPatternCursors, that.enemyPatternCursors)
                && longArrayEqualsOrZeros(enemyOncePatternMasks, that.enemyOncePatternMasks)
                && paramBorderBonus == that.paramBorderBonus
                && Double.compare(maxBreakRateOverride, that.maxBreakRateOverride) == 0
                && minOdLevel == that.minOdLevel
                && skillUseLimit == that.skillUseLimit
                && odSpHealReductionBps == that.odSpHealReductionBps
                && turnLimitOverride == that.turnLimitOverride
                && Objects.equals(zoneElement, that.zoneElement)
                && statusCount == that.statusCount
                && skillFormOverrideCount == that.skillFormOverrideCount
                && ogreModeMask == that.ogreModeMask
                && ogreRecoilMask == that.ogreRecoilMask
                && allOutAttackAvailable == that.allOutAttackAvailable
                && allOutAttackUsed == that.allOutAttackUsed
                && machinaDemonUsesBits == that.machinaDemonUsesBits
                && additionalHitCountSize == that.additionalHitCountSize
                && intPrefixEquals(skillFormOverrideKeys, skillFormOverrideCount,
                        that.skillFormOverrideKeys, that.skillFormOverrideCount)
                && intPrefixEquals(skillFormOverrideValues, skillFormOverrideCount,
                        that.skillFormOverrideValues, that.skillFormOverrideCount)
                && intArrayEqualsOrZeros(breakHitCounts, that.breakHitCounts)
                && intArrayEqualsOrZeros(removeDebuffCounts, that.removeDebuffCounts)
                && intPrefixEquals(additionalHitCountKeys, additionalHitCountSize,
                        that.additionalHitCountKeys, that.additionalHitCountSize)
                && intPrefixEquals(additionalHitCountValues, additionalHitCountSize,
                        that.additionalHitCountValues, that.additionalHitCountSize)
                && intArrayEqualsOrZeros(enemyCountdownTurns, that.enemyCountdownTurns)
                && intArrayEqualsOrZeros(infantilizedLevels, that.infantilizedLevels)
                && Double.compare(totalDamage, that.totalDamage) == 0
                && Double.compare(maxSingleDamage, that.maxSingleDamage) == 0
                && doubleArrayEqualsOrZeros(enemyInscriptionDamages, that.enemyInscriptionDamages)
                && intArrayEqualsOrZeros(enemyInscriptionHitsArr, that.enemyInscriptionHitsArr)
                && Double.compare(synchroGauge, that.synchroGauge) == 0
                && synchroBurstActive == that.synchroBurstActive
                && synchroFullOdGranted == that.synchroFullOdGranted
                && synchroBacklineActionUnlocked == that.synchroBacklineActionUnlocked
                && Double.compare(elementTranscendenceGauge, that.elementTranscendenceGauge) == 0
                && elementTranscendenceBurstActive == that.elementTranscendenceBurstActive
                && elementTranscendenceFullOdGranted == that.elementTranscendenceFullOdGranted
                && reinforcedMask == that.reinforcedMask
                && reinforcedElementEquals(reinforcedElement, that.reinforcedElement)
                && divineMightMask == that.divineMightMask
                && Arrays.equals(sp, that.sp)
                && Arrays.equals(ep, that.ep)
                && Arrays.equals(dp, that.dp)
                && Arrays.equals(hp, that.hp)
                && Arrays.equals(token, that.token)
                && Arrays.equals(morale, that.morale)
                && Arrays.equals(motivation, that.motivation)
                && Arrays.equals(fireMark, that.fireMark)
                && Arrays.equals(iceMark, that.iceMark)
                && intArrayEqualsOrZeros(lightMark, that.lightMark)
                && intArrayEqualsOrZeros(thunderMark, that.thunderMark)
                && intArrayEqualsOrZeros(darkMark, that.darkMark)
                && Arrays.equals(specialGauge, that.specialGauge)
                && Arrays.equals(order, that.order)
                && Arrays.equals(skillUses, that.skillUses)
                && Arrays.equals(skillCastCounts, that.skillCastCounts)
                && Arrays.equals(skillUseOffsets, that.skillUseOffsets)
                && intArrayEqualsOrZeros(skillCooldowns, that.skillCooldowns)
                && Arrays.equals(pendingOdQueue, 0, pendingOdCount, that.pendingOdQueue, 0, that.pendingOdCount)
                && Arrays.equals(statusIds, 0, statusCount, that.statusIds, 0, that.statusCount)
                && Arrays.equals(statusValues, 0, statusCount, that.statusValues, 0, that.statusCount)
                && Arrays.equals(statusRemainings, 0, statusCount, that.statusRemainings, 0, that.statusCount)
                && Arrays.equals(statusOwners, 0, statusCount, that.statusOwners, 0, that.statusCount)
                && Arrays.equals(statusTargets, 0, statusCount, that.statusTargets, 0, that.statusCount)
                && Arrays.equals(statusIsPassive, 0, statusCount, that.statusIsPassive, 0, that.statusCount)
                && Arrays.equals(statusExitConds, 0, statusCount, that.statusExitConds, 0, that.statusCount)
                && Arrays.equals(statusElementMasks, 0, statusCount, that.statusElementMasks, 0, that.statusCount);
    }

    /** 按 Arrays.hashCode(double[]) 的精确公式计算逻辑前缀哈希，零分配。 */
    private static int doublePrefixHash(double[] values, int count) {
        int result = 1;
        for (int i = 0; i < count; i++) {
            long bits = Double.doubleToLongBits(values[i]);
            result = 31 * result + (int) (bits ^ (bits >>> 32));
        }
        return result;
    }

    /** 按 Arrays.hashCode(boolean[]) 的精确公式计算逻辑前缀哈希，零分配。 */
    private static int booleanPrefixHash(boolean[] values, int count) {
        int result = 1;
        for (int i = 0; i < count; i++) {
            result = 31 * result + (values[i] ? 1231 : 1237);
        }
        return result;
    }

    private static int doubleHash(double value) {
        long bits = Double.doubleToLongBits(value);
        return (int) (bits ^ (bits >>> 32));
    }

    @Override
    public int hashCode() {
        // 手工内联 Objects.hash(...) 与 Arrays.hashCode(Arrays.copyOf(...))，数学公式逐位一致且零分配。
        int result = 1;
        result = 31 * result + turn;
        result = 31 * result + subTurn;
        result = 31 * result + (turnKind == null ? 0 : turnKind.hashCode());
        result = 31 * result + doubleHash(odGauge);
        result = 31 * result + activeOdLevel;
        result = 31 * result + odTurnsRemaining;
        result = 31 * result + pendingOdCount;
        result = 31 * result + extraTurnMask;
        result = 31 * result + (suspendedNormalTurn ? 1231 : 1237);
        result = 31 * result + (zoneElement == null ? 0 : zoneElement.hashCode());
        result = 31 * result + paramBorderBonus;
        result = 31 * result + doubleHash(maxBreakRateOverride);
        result = 31 * result + minOdLevel;
        result = 31 * result + skillUseLimit;
        result = 31 * result + odSpHealReductionBps;
        result = 31 * result + turnLimitOverride;
        result = 31 * result + statusCount;
        result = 31 * result + doubleHash(totalDamage);
        result = 31 * result + doubleHash(maxSingleDamage);
        result = 31 * result + doubleHash(synchroGauge);
        result = 31 * result + (synchroBurstActive ? 1231 : 1237);
        result = 31 * result + (synchroFullOdGranted ? 1231 : 1237);
        result = 31 * result + (synchroBacklineActionUnlocked ? 1231 : 1237);
        result = 31 * result + doubleHash(elementTranscendenceGauge);
        result = 31 * result + (elementTranscendenceBurstActive ? 1231 : 1237);
        result = 31 * result + (elementTranscendenceFullOdGranted ? 1231 : 1237);
        result = 31 * result + Arrays.hashCode(enemyAlive);
        result = 31 * result + Arrays.hashCode(enemyLabels);
        result = 31 * result + Arrays.hashCode(enemyBarIndices);
        result = 31 * result + Arrays.hashCode(enemyDps);
        result = 31 * result + Arrays.hashCode(enemyHps);
        result = 31 * result + Arrays.hashCode(enemyBreakRates);
        result = 31 * result + Arrays.hashCode(enemyBrokens);
        result = 31 * result + Arrays.hashCode(enemyElementShieldRemainings);
        result = 31 * result + intArrayHashOrZeros(enemyBreakDownTurns, MAX_ENEMY_SLOTS);
        result = 31 * result + intArrayHashOrZeros(enemyChargeSteps, MAX_ENEMY_SLOTS);
        result = 31 * result + intArrayHashOrZeros(enemyPatternCursors, MAX_ENEMY_SLOTS);
        result = 31 * result + longArrayHashOrZeros(enemyOncePatternMasks, MAX_ENEMY_SLOTS);
        result = 31 * result + doubleArrayHashOrZeros(enemyInscriptionDamages, MAX_ENEMY_SLOTS);
        result = 31 * result + intArrayHashOrZeros(enemyInscriptionHitsArr, MAX_ENEMY_SLOTS);
        result = 31 * result + reinforcedMaskHash(reinforcedMask, sp.length);
        result = 31 * result + reinforcedElementHash(reinforcedElement, sp.length);
        result = 31 * result + reinforcedMaskHash(divineMightMask, sp.length);
        result = 31 * result + Arrays.hashCode(sp);
        result = 31 * result + Arrays.hashCode(ep);
        result = 31 * result + Arrays.hashCode(dp);
        result = 31 * result + Arrays.hashCode(hp);
        result = 31 * result + Arrays.hashCode(token);
        result = 31 * result + Arrays.hashCode(morale);
        result = 31 * result + Arrays.hashCode(motivation);
        result = 31 * result + Arrays.hashCode(fireMark);
        result = 31 * result + Arrays.hashCode(iceMark);
        result = 31 * result + intArrayHashOrZeros(lightMark, sp.length);
        result = 31 * result + intArrayHashOrZeros(thunderMark, sp.length);
        result = 31 * result + intArrayHashOrZeros(darkMark, sp.length);
        result = 31 * result + Arrays.hashCode(specialGauge);
        result = 31 * result + Arrays.hashCode(order);
        result = 31 * result + Arrays.hashCode(skillUses);
        result = 31 * result + Arrays.hashCode(skillCastCounts);
        result = 31 * result + Arrays.hashCode(skillUseOffsets);
        result = 31 * result + intArrayHashOrZeros(skillCooldowns, skillUses.length);
        result = 31 * result + intPrefixHash(pendingOdQueue, pendingOdCount);
        result = 31 * result + intPrefixHash(statusIds, statusCount);
        result = 31 * result + doublePrefixHash(statusValues, statusCount);
        result = 31 * result + intPrefixHash(statusRemainings, statusCount);
        result = 31 * result + intPrefixHash(statusOwners, statusCount);
        result = 31 * result + intPrefixHash(statusTargets, statusCount);
        result = 31 * result + booleanPrefixHash(statusIsPassive, statusCount);
        result = 31 * result + intPrefixHash(statusExitConds, statusCount);
        result = 31 * result + intPrefixHash(statusElementMasks, statusCount);
        result = 31 * result + skillFormOverrideCount;
        result = 31 * result + intPrefixHash(skillFormOverrideKeys, skillFormOverrideCount);
        result = 31 * result + intPrefixHash(skillFormOverrideValues, skillFormOverrideCount);
        result = 31 * result + ogreModeMask;
        result = 31 * result + ogreRecoilMask;
        result = 31 * result + (allOutAttackAvailable ? 1231 : 1237);
        result = 31 * result + (allOutAttackUsed ? 1231 : 1237);
        result = 31 * result + machinaDemonUsesBits;
        result = 31 * result + intArrayHashOrZeros(breakHitCounts, sp.length);
        result = 31 * result + intArrayHashOrZeros(removeDebuffCounts, sp.length);
        result = 31 * result + additionalHitCountSize;
        result = 31 * result + intPrefixHash(additionalHitCountKeys, additionalHitCountSize);
        result = 31 * result + intPrefixHash(additionalHitCountValues, additionalHitCountSize);
        result = 31 * result + intArrayHashOrZeros(enemyCountdownTurns, MAX_ENEMY_SLOTS);
        result = 31 * result + intArrayHashOrZeros(infantilizedLevels, sp.length + MAX_ENEMY_SLOTS);
        return result;
    }
}
