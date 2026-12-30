package com.hbr.planner.simulator;

import com.hbr.planner.model.ir.EffectExitCond;
import java.util.Arrays;
import java.util.Objects;

/** 单步模拟使用的可变工作状态。 */
public final class MutableBattleState {

    public static final int PARTY_SLOTS = BattleRuntimeState.PARTY_SLOTS;
    public static final int FRONT_SLOTS = BattleRuntimeState.FRONT_SLOTS;
    public static final int MAX_ENEMY_SLOTS = BattleRuntimeState.MAX_ENEMY_SLOTS;
    public static final int ENEMY_SLOT_0 = BattleRuntimeState.ENEMY_SLOT_0;
    public static final int ENEMY_SLOT_1 = BattleRuntimeState.ENEMY_SLOT_1;
    public static final int ENEMY_SLOT_2 = BattleRuntimeState.ENEMY_SLOT_2;
    public static final int ENEMY_TARGET_INDEX = BattleRuntimeState.ENEMY_TARGET_INDEX;

    private int turn;
    private int subTurn;
    private TurnKind turnKind;
    private final int[] sp;
    private int[] ep;
    private double[] dp;
    private double[] hp;
    private int[] token;
    private boolean partyVitalsShared;
    private int[] morale;
    private int[] motivation;
    private int[] fireMark;
    private int[] iceMark;
    // 光/雷/暗印记按需懒分配，未写入时保持 null，避免每回合 freeze()/toMutable() 无谓克隆。
    private int[] lightMark;
    private int[] thunderMark;
    private int[] darkMark;
    private int[] specialGauge;
    private boolean partyGaugesShared;
    private int[] order;
    private boolean orderShared;
    private final int[] skillUses;
    private final int[] skillCastCounts;
    private final int[] skillUseOffsets;
    // 技能再释放冷却回合数按需懒分配，未释放带 intervalTurn 技能时保持 null，避免热路径额外分配。
    private int[] skillCooldowns;
    private double odGauge;
    private int activeOdLevel;
    private int odTurnsRemaining;
    private int[] pendingOdQueue;
    private int pendingOdCount;
    private int extraTurnMask;
    private boolean suspendedNormalTurn;
    /** 单步行动期间的追加回合活跃掩码（仅存在于可变工作态，不进入冻结快照）。 */
    private int activeExtraTurnMask;
    private boolean[] enemyAlive;
    private String[] enemyLabels;
    private int[] enemyBarIndices;
    private double[] enemyDps;
    private double[] enemyHps;
    private double[] enemyBreakRates;
    private boolean enemyStatsShared;
    private boolean[] enemyBrokens;
    private int[] enemyElementShieldRemainings;
    // 敌方回合 AI 状态数组（倒地回合、蓄力段数、行动游标、单次条目掩码）采用懒分配 + 随 enemyMetaShared 写时复制。
    private int[] enemyBreakDownTurns;
    private int[] enemyChargeSteps;
    private int[] enemyPatternCursors;
    private long[] enemyOncePatternMasks;
    // 较少变动的敌方元数据数组采用写时复制共享，避免每回合 freeze()/toMutable() 无变更克隆。
    private boolean enemyMetaShared;
    private String zoneElement;
    private int paramBorderBonus;
    private double maxBreakRateOverride;
    private int minOdLevel;
    private int skillUseLimit;
    private int odSpHealReductionBps;
    private int turnLimitOverride;
    private int[] statusIds;
    private double[] statusValues;
    private int[] statusRemainings;
    private int[] statusOwners;
    private int[] statusTargets;
    private boolean[] statusIsPassive;
    private int[] statusExitConds;
    private int statusCount;
    private boolean statusShared;
    private double totalDamage;
    private double maxSingleDamage;
    private int reinforcedMask;
    private String[] reinforcedElement;
    private int divineMightMask;
    private double[] enemyInscriptionDamages;
    private int[] enemyInscriptionHitsArr;
    private double synchroGauge;
    private boolean synchroBurstActive;
    private boolean synchroFullOdGranted;
    private boolean synchroBacklineActionUnlocked;

    /** 敌方刻印伤害累计值上限。 */
    public static final double ENEMY_INSCRIPTION_DAMAGE_LIMIT = 2_000_000_000.0;

