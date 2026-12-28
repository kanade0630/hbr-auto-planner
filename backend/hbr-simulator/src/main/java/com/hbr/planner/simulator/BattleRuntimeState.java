package com.hbr.planner.simulator;

import java.util.Arrays;
import java.util.Objects;

/** 不可变战斗状态公开视图。 */
public final class BattleRuntimeState {

    public static final int PARTY_SLOTS = 6;
    public static final int FRONT_SLOTS = 3;
    public static final int ENEMY_TARGET_INDEX = -1;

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
    private final int[] specialGauge;
    private final int[] order;
    private final int[] skillUses;
    private final int[] skillCastCounts;
    private final int[] skillUseOffsets;
    private final double odGauge;
    private final int activeOdLevel;
    private final int odTurnsRemaining;
    private final int[] pendingOdQueue;
    private final int pendingOdCount;
    private final int extraTurnMask;
    private final int barIndex;
    private final double enemyDp;
    private final double enemyHp;
    private final double breakRate;
    private final boolean broken;
    private final int elementShieldRemaining;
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
    private final int statusCount;
    private final double totalDamage;
    private final double maxSingleDamage;
    private final int reinforcedMask;
    private final String[] reinforcedElement;
    private final int divineMightMask;
    private final double enemyInscriptionDamage;
    private final int enemyInscriptionHits;

    BattleRuntimeState(MutableBattleState source) {
        this.turn = source.turn();
        this.subTurn = source.subTurn();
        this.turnKind = source.turnKind();
        this.sp = source.rawSp().clone();
        this.ep = source.rawEp().clone();
        this.dp = canonical(source.rawDp());
        this.hp = canonical(source.rawHp());
        this.token = source.rawToken().clone();
        this.morale = source.rawMorale().clone();
        this.motivation = source.rawMotivation().clone();
        this.fireMark = source.rawFireMark().clone();
        this.iceMark = source.rawIceMark().clone();
        this.specialGauge = source.rawSpecialGauge().clone();
        this.order = source.rawOrder().clone();
        this.skillUses = source.rawSkillUses().clone();
        this.skillCastCounts = source.rawSkillCastCounts().clone();
        this.skillUseOffsets = source.rawSkillUseOffsets().clone();
        this.odGauge = canonical(source.odGauge());
        this.activeOdLevel = source.activeOdLevel();
        this.odTurnsRemaining = source.odTurnsRemaining();
        this.pendingOdQueue = Arrays.copyOf(
                source.rawPendingOdQueue(), source.pendingOdCount());
        this.pendingOdCount = source.pendingOdCount();
        this.extraTurnMask = source.extraTurnMask();
        this.barIndex = source.barIndex();
        this.enemyDp = canonical(source.enemyDp());
        this.enemyHp = canonical(source.enemyHp());
        this.breakRate = canonical(source.breakRate());
        this.broken = source.broken();
        this.elementShieldRemaining = source.elementShieldRemaining();
        this.zoneElement = source.zoneElement();
        this.paramBorderBonus = source.paramBorderBonus();
        this.maxBreakRateOverride = canonical(source.maxBreakRateOverride());
        this.minOdLevel = source.minOdLevel();
        this.skillUseLimit = source.skillUseLimit();
        this.odSpHealReductionBps = source.odSpHealReductionBps();
        this.turnLimitOverride = source.turnLimitOverride();
        this.statusCount = source.statusCount();
        this.statusIds = Arrays.copyOf(source.rawStatusIds(), source.statusCount());
        this.statusValues = canonical(source.rawStatusValues(), source.statusCount());
        this.statusRemainings = Arrays.copyOf(
                source.rawStatusRemainings(), source.statusCount());
        this.statusOwners = Arrays.copyOf(source.rawStatusOwners(), source.statusCount());
        this.statusTargets = Arrays.copyOf(source.rawStatusTargets(), source.statusCount());
        this.statusIsPassive = Arrays.copyOf(
                source.rawStatusIsPassive(), source.statusCount());
        this.statusExitConds = Arrays.copyOf(
                source.rawStatusExitConds(), source.statusCount());
        this.totalDamage = canonical(source.totalDamage());
        this.maxSingleDamage = canonical(source.maxSingleDamage());
        this.reinforcedMask = source.reinforcedMask();
        String[] sourceReinforcedElement = source.rawReinforcedElement();
        this.reinforcedElement = sourceReinforcedElement == null ? null : sourceReinforcedElement.clone();
        this.divineMightMask = source.divineMightMask();
        this.enemyInscriptionDamage = canonical(source.enemyInscriptionDamage());
        this.enemyInscriptionHits = source.enemyInscriptionHits();
    }