    MutableBattleState(BattleContext ctx) {
        int partySize = ctx.partySize();
        this.turn = 0;
        this.subTurn = 0;
        this.turnKind = TurnKind.NORMAL;
        this.sp = new int[partySize];
        this.ep = new int[partySize];
        this.dp = new double[partySize];
        this.hp = new double[partySize];
        this.token = new int[partySize];
        this.morale = new int[partySize];
        this.motivation = new int[partySize];
        this.fireMark = new int[partySize];
        this.iceMark = new int[partySize];
        this.lightMark = null;
        this.thunderMark = null;
        this.darkMark = null;
        this.specialGauge = new int[partySize];
        this.reinforcedMask = 0;
        this.reinforcedElement = null;
        this.divineMightMask = 0;
        this.synchroGauge = ctx.synchro().isActive() ? canonical(ctx.synchro().initialGauge()) : 0.0;
        boolean initiallyFull = ctx.synchro().isActive()
                && this.synchroGauge >= SynchroConfig.MAX_GAUGE - 1e-9;
        this.synchroBurstActive = initiallyFull;
        this.synchroFullOdGranted = false;
        this.synchroBacklineActionUnlocked = initiallyFull;
        this.order = new int[PARTY_SLOTS];
        Arrays.fill(order, -1);
        this.skillUseOffsets = new int[partySize + 1];
        int totalSkills = 0;
        for (int memberIndex = 0; memberIndex < partySize; memberIndex++) {
            PartyMember member = ctx.party().get(memberIndex);
            sp[memberIndex] = ctx.config().initialSp() + member.initialSpBonus();
            dp[memberIndex] = canonical(member.stats().maxDp());
            hp[memberIndex] = canonical(member.stats().maxHp());
            order[memberIndex] = memberIndex;
            skillUseOffsets[memberIndex] = totalSkills;
            totalSkills += member.skills().size();
        }
        skillUseOffsets[partySize] = totalSkills;
        this.skillUses = new int[totalSkills];
        this.skillCastCounts = new int[totalSkills];
        this.skillCooldowns = null;
        int cursor = 0;
        for (PartyMember member : ctx.party()) {
            for (SkillLoadout loadout : member.skills()) {
                skillUses[cursor++] = loadout.useCount();
            }
        }
        this.pendingOdQueue = BattleRuntimeState.EMPTY_INTS;
        this.enemyAlive = new boolean[MAX_ENEMY_SLOTS];
        this.enemyLabels = new String[MAX_ENEMY_SLOTS];
        Arrays.fill(this.enemyLabels, "");
        this.enemyBarIndices = new int[MAX_ENEMY_SLOTS];
        this.enemyDps = new double[MAX_ENEMY_SLOTS];
        this.enemyHps = new double[MAX_ENEMY_SLOTS];
        this.enemyBreakRates = new double[MAX_ENEMY_SLOTS];
        this.enemyBrokens = new boolean[MAX_ENEMY_SLOTS];
        this.enemyElementShieldRemainings = new int[MAX_ENEMY_SLOTS];
        this.enemyBreakDownTurns = null;
        this.enemyChargeSteps = null;
        this.enemyPatternCursors = null;
        this.enemyOncePatternMasks = null;
        this.enemyInscriptionDamages = null;
        this.enemyInscriptionHitsArr = null;
        this.enemyAlive[0] = true;
        this.enemyLabels[0] = ctx.enemy().label();
        this.enemyDps[0] = canonical(ctx.enemy().initialDp());
        this.enemyHps[0] = canonical(ctx.enemy().initialHp());
        this.enemyBreakRates[0] = canonical(ctx.enemy().baseBreakRate());
        this.enemyElementShieldRemainings[0] = ctx.enemy().elementShield() == null
                ? 0 : ctx.enemy().elementShield().elements().size();
        this.zoneElement = "";
        // 初始状态池懒共享空数组常量，避免无状态开局或前数回合的 7 次数组分配。
        this.statusIds = BattleRuntimeState.EMPTY_INTS;
        this.statusValues = BattleRuntimeState.EMPTY_DOUBLES;
        this.statusRemainings = BattleRuntimeState.EMPTY_INTS;
        this.statusOwners = BattleRuntimeState.EMPTY_INTS;
        this.statusTargets = BattleRuntimeState.EMPTY_INTS;
        this.statusIsPassive = BattleRuntimeState.EMPTY_BOOLEANS;
        this.statusExitConds = BattleRuntimeState.EMPTY_INTS;
        this.statusShared = true;
    }

    MutableBattleState(BattleRuntimeState source) {
        this.turn = source.turn();
        this.subTurn = source.subTurn();
        this.turnKind = source.turnKind();
        this.sp = source.sp();
        this.ep = source.rawEp();
        this.dp = source.rawDp();
        this.hp = source.rawHp();
        this.token = source.rawToken();
        this.partyVitalsShared = true;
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
        this.partyGaugesShared = true;
        this.order = source.rawOrder();
        this.orderShared = true;
        this.skillUses = source.skillUses();
        this.skillCastCounts = source.skillCastCounts();
        this.skillUseOffsets = source.rawSkillUseOffsets();
        int[] sourceSkillCooldowns = source.rawSkillCooldowns();
        this.skillCooldowns = sourceSkillCooldowns == null ? null : sourceSkillCooldowns.clone();
        this.odGauge = source.odGauge();
        this.activeOdLevel = source.activeOdLevel();
        this.odTurnsRemaining = source.odTurnsRemaining();
        this.pendingOdCount = source.pendingOdCount();
        this.pendingOdQueue = this.pendingOdCount == 0
                ? BattleRuntimeState.EMPTY_INTS
                : source.pendingOdQueue();
        this.extraTurnMask = source.extraTurnMask();
        this.suspendedNormalTurn = source.suspendedNormalTurn();
        this.enemyAlive = source.rawEnemyAlive();
        this.enemyLabels = source.rawEnemyLabels();
        this.enemyBarIndices = source.rawEnemyBarIndices();
        this.enemyDps = source.rawEnemyDps();
        this.enemyHps = source.rawEnemyHps();
        this.enemyBreakRates = source.rawEnemyBreakRates();
        this.enemyStatsShared = true;
        this.enemyBrokens = source.rawEnemyBrokens();
        this.enemyElementShieldRemainings = source.rawEnemyElementShieldRemainings();
        this.enemyBreakDownTurns = source.rawEnemyBreakDownTurns();
        this.enemyChargeSteps = source.rawEnemyChargeSteps();
        this.enemyPatternCursors = source.rawEnemyPatternCursors();
        this.enemyOncePatternMasks = source.rawEnemyOncePatternMasks();
        this.enemyMetaShared = true;
        this.zoneElement = source.zoneElement();
        this.paramBorderBonus = source.paramBorderBonus();
        this.maxBreakRateOverride = source.maxBreakRateOverride();
        this.minOdLevel = source.minOdLevel();
        this.skillUseLimit = source.skillUseLimit();
        this.odSpHealReductionBps = source.odSpHealReductionBps();
        this.turnLimitOverride = source.turnLimitOverride();
        this.statusIds = source.rawStatusIds();
        this.statusValues = source.rawStatusValues();
        this.statusRemainings = source.rawStatusRemainings();
        this.statusOwners = source.rawStatusOwners();
        this.statusTargets = source.rawStatusTargets();
        this.statusIsPassive = source.rawStatusIsPassive();
        this.statusExitConds = source.rawStatusExitConds();
        this.statusCount = source.statusCount();
        this.statusShared = true;
        this.totalDamage = source.totalDamage();
        this.maxSingleDamage = source.maxSingleDamage();
        this.reinforcedMask = source.reinforcedMask();
        String[] sourceReinforcedElement = source.rawReinforcedElement();
        this.reinforcedElement = sourceReinforcedElement == null ? null : sourceReinforcedElement.clone();
        this.divineMightMask = source.divineMightMask();
        double[] sourceInscriptionDamages = source.rawEnemyInscriptionDamages();
        this.enemyInscriptionDamages = sourceInscriptionDamages == null ? null : sourceInscriptionDamages.clone();
        int[] sourceInscriptionHits = source.rawEnemyInscriptionHits();
        this.enemyInscriptionHitsArr = sourceInscriptionHits == null ? null : sourceInscriptionHits.clone();
        this.synchroGauge = source.synchroGauge();
        this.synchroBurstActive = source.synchroBurstActive();
        this.synchroFullOdGranted = source.synchroFullOdGranted();
        this.synchroBacklineActionUnlocked = source.synchroBacklineActionUnlocked();
    }