    private BattleRuntimeState(BattleRuntimeState source) {
        this.turn = source.turn;
        this.subTurn = source.subTurn;
        this.turnKind = source.turnKind;
        this.sp = source.sp.clone();
        this.ep = source.ep.clone();
        this.dp = source.dp.clone();
        this.hp = source.hp.clone();
        this.token = source.token.clone();
        this.morale = source.morale.clone();
        this.motivation = source.motivation.clone();
        this.fireMark = source.fireMark.clone();
        this.iceMark = source.iceMark.clone();
        this.specialGauge = source.specialGauge.clone();
        this.order = source.order.clone();
        this.skillUses = source.skillUses.clone();
        this.skillCastCounts = source.skillCastCounts.clone();
        this.skillUseOffsets = source.skillUseOffsets.clone();
        this.odGauge = source.odGauge;
        this.activeOdLevel = source.activeOdLevel;
        this.odTurnsRemaining = source.odTurnsRemaining;
        this.pendingOdQueue = source.pendingOdQueue.clone();
        this.pendingOdCount = source.pendingOdCount;
        this.extraTurnMask = source.extraTurnMask;
        this.barIndex = source.barIndex;
        this.enemyDp = source.enemyDp;
        this.enemyHp = source.enemyHp;
        this.breakRate = source.breakRate;
        this.broken = source.broken;
        this.elementShieldRemaining = source.elementShieldRemaining;
        this.zoneElement = source.zoneElement;
        this.paramBorderBonus = source.paramBorderBonus;
        this.maxBreakRateOverride = source.maxBreakRateOverride;
        this.minOdLevel = source.minOdLevel;
        this.skillUseLimit = source.skillUseLimit;
        this.odSpHealReductionBps = source.odSpHealReductionBps;
        this.turnLimitOverride = source.turnLimitOverride;
        this.statusIds = source.statusIds.clone();
        this.statusValues = source.statusValues.clone();
        this.statusRemainings = source.statusRemainings.clone();
        this.statusOwners = source.statusOwners.clone();
        this.statusTargets = source.statusTargets.clone();
        this.statusIsPassive = source.statusIsPassive.clone();
        this.statusExitConds = source.statusExitConds.clone();
        this.statusCount = source.statusCount;
        this.totalDamage = source.totalDamage;
        this.maxSingleDamage = source.maxSingleDamage;
        this.reinforcedMask = source.reinforcedMask;
        this.reinforcedElement = source.reinforcedElement == null ? null : source.reinforcedElement.clone();
        this.divineMightMask = source.divineMightMask;
        this.enemyInscriptionDamage = source.enemyInscriptionDamage;
        this.enemyInscriptionHits = source.enemyInscriptionHits;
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

    public int[] skillCastCounts() {
        return skillCastCounts.clone();
    }

    public int skillCastCount(int memberIndex, int skillIndex) {
        return skillCastCounts[skillUseOffsets[memberIndex] + skillIndex];
    }

    public int[] skillUseOffsets() {
        return skillUseOffsets.clone();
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

    public int extraTurnMask() {
        return extraTurnMask;
    }

    public int barIndex() {
        return barIndex;
    }

    public double enemyDp() {
        return enemyDp;
    }

    public double enemyHp() {
        return enemyHp;
    }

    public double breakRate() {
        return breakRate;
    }

    public boolean broken() {
        return broken;
    }

    public int elementShieldRemaining() {
        return elementShieldRemaining;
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

    public double enemyInscriptionDamage() {
        return enemyInscriptionDamage;
    }

    public int enemyInscriptionHits() {
        return enemyInscriptionHits;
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
        hash = mix(hash, specialGauge);
        hash = mix(hash, order);
        hash = mix(hash, skillUses);
        hash = mix(hash, skillCastCounts);
        hash = mix(hash, skillUseOffsets);
        hash = mix(hash, Double.doubleToLongBits(odGauge));
        hash = mix(hash, activeOdLevel);
        hash = mix(hash, odTurnsRemaining);
        hash = mix(hash, pendingOdCount);
        for (int index = 0; index < pendingOdCount; index++) {
            hash = mix(hash, pendingOdQueue[index]);
        }
        hash = mix(hash, extraTurnMask);
        hash = mix(hash, barIndex);
        hash = mix(hash, Double.doubleToLongBits(enemyDp));
        hash = mix(hash, Double.doubleToLongBits(enemyHp));
        hash = mix(hash, Double.doubleToLongBits(breakRate));
        hash = mix(hash, broken ? 1 : 0);
        hash = mix(hash, elementShieldRemaining);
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
        }
        hash = mix(hash, Double.doubleToLongBits(totalDamage));
        hash = mix(hash, Double.doubleToLongBits(maxSingleDamage));
        hash = mixReinforcedMask(hash, reinforcedMask, sp.length);
        hash = mixReinforcedElement(hash, reinforcedElement, sp.length);
        hash = mixReinforcedMask(hash, divineMightMask, sp.length);
        hash = mix(hash, Double.doubleToLongBits(enemyInscriptionDamage));
        hash = mix(hash, enemyInscriptionHits);
        return hash;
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
                && barIndex == that.barIndex
                && Double.compare(enemyDp, that.enemyDp) == 0
                && Double.compare(enemyHp, that.enemyHp) == 0
                && Double.compare(breakRate, that.breakRate) == 0
                && broken == that.broken
                && elementShieldRemaining == that.elementShieldRemaining
                && paramBorderBonus == that.paramBorderBonus
                && Double.compare(maxBreakRateOverride, that.maxBreakRateOverride) == 0
                && minOdLevel == that.minOdLevel
                && skillUseLimit == that.skillUseLimit
                && odSpHealReductionBps == that.odSpHealReductionBps
                && turnLimitOverride == that.turnLimitOverride
                && Objects.equals(zoneElement, that.zoneElement)
                && statusCount == that.statusCount
                && Double.compare(totalDamage, that.totalDamage) == 0
                && Double.compare(maxSingleDamage, that.maxSingleDamage) == 0
                && Double.compare(enemyInscriptionDamage, that.enemyInscriptionDamage) == 0
                && enemyInscriptionHits == that.enemyInscriptionHits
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
                && Arrays.equals(specialGauge, that.specialGauge)
                && Arrays.equals(order, that.order)
                && Arrays.equals(skillUses, that.skillUses)
                && Arrays.equals(skillCastCounts, that.skillCastCounts)
                && Arrays.equals(skillUseOffsets, that.skillUseOffsets)
                && Arrays.equals(pendingOdQueue, 0, pendingOdCount, that.pendingOdQueue, 0, that.pendingOdCount)
                && Arrays.equals(statusIds, 0, statusCount, that.statusIds, 0, that.statusCount)
                && Arrays.equals(statusValues, 0, statusCount, that.statusValues, 0, that.statusCount)
                && Arrays.equals(statusRemainings, 0, statusCount, that.statusRemainings, 0, that.statusCount)
                && Arrays.equals(statusOwners, 0, statusCount, that.statusOwners, 0, that.statusCount)
                && Arrays.equals(statusTargets, 0, statusCount, that.statusTargets, 0, that.statusCount)
                && Arrays.equals(statusIsPassive, 0, statusCount, that.statusIsPassive, 0, that.statusCount)
                && Arrays.equals(statusExitConds, 0, statusCount, that.statusExitConds, 0, that.statusCount);
    }

    @Override
    public int hashCode() {
        int result = Objects.hash(
                turn, subTurn, turnKind, odGauge, activeOdLevel, odTurnsRemaining,
                pendingOdCount, extraTurnMask, barIndex, enemyDp, enemyHp, breakRate, broken,
                elementShieldRemaining, zoneElement, paramBorderBonus, maxBreakRateOverride,
                minOdLevel, skillUseLimit, odSpHealReductionBps, turnLimitOverride,
                statusCount, totalDamage, maxSingleDamage,
                enemyInscriptionDamage, enemyInscriptionHits);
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
        result = 31 * result + Arrays.hashCode(specialGauge);
        result = 31 * result + Arrays.hashCode(order);
        result = 31 * result + Arrays.hashCode(skillUses);
        result = 31 * result + Arrays.hashCode(skillCastCounts);
        result = 31 * result + Arrays.hashCode(skillUseOffsets);
        result = 31 * result + Arrays.hashCode(Arrays.copyOf(pendingOdQueue, pendingOdCount));
        result = 31 * result + Arrays.hashCode(Arrays.copyOf(statusIds, statusCount));
        result = 31 * result + Arrays.hashCode(Arrays.copyOf(statusValues, statusCount));
        result = 31 * result + Arrays.hashCode(Arrays.copyOf(statusRemainings, statusCount));
        result = 31 * result + Arrays.hashCode(Arrays.copyOf(statusOwners, statusCount));
        result = 31 * result + Arrays.hashCode(Arrays.copyOf(statusTargets, statusCount));
        result = 31 * result + Arrays.hashCode(Arrays.copyOf(statusIsPassive, statusCount));
        result = 31 * result + Arrays.hashCode(Arrays.copyOf(statusExitConds, statusCount));
        return result;
    }
}