    private static double canonical(double value) {
        return value == 0.0 ? 0.0 : value;
    }

    /** 直接返回内部数组引用，仅供同包冻结状态时复制一次使用。 */
    int[] rawSp() {
        return sp;
    }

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

    int[] rawLightMark() {
        return lightMark;
    }

    int[] rawThunderMark() {
        return thunderMark;
    }

    int[] rawDarkMark() {
        return darkMark;
    }

    int[] rawSpecialGauge() {
        return specialGauge;
    }

    int[] rawOrder() {
        return order;
    }

    int[] rawSkillUses() {
        return skillUses;
    }

    int[] rawSkillCastCounts() {
        return skillCastCounts;
    }

    int[] rawSkillUseOffsets() {
        return skillUseOffsets;
    }

    int[] rawSkillCooldowns() {
        return skillCooldowns;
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

    String[] rawReinforcedElement() {
        return reinforcedElement;
    }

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

    double[] rawEnemyInscriptionDamages() {
        return enemyInscriptionDamages;
    }

    int[] rawEnemyInscriptionHits() {
        return enemyInscriptionHitsArr;
    }

    /** 标记队伍生命/EP/Token 数组已被不可变快照共享，后续写入前需写时复制。 */
    void markPartyVitalsShared() {
        this.partyVitalsShared = true;
    }

    /** 标记队伍士气/干劲/火冰印记/特殊槽数组已被不可变快照共享，后续写入前需写时复制。 */
    void markPartyGaugesShared() {
        this.partyGaugesShared = true;
    }

    /** 标记队伍站位数组已被不可变快照共享，后续写入前需写时复制。 */
    void markOrderShared() {
        this.orderShared = true;
    }

    /** 标记状态池数组已被不可变快照共享，后续写入前需写时复制。 */
    void markStatusShared() {
        this.statusShared = true;
    }

    private void ensurePartyVitalsWritable() {
        if (!partyVitalsShared) {
            return;
        }
        ep = ep.clone();
        dp = dp.clone();
        hp = hp.clone();
        token = token.clone();
        partyVitalsShared = false;
    }

    private void ensurePartyGaugesWritable() {
        if (!partyGaugesShared) {
            return;
        }
        morale = morale.clone();
        motivation = motivation.clone();
        fireMark = fireMark.clone();
        iceMark = iceMark.clone();
        specialGauge = specialGauge.clone();
        partyGaugesShared = false;
    }

    private void ensureOrderWritable() {
        if (!orderShared) {
            return;
        }
        order = order.clone();
        orderShared = false;
    }

    /** 标记敌方元数据数组已被不可变快照共享，后续写入前需写时复制。 */
    void markEnemyMetaShared() {
        this.enemyMetaShared = true;
    }

    /** 标记敌方数值数组（DP/HP/BreakRate）已被不可变快照共享，后续写入前需写时复制。 */
    void markEnemyStatsShared() {
        this.enemyStatsShared = true;
    }

    private void ensureEnemyStatsWritable() {
        if (!enemyStatsShared) {
            return;
        }
        enemyDps = enemyDps.clone();
        enemyHps = enemyHps.clone();
        enemyBreakRates = enemyBreakRates.clone();
        enemyStatsShared = false;
    }

    private void ensureEnemyMetaWritable() {
        if (!enemyMetaShared) {
            return;
        }
        enemyAlive = enemyAlive.clone();
        enemyLabels = enemyLabels.clone();
        enemyBarIndices = enemyBarIndices.clone();
        enemyBrokens = enemyBrokens.clone();
        enemyElementShieldRemainings = enemyElementShieldRemainings.clone();
        if (enemyBreakDownTurns != null) {
            enemyBreakDownTurns = enemyBreakDownTurns.clone();
        }
        if (enemyChargeSteps != null) {
            enemyChargeSteps = enemyChargeSteps.clone();
        }
        if (enemyPatternCursors != null) {
            enemyPatternCursors = enemyPatternCursors.clone();
        }
        if (enemyOncePatternMasks != null) {
            enemyOncePatternMasks = enemyOncePatternMasks.clone();
        }
        enemyMetaShared = false;
    }

    public int turn() {
        return turn;
    }

    public void setTurn(int value) {
        this.turn = value;
    }

    public int subTurn() {
        return subTurn;
    }

    public void setSubTurn(int value) {
        this.subTurn = value;
    }

    public TurnKind turnKind() {
        return turnKind;
    }

    public void setTurnKind(TurnKind value) {
        this.turnKind = Objects.requireNonNull(value, "turnKind must not be null");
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

    public void setSp(int index, int value) {
        sp[index] = value;
    }

    public int[] ep() {
        return ep.clone();
    }

    public int ep(int index) {
        return ep[index];
    }

    public void setEp(int index, int value) {
        if (ep[index] == value) {
            return;
        }
        ensurePartyVitalsWritable();
        ep[index] = value;
    }

    public double[] dp() {
        return dp.clone();
    }

    public double dp(int index) {
        return dp[index];
    }

    public void setDp(int index, double value) {
        double next = canonical(value);
        if (Double.doubleToLongBits(dp[index]) == Double.doubleToLongBits(next)) {
            return;
        }
        ensurePartyVitalsWritable();
        dp[index] = next;
    }

    public double[] hp() {
        return hp.clone();
    }

    public double hp(int index) {
        return hp[index];
    }

    public void setHp(int index, double value) {
        double next = canonical(value);
        if (Double.doubleToLongBits(hp[index]) == Double.doubleToLongBits(next)) {
            return;
        }
        ensurePartyVitalsWritable();
        hp[index] = next;
    }

    public int[] token() {
        return token.clone();
    }

    public int token(int index) {
        return token[index];
    }

    public void setToken(int index, int value) {
        if (token[index] == value) {
            return;
        }
        ensurePartyVitalsWritable();
        token[index] = value;
    }

    public int[] morale() {
        return morale.clone();
    }

    public int morale(int index) {
        return morale[index];
    }

    public void setMorale(int index, int value) {
        if (morale[index] == value) {
            return;
        }
        ensurePartyGaugesWritable();
        morale[index] = value;
    }

    public int[] motivation() {
        return motivation.clone();
    }

    public int motivation(int index) {
        return motivation[index];
    }

    public void setMotivation(int index, int value) {
        if (motivation[index] == value) {
            return;
        }
        ensurePartyGaugesWritable();
        motivation[index] = value;
    }

    public int[] fireMark() {
        return fireMark.clone();
    }

    public int fireMark(int index) {
        return fireMark[index];
    }

    public void setFireMark(int index, int value) {
        if (fireMark[index] == value) {
            return;
        }
        ensurePartyGaugesWritable();
        fireMark[index] = value;
    }

    public int[] iceMark() {
        return iceMark.clone();
    }

    public int iceMark(int index) {
        return iceMark[index];
    }

    public void setIceMark(int index, int value) {
        if (iceMark[index] == value) {
            return;
        }
        ensurePartyGaugesWritable();
        iceMark[index] = value;
    }

    public int[] lightMark() {
        return lightMark == null ? new int[sp.length] : lightMark.clone();
    }

    public int lightMark(int index) {
        checkPartyIndex(index);
        return lightMark == null ? 0 : lightMark[index];
    }

    public void setLightMark(int index, int value) {
        checkPartyIndex(index);
        if (value == 0) {
            if (lightMark != null) {
                lightMark[index] = 0;
            }
            return;
        }
        if (lightMark == null) {
            lightMark = new int[sp.length];
        }
        lightMark[index] = value;
    }

    public int[] thunderMark() {
        return thunderMark == null ? new int[sp.length] : thunderMark.clone();
    }

    public int thunderMark(int index) {
        checkPartyIndex(index);
        return thunderMark == null ? 0 : thunderMark[index];
    }

    public void setThunderMark(int index, int value) {
        checkPartyIndex(index);
        if (value == 0) {
            if (thunderMark != null) {
                thunderMark[index] = 0;
            }
            return;
        }
        if (thunderMark == null) {
            thunderMark = new int[sp.length];
        }
        thunderMark[index] = value;
    }

    public int[] darkMark() {
        return darkMark == null ? new int[sp.length] : darkMark.clone();
    }

    public int darkMark(int index) {
        checkPartyIndex(index);
        return darkMark == null ? 0 : darkMark[index];
    }

    public void setDarkMark(int index, int value) {
        checkPartyIndex(index);
        if (value == 0) {
            if (darkMark != null) {
                darkMark[index] = 0;
            }
            return;
        }
        if (darkMark == null) {
            darkMark = new int[sp.length];
        }
        darkMark[index] = value;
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

    public void setSpecialGauge(int index, int value) {
        if (specialGauge[index] == value) {
            return;
        }
        ensurePartyGaugesWritable();
        specialGauge[index] = value;
    }

    public int[] order() {
        return order.clone();
    }

    public int order(int position) {
        return order[position];
    }

    public void setOrder(int position, int memberIndex) {
        if (position < 0 || position >= PARTY_SLOTS) {
            throw new IndexOutOfBoundsException("站位索引越界: " + position);
        }
        if (order[position] == memberIndex) {
            return;
        }
        ensureOrderWritable();
        order[position] = memberIndex;
    }

    public void swapOrder(int posA, int posB) {
        if (posA < 0 || posA >= PARTY_SLOTS || posB < 0 || posB >= PARTY_SLOTS) {
            throw new IndexOutOfBoundsException("站位索引越界");
        }
        if (posA == posB || order[posA] == order[posB]) {
            return;
        }
        ensureOrderWritable();
        int value = order[posA];
        order[posA] = order[posB];
        order[posB] = value;
    }

    public int[] skillUses() {
        return skillUses.clone();
    }

    public int[] skillUseOffsets() {
        return skillUseOffsets.clone();
    }

    public int skillUseOffset(int offsetIndex) {
        return skillUseOffsets[offsetIndex];
    }

    public int skillUse(int flatIndex) {
        return skillUses[flatIndex];
    }

    public void setSkillUse(int flatIndex, int value) {
        skillUses[flatIndex] = value;
    }

    public int skillUse(int memberIndex, int skillIndex) {
        return skillUses[skillUseOffsets[memberIndex] + skillIndex];
    }

    public void setSkillUse(int memberIndex, int skillIndex, int value) {
        skillUses[skillUseOffsets[memberIndex] + skillIndex] = value;
    }

    public int[] skillCastCounts() {
        return skillCastCounts.clone();
    }

    public int skillCastCount(int memberIndex, int skillIndex) {
        return skillCastCounts[skillUseOffsets[memberIndex] + skillIndex];
    }

    public void setSkillCastCount(int memberIndex, int skillIndex, int value) {
        skillCastCounts[skillUseOffsets[memberIndex] + skillIndex] = Math.max(0, value);
    }

    /** 返回指定成员技能当前的再释放冷却回合数；未处于冷却返回 0。 */
    public int skillCooldown(int memberIndex, int skillIndex) {
        return skillCooldowns == null ? 0 : skillCooldowns[skillUseOffsets[memberIndex] + skillIndex];
    }

    /** 设置指定成员技能的再释放冷却回合数（小于 0 时钳制为 0）。 */
    public void setSkillCooldown(int memberIndex, int skillIndex, int turns) {
        int clamped = Math.max(0, turns);
        int flatIndex = skillUseOffsets[memberIndex] + skillIndex;
        if (clamped == 0) {
            if (skillCooldowns != null) {
                skillCooldowns[flatIndex] = 0;
            }
            return;
        }
        if (skillCooldowns == null) {
            skillCooldowns = new int[skillUses.length];
        }
        skillCooldowns[flatIndex] = clamped;
    }

    /** 进入新的非追加回合（NORMAL/OD）时，将所有大于 0 的技能冷却回合数减 1；全部归 0 后释放数组恢复零分配快路径。 */
    public void decrementSkillCooldowns() {
        if (skillCooldowns == null) {
            return;
        }
        boolean anyRemaining = false;
        for (int index = 0; index < skillCooldowns.length; index++) {
            if (skillCooldowns[index] > 0) {
                skillCooldowns[index]--;
                if (skillCooldowns[index] > 0) {
                    anyRemaining = true;
                }
            }
        }
        if (!anyRemaining) {
            skillCooldowns = null;
        }
    }

    public double odGauge() {
        return odGauge;
    }

    public void setOdGauge(double value) {
        this.odGauge = canonical(value);
    }

    public int activeOdLevel() {
        return activeOdLevel;
    }

    public void setActiveOdLevel(int value) {
        this.activeOdLevel = value;
    }

    public int odTurnsRemaining() {
        return odTurnsRemaining;
    }

    public void setOdTurnsRemaining(int value) {
        this.odTurnsRemaining = value;
    }

    public int[] pendingOdQueue() {
        return Arrays.copyOf(pendingOdQueue, pendingOdCount);
    }

    public int pendingOdCount() {
        return pendingOdCount;
    }

    public void enqueuePendingOd(int level) {
        if (pendingOdCount == pendingOdQueue.length) {
            pendingOdQueue = Arrays.copyOf(pendingOdQueue, Math.max(8, pendingOdQueue.length * 2));
        }
        pendingOdQueue[pendingOdCount++] = level;
    }

    public int pollPendingOd() {
        if (pendingOdCount == 0) {
            return 0;
        }
        int result = pendingOdQueue[0];
        System.arraycopy(pendingOdQueue, 1, pendingOdQueue, 0, pendingOdCount - 1);
        pendingOdCount--;
        pendingOdQueue[pendingOdCount] = 0;
        return result;
    }

    public int extraTurnMask() {
        return extraTurnMask;
    }

    public void setExtraTurnMask(int value) {
        this.extraTurnMask = value;
    }

    /** 返回是否存在因开启前置 OD 而挂起、尚未恢复行动的主回合。 */
    public boolean suspendedNormalTurn() {
        return suspendedNormalTurn;
    }

    /** 设置挂起主回合标记。 */
    public void setSuspendedNormalTurn(boolean value) {
        this.suspendedNormalTurn = value;
    }

    /** 返回当前行动步骤正在消费的追加回合掩码。 */
    public int activeExtraTurnMask() {
        return activeExtraTurnMask;
    }

    /** 设置当前行动步骤正在消费的追加回合掩码。 */
    public void setActiveExtraTurnMask(int value) {
        this.activeExtraTurnMask = value;
    }

    private static void checkEnemySlot(int slot) {
        if (slot < 0 || slot >= MAX_ENEMY_SLOTS) {
            throw new IndexOutOfBoundsException("敌方槽位越界: " + slot);
        }
    }

    public boolean enemyAlive(int slot) {
        checkEnemySlot(slot);
        return enemyAlive[slot];
    }

    public void setEnemyAlive(int slot, boolean alive) {
        checkEnemySlot(slot);
        if (enemyAlive[slot] == alive) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyAlive[slot] = alive;
    }

    public int aliveEnemyCount() {
        int count = 0;
        for (int slot = 0; slot < MAX_ENEMY_SLOTS; slot++) {
            if (enemyAlive[slot]) {
                count++;
            }
        }
        return count;
    }

    public String enemyLabel(int slot) {
        checkEnemySlot(slot);
        return enemyLabels[slot];
    }

    public void setEnemyLabel(int slot, String label) {
        checkEnemySlot(slot);
        String normalized = label == null ? "" : label;
        if (Objects.equals(enemyLabels[slot], normalized)) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyLabels[slot] = normalized;
    }

    /** 在首个空闲/已阵亡的召唤槽位（1..2）召唤子敌人，成功返回槽位索引，无空槽返回 -1。 */
    public int summonEnemy(EnemySetup setup) {
        Objects.requireNonNull(setup, "setup must not be null");
        for (int slot = 1; slot < MAX_ENEMY_SLOTS; slot++) {
            if (!enemyAlive[slot]) {
                ensureEnemyMetaWritable();
                ensureEnemyStatsWritable();
                enemyAlive[slot] = true;
                enemyLabels[slot] = setup.label();
                enemyBarIndices[slot] = 0;
                enemyDps[slot] = canonical(setup.initialDp());
                enemyHps[slot] = canonical(setup.initialHp());
                enemyBreakRates[slot] = canonical(setup.baseBreakRate());
                enemyBrokens[slot] = false;
                enemyElementShieldRemainings[slot] = setup.elementShield() == null
                        ? 0 : setup.elementShield().elements().size();
                resetEnemyAiState(slot);
                if (enemyInscriptionDamages != null) {
                    enemyInscriptionDamages[slot] = 0.0;
                }
                if (enemyInscriptionHitsArr != null) {
                    enemyInscriptionHitsArr[slot] = 0;
                }
                removeStatusesForTarget(BattleRuntimeState.targetIndexForEnemySlot(slot));
                return slot;
            }
        }
        return -1;
    }

    public int barIndex() {
        return enemyBarIndices[0];
    }

    public void setBarIndex(int value) {
        if (enemyBarIndices[0] == value) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyBarIndices[0] = value;
    }

    public int enemyBarIndex(int slot) {
        checkEnemySlot(slot);
        return enemyBarIndices[slot];
    }

    public void setEnemyBarIndex(int slot, int value) {
        checkEnemySlot(slot);
        if (enemyBarIndices[slot] == value) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyBarIndices[slot] = value;
    }

    public double enemyDp() {
        return enemyDps[0];
    }

    public void setEnemyDp(double value) {
        double next = canonical(value);
        if (Double.doubleToLongBits(enemyDps[0]) == Double.doubleToLongBits(next)) {
            return;
        }
        ensureEnemyStatsWritable();
        enemyDps[0] = next;
    }

    public double enemyDp(int slot) {
        checkEnemySlot(slot);
        return enemyDps[slot];
    }

    public void setEnemyDp(int slot, double value) {
        checkEnemySlot(slot);
        double next = canonical(value);
        if (Double.doubleToLongBits(enemyDps[slot]) == Double.doubleToLongBits(next)) {
            return;
        }
        ensureEnemyStatsWritable();
        enemyDps[slot] = next;
    }

    public double enemyHp() {
        return enemyHps[0];
    }

    public void setEnemyHp(double value) {
        double next = canonical(value);
        if (Double.doubleToLongBits(enemyHps[0]) == Double.doubleToLongBits(next)) {
            return;
        }
        ensureEnemyStatsWritable();
        enemyHps[0] = next;
    }

    public double enemyHp(int slot) {
        checkEnemySlot(slot);
        return enemyHps[slot];
    }

    public void setEnemyHp(int slot, double value) {
        checkEnemySlot(slot);
        double next = canonical(value);
        if (Double.doubleToLongBits(enemyHps[slot]) == Double.doubleToLongBits(next)) {
            return;
        }
        ensureEnemyStatsWritable();
        enemyHps[slot] = next;
    }

    public double breakRate() {
        return enemyBreakRates[0];
    }

    public void setBreakRate(double value) {
        double next = canonical(value);
        if (Double.doubleToLongBits(enemyBreakRates[0]) == Double.doubleToLongBits(next)) {
            return;
        }
        ensureEnemyStatsWritable();
        enemyBreakRates[0] = next;
    }

    public double enemyBreakRate(int slot) {
        checkEnemySlot(slot);
        return enemyBreakRates[slot];
    }

    public void setEnemyBreakRate(int slot, double value) {
        checkEnemySlot(slot);
        double next = canonical(value);
        if (Double.doubleToLongBits(enemyBreakRates[slot]) == Double.doubleToLongBits(next)) {
            return;
        }
        ensureEnemyStatsWritable();
        enemyBreakRates[slot] = next;
    }

    public boolean broken() {
        return enemyBrokens[0];
    }

    public void setBroken(boolean value) {
        if (enemyBrokens[0] == value) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyBrokens[0] = value;
    }

    public boolean enemyBroken(int slot) {
        checkEnemySlot(slot);
        return enemyBrokens[slot];
    }

    public void setEnemyBroken(int slot, boolean value) {
        checkEnemySlot(slot);
        if (enemyBrokens[slot] == value) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyBrokens[slot] = value;
    }

    public int elementShieldRemaining() {
        return enemyElementShieldRemainings[0];
    }

    public void setElementShieldRemaining(int value) {
        if (enemyElementShieldRemainings[0] == value) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyElementShieldRemainings[0] = value;
    }

    public int enemyElementShieldRemaining(int slot) {
        checkEnemySlot(slot);
        return enemyElementShieldRemainings[slot];
    }

    public void setEnemyElementShieldRemaining(int slot, int value) {
        checkEnemySlot(slot);
        if (enemyElementShieldRemainings[slot] == value) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyElementShieldRemainings[slot] = value;
    }

    /** 重置指定敌方槽位的倒地回合、蓄力段数、行动游标与单次行动掩码。 */
    public void resetEnemyAiState(int slot) {
        checkEnemySlot(slot);
        boolean needWrite = (enemyBreakDownTurns != null && enemyBreakDownTurns[slot] != 0)
                || (enemyChargeSteps != null && enemyChargeSteps[slot] != 0)
                || (enemyPatternCursors != null && enemyPatternCursors[slot] != 0)
                || (enemyOncePatternMasks != null && enemyOncePatternMasks[slot] != 0L);
        if (!needWrite) {
            return;
        }
        ensureEnemyMetaWritable();
        if (enemyBreakDownTurns != null) {
            enemyBreakDownTurns[slot] = 0;
        }
        if (enemyChargeSteps != null) {
            enemyChargeSteps[slot] = 0;
        }
        if (enemyPatternCursors != null) {
            enemyPatternCursors[slot] = 0;
        }
        if (enemyOncePatternMasks != null) {
            enemyOncePatternMasks[slot] = 0L;
        }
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

    /** 设置指定敌方槽位的破盾倒地剩余回合数（下限钳位为 0）。 */
    public void setEnemyBreakDownTurn(int slot, int value) {
        checkEnemySlot(slot);
        int clamped = Math.max(0, value);
        if (enemyBreakDownTurns == null) {
            if (clamped == 0) {
                return;
            }
            enemyBreakDownTurns = new int[MAX_ENEMY_SLOTS];
            enemyBreakDownTurns[slot] = clamped;
            return;
        }
        if (enemyBreakDownTurns[slot] == clamped) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyBreakDownTurns[slot] = clamped;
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

    /** 设置指定敌方槽位的蓄力段数（下限钳位为 0）。 */
    public void setEnemyChargeStep(int slot, int value) {
        checkEnemySlot(slot);
        int clamped = Math.max(0, value);
        if (enemyChargeSteps == null) {
            if (clamped == 0) {
                return;
            }
            enemyChargeSteps = new int[MAX_ENEMY_SLOTS];
            enemyChargeSteps[slot] = clamped;
            return;
        }
        if (enemyChargeSteps[slot] == clamped) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyChargeSteps[slot] = clamped;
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

    /** 设置指定敌方槽位的行动模式游标（下限钳位为 0）。 */
    public void setEnemyPatternCursor(int slot, int value) {
        checkEnemySlot(slot);
        int clamped = Math.max(0, value);
        if (enemyPatternCursors == null) {
            if (clamped == 0) {
                return;
            }
            enemyPatternCursors = new int[MAX_ENEMY_SLOTS];
            enemyPatternCursors[slot] = clamped;
            return;
        }
        if (enemyPatternCursors[slot] == clamped) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyPatternCursors[slot] = clamped;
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

    /** 设置指定敌方槽位的单次行动条目位掩码。 */
    public void setEnemyOncePatternMask(int slot, long value) {
        checkEnemySlot(slot);
        if (enemyOncePatternMasks == null) {
            if (value == 0L) {
                return;
            }
            enemyOncePatternMasks = new long[MAX_ENEMY_SLOTS];
            enemyOncePatternMasks[slot] = value;
            return;
        }
        if (enemyOncePatternMasks[slot] == value) {
            return;
        }
        ensureEnemyMetaWritable();
        enemyOncePatternMasks[slot] = value;
    }

    public String zoneElement() {
        return zoneElement;
    }

    public void setZoneElement(String value) {
        this.zoneElement = value == null ? "" : value;
    }

    public int paramBorderBonus() {
        return paramBorderBonus;
    }

    public void setParamBorderBonus(int value) {
        this.paramBorderBonus = value;
    }

    public double maxBreakRateOverride() {
        return maxBreakRateOverride;
    }

    public void setMaxBreakRateOverride(double value) {
        this.maxBreakRateOverride = canonical(value);
    }

    public int minOdLevel() {
        return minOdLevel;
    }

    public void setMinOdLevel(int value) {
        this.minOdLevel = value;
    }

    public int skillUseLimit() {
        return skillUseLimit;
    }

    public void setSkillUseLimit(int value) {
        this.skillUseLimit = value;
    }

    public int odSpHealReductionBps() {
        return odSpHealReductionBps;
    }

    public void setOdSpHealReductionBps(int value) {
        this.odSpHealReductionBps = value;
    }

    public int turnLimitOverride() {
        return turnLimitOverride;
    }

    public void setTurnLimitOverride(int value) {
        this.turnLimitOverride = value;
    }

    public int statusCount() {
        return statusCount;
    }

    public int[] statusIds() {
        return Arrays.copyOf(statusIds, statusCount);
    }

    public double[] statusValues() {
        return Arrays.copyOf(statusValues, statusCount);
    }

    public int[] statusRemainings() {
        return Arrays.copyOf(statusRemainings, statusCount);
    }

    public int[] statusOwners() {
        return Arrays.copyOf(statusOwners, statusCount);
    }

    public int[] statusTargets() {
        return Arrays.copyOf(statusTargets, statusCount);
    }

    public boolean[] statusIsPassive() {
        return Arrays.copyOf(statusIsPassive, statusCount);
    }

    public int[] statusExitConds() {
        return Arrays.copyOf(statusExitConds, statusCount);
    }

    public int statusId(int index) {
        return statusIds[index];
    }

    public double statusValue(int index) {
        return statusValues[index];
    }

    public int statusRemaining(int index) {
        return statusRemainings[index];
    }

    public int statusOwner(int index) {
        return statusOwners[index];
    }

    public int statusTarget(int index) {
        return statusTargets[index];
    }

    public boolean statusPassive(int index) {
        return statusIsPassive[index];
    }

    public int statusExitCond(int index) {
        return statusExitConds[index];
    }

    public void setStatusId(int index, int value) {
        checkStatusIndex(index);
        ensureStatusWritable();
        statusIds[index] = value;
    }

    public void setStatusOwner(int index, int value) {
        checkStatusIndex(index);
        ensureStatusWritable();
        statusOwners[index] = value;
    }

    public void setStatusTarget(int index, int value) {
        checkStatusIndex(index);
        ensureStatusWritable();
        statusTargets[index] = value;
    }

    public void setStatusPassive(int index, boolean value) {
        checkStatusIndex(index);
        ensureStatusWritable();
        statusIsPassive[index] = value;
    }

    public void setStatusExitCond(int index, EffectExitCond value) {
        checkStatusIndex(index);
        Objects.requireNonNull(value, "exitCond must not be null");
        ensureStatusWritable();
        statusExitConds[index] = value.ordinal();
    }

    public boolean statusShared() {
        return statusShared;
    }

    public int addStatus(
            int statusId,
            double value,
            int remaining,
            int ownerIndex,
            int targetIndex,
            boolean passive,
            EffectExitCond exitCond) {
        return addStatus(
                statusId,
                value,
                remaining,
                ownerIndex,
                targetIndex,
                passive,
                Objects.requireNonNull(exitCond, "exitCond must not be null").ordinal());
    }

    public int addStatus(
            int statusId,
            double value,
            int remaining,
            int ownerIndex,
            int targetIndex,
            boolean passive,
            int exitCondOrdinal) {
        ensureStatusWritable();
        if (statusCount == statusIds.length) {
            growStatusCapacity();
        }
        int index = statusCount++;
        statusIds[index] = statusId;
        statusValues[index] = canonical(value);
        statusRemainings[index] = remaining;
        statusOwners[index] = ownerIndex;
        statusTargets[index] = targetIndex;
        statusIsPassive[index] = passive;
        statusExitConds[index] = exitCondOrdinal;
        return index;
    }

    public void updateStatus(int index, double value, int remaining) {
        checkStatusIndex(index);
        ensureStatusWritable();
        statusValues[index] = canonical(value);
        statusRemainings[index] = remaining;
    }

    public void removeStatus(int index) {
        checkStatusIndex(index);
        ensureStatusWritable();
        int moved = statusCount - index - 1;
        if (moved > 0) {
            System.arraycopy(statusIds, index + 1, statusIds, index, moved);
            System.arraycopy(statusValues, index + 1, statusValues, index, moved);
            System.arraycopy(statusRemainings, index + 1, statusRemainings, index, moved);
            System.arraycopy(statusOwners, index + 1, statusOwners, index, moved);
            System.arraycopy(statusTargets, index + 1, statusTargets, index, moved);
            System.arraycopy(statusIsPassive, index + 1, statusIsPassive, index, moved);
            System.arraycopy(statusExitConds, index + 1, statusExitConds, index, moved);
        }
        statusCount--;
        int last = statusCount;
        statusIds[last] = 0;
        statusValues[last] = 0.0;
        statusRemainings[last] = 0;
        statusOwners[last] = 0;
        statusTargets[last] = 0;
        statusIsPassive[last] = false;
        statusExitConds[last] = 0;
    }

    /** 清除状态池中所有指向指定目标索引（如召唤槽位 -2/-3）的状态。 */
    public void removeStatusesForTarget(int targetIndex) {
        for (int i = statusCount - 1; i >= 0; i--) {
            if (statusTargets[i] == targetIndex) {
                removeStatus(i);
            }
        }
    }

    public void clearStatuses() {
        statusCount = 0;
    }

    private void checkStatusIndex(int index) {
        if (index < 0 || index >= statusCount) {
            throw new IndexOutOfBoundsException("状态索引越界: " + index);
        }
    }

    private void ensureStatusWritable() {
        if (!statusShared) {
            return;
        }
        // 从空数组或共享快照首次写入时直接分配至少 8 槽容量，省去空克隆与二次扩容。
        int capacity = Math.max(8, statusCount);
        statusIds = Arrays.copyOf(statusIds, capacity);
        statusValues = Arrays.copyOf(statusValues, capacity);
        statusRemainings = Arrays.copyOf(statusRemainings, capacity);
        statusOwners = Arrays.copyOf(statusOwners, capacity);
        statusTargets = Arrays.copyOf(statusTargets, capacity);
        statusIsPassive = Arrays.copyOf(statusIsPassive, capacity);
        statusExitConds = Arrays.copyOf(statusExitConds, capacity);
        statusShared = false;
    }

    private void growStatusCapacity() {
        int nextCapacity = Math.max(8, statusIds.length * 2);
        statusIds = Arrays.copyOf(statusIds, nextCapacity);
        statusValues = Arrays.copyOf(statusValues, nextCapacity);
        statusRemainings = Arrays.copyOf(statusRemainings, nextCapacity);
        statusOwners = Arrays.copyOf(statusOwners, nextCapacity);
        statusTargets = Arrays.copyOf(statusTargets, nextCapacity);
        statusIsPassive = Arrays.copyOf(statusIsPassive, nextCapacity);
        statusExitConds = Arrays.copyOf(statusExitConds, nextCapacity);
    }

    public double totalDamage() {
        return totalDamage;
    }

    public void setTotalDamage(double value) {
        this.totalDamage = canonical(value);
    }

    public double maxSingleDamage() {
        return maxSingleDamage;
    }

    public void setMaxSingleDamage(double value) {
        this.maxSingleDamage = canonical(value);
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

    public void setReinforcedMode(int index, boolean value) {
        checkPartyIndex(index);
        if (value) {
            reinforcedMask |= 1 << index;
        } else {
            reinforcedMask &= ~(1 << index);
        }
    }

    /**
     * 同时设置强化模式与强化属性。
     *
     * @param memberIndex 成员索引
     * @param active      是否开启强化模式
     * @param element     强化属性；关闭强化模式时忽略，{@code null} 规范为空串
     */
    public void setReinforcedMode(int memberIndex, boolean active, String element) {
        checkPartyIndex(memberIndex);
        if (active) {
            reinforcedMask |= 1 << memberIndex;
        } else {
            reinforcedMask &= ~(1 << memberIndex);
        }
        setReinforcedElementUnchecked(memberIndex, active ? (element == null ? "" : element) : "");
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

    public void setReinforcedElement(int index, String value) {
        checkPartyIndex(index);
        setReinforcedElementUnchecked(index, value == null ? "" : value);
    }

    private void setReinforcedElementUnchecked(int index, String normalized) {
        if (normalized.isEmpty()) {
            if (reinforcedElement != null) {
                reinforcedElement[index] = "";
            }
            return;
        }
        if (reinforcedElement == null) {
            reinforcedElement = new String[sp.length];
            Arrays.fill(reinforcedElement, "");
        }
        reinforcedElement[index] = normalized;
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

    public void setDivineMightMode(int index, boolean value) {
        checkPartyIndex(index);
        if (value) {
            divineMightMask |= 1 << index;
        } else {
            divineMightMask &= ~(1 << index);
        }
    }

    public double enemyInscriptionDamage() {
        return enemyInscriptionDamages == null ? 0.0 : enemyInscriptionDamages[0];
    }

    public void setEnemyInscriptionDamage(double value) {
        setEnemyInscriptionDamage(0, value);
    }

    public double enemyInscriptionDamage(int slot) {
        checkEnemySlot(slot);
        return enemyInscriptionDamages == null ? 0.0 : enemyInscriptionDamages[slot];
    }

    public void setEnemyInscriptionDamage(int slot, double value) {
        checkEnemySlot(slot);
        double normalized = Double.isFinite(value) ? value : 0.0;
        double clamped = canonical(Math.min(
                Math.max(normalized, 0.0), ENEMY_INSCRIPTION_DAMAGE_LIMIT));
        if (clamped == 0.0) {
            if (enemyInscriptionDamages != null) {
                enemyInscriptionDamages[slot] = 0.0;
            }
            return;
        }
        if (enemyInscriptionDamages == null) {
            enemyInscriptionDamages = new double[MAX_ENEMY_SLOTS];
        }
        enemyInscriptionDamages[slot] = clamped;
    }

    public int enemyInscriptionHits() {
        return enemyInscriptionHitsArr == null ? 0 : enemyInscriptionHitsArr[0];
    }

    public void setEnemyInscriptionHits(int value) {
        setEnemyInscriptionHits(0, value);
    }

    public int enemyInscriptionHits(int slot) {
        checkEnemySlot(slot);
        return enemyInscriptionHitsArr == null ? 0 : enemyInscriptionHitsArr[slot];
    }

    public void setEnemyInscriptionHits(int slot, int value) {
        checkEnemySlot(slot);
        int clamped = Math.max(0, value);
        if (clamped == 0) {
            if (enemyInscriptionHitsArr != null) {
                enemyInscriptionHitsArr[slot] = 0;
            }
            return;
        }
        if (enemyInscriptionHitsArr == null) {
            enemyInscriptionHitsArr = new int[MAX_ENEMY_SLOTS];
        }
        enemyInscriptionHitsArr[slot] = clamped;
    }

    public double synchroGauge() {
        return synchroGauge;
    }

    /** 设置同步率并夹紧至 [0, MAX_GAUGE]；低于满槽阈值时自动撤销爆裂与后排行动解锁。 */
    public void setSynchroGauge(double value) {
        double clamped = Double.isFinite(value)
                ? Math.min(SynchroConfig.MAX_GAUGE, Math.max(0.0, value))
                : 0.0;
        this.synchroGauge = canonical(clamped);
        if (this.synchroGauge < SynchroConfig.MAX_GAUGE - 1e-9) {
            this.synchroBurstActive = false;
            this.synchroBacklineActionUnlocked = false;
        }
    }

    public boolean synchroBurstActive() {
        return synchroBurstActive;
    }

    public void setSynchroBurstActive(boolean value) {
        this.synchroBurstActive = value;
    }

    public boolean synchroFullOdGranted() {
        return synchroFullOdGranted;
    }

    public void setSynchroFullOdGranted(boolean value) {
        this.synchroFullOdGranted = value;
    }

    public boolean synchroBacklineActionUnlocked() {
        return synchroBacklineActionUnlocked;
    }

    public void setSynchroBacklineActionUnlocked(boolean value) {
        this.synchroBacklineActionUnlocked = value;
    }

    public BattleRuntimeState freeze() {
        return new BattleRuntimeState(this);
    }
}
