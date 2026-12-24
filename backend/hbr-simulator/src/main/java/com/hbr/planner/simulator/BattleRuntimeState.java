package com.hbr.planner.simulator;

import java.util.Arrays;
import java.util.Objects;

/**
 * Compact, mutable-by-copy battle state.
 *
 * <p>All per-member / per-enemy values live in primitive arrays so the state stays allocation cheap
 * during search. Every public entry point that hands a state to the outside world returns or
 * accepts copies, and {@link #copy()} clones all arrays so states never alias each other.
 */
public final class BattleRuntimeState {

    private final int[] sp;
    private final int[] frontSlots;
    private final double[] enemyDp;
    private final double[] enemyHp;
    private final int turn;
    private final double destructionRate;
    private final double odGauge;

    public BattleRuntimeState(
            int[] sp,
            int[] frontSlots,
            double[] enemyDp,
            double[] enemyHp,
            int turn,
            double destructionRate,
            double odGauge) {
        this.sp = Objects.requireNonNull(sp, "sp must not be null").clone();
        this.frontSlots = Objects.requireNonNull(frontSlots, "frontSlots must not be null").clone();
        this.enemyDp = Objects.requireNonNull(enemyDp, "enemyDp must not be null").clone();
        this.enemyHp = Objects.requireNonNull(enemyHp, "enemyHp must not be null").clone();
        if (sp.length != frontSlots.length) {
            throw new IllegalArgumentException("sp and frontSlots must have the same length");
        }
        if (enemyDp.length != enemyHp.length) {
            throw new IllegalArgumentException("enemyDp and enemyHp must have the same length");
        }
        this.turn = turn;
        this.destructionRate = destructionRate;
        this.odGauge = odGauge;
    }

    private BattleRuntimeState(BattleRuntimeState source) {
        this.sp = source.sp.clone();
        this.frontSlots = source.frontSlots.clone();
        this.enemyDp = source.enemyDp.clone();
        this.enemyHp = source.enemyHp.clone();
        this.turn = source.turn;
        this.destructionRate = source.destructionRate;
        this.odGauge = source.odGauge;
    }

    /**
     * Returns a deep copy that shares no primitive array with this state.
     */
    public BattleRuntimeState copy() {
        return new BattleRuntimeState(this);
    }

    public int partySize() {
        return sp.length;
    }

    public int enemyCount() {
        return enemyDp.length;
    }

    public int turn() {
        return turn;
    }

    public double destructionRate() {
        return destructionRate;
    }

    public double odGauge() {
        return odGauge;
    }

    public int sp(int memberIndex) {
        return sp[memberIndex];
    }

    public int frontSlot(int memberIndex) {
        return frontSlots[memberIndex];
    }

    public double enemyDp(int enemyIndex) {
        return enemyDp[enemyIndex];
    }

    public double enemyHp(int enemyIndex) {
        return enemyHp[enemyIndex];
    }

    int[] spArray() {
        return sp;
    }

    int[] frontSlotsArray() {
        return frontSlots;
    }

    double[] enemyDpArray() {
        return enemyDp;
    }

    double[] enemyHpArray() {
        return enemyHp;
    }

    /**
     * Returns a new state with a single member SP value replaced.
     */
    public BattleRuntimeState withSp(int memberIndex, int value) {
        BattleRuntimeState next = copy();
        next.sp[memberIndex] = value;
        return next;
    }

    /**
     * Returns a new state with the turn counter replaced.
     */
    public BattleRuntimeState withTurn(int value) {
        return new BattleRuntimeState(sp, frontSlots, enemyDp, enemyHp, value, destructionRate, odGauge);
    }

    /**
     * Returns a new state with the OD gauge replaced.
     */
    public BattleRuntimeState withOdGauge(double value) {
        return new BattleRuntimeState(sp, frontSlots, enemyDp, enemyHp, turn, destructionRate, value);
    }

    /**
     * Deterministic 64-bit hash over every scalar and array element of this state.
     */
    public long stateHash() {
        long hash = 0x9E3779B97F4A7C15L;
        hash = mix(hash, turn);
        hash = mix(hash, Double.doubleToLongBits(destructionRate));
        hash = mix(hash, Double.doubleToLongBits(odGauge));
        for (int value : sp) {
            hash = mix(hash, value);
        }
        for (int value : frontSlots) {
            hash = mix(hash, value);
        }
        for (double value : enemyDp) {
            hash = mix(hash, Double.doubleToLongBits(value));
        }
        for (double value : enemyHp) {
            hash = mix(hash, Double.doubleToLongBits(value));
        }
        return hash;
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
                && Double.compare(destructionRate, that.destructionRate) == 0
                && Double.compare(odGauge, that.odGauge) == 0
                && Arrays.equals(sp, that.sp)
                && Arrays.equals(frontSlots, that.frontSlots)
                && Arrays.equals(enemyDp, that.enemyDp)
                && Arrays.equals(enemyHp, that.enemyHp);
    }

    @Override
    public int hashCode() {
        int result = Arrays.hashCode(sp);
        result = 31 * result + Arrays.hashCode(frontSlots);
        result = 31 * result + Arrays.hashCode(enemyDp);
        result = 31 * result + Arrays.hashCode(enemyHp);
        result = 31 * result + Integer.hashCode(turn);
        result = 31 * result + Double.hashCode(destructionRate);
        result = 31 * result + Double.hashCode(odGauge);
        return result;
    }

    @Override
    public String toString() {
        return "BattleRuntimeState{turn=" + turn
                + ", partySize=" + sp.length
                + ", enemyCount=" + enemyDp.length
                + ", destructionRate=" + destructionRate
                + ", odGauge=" + odGauge
                + ", sp=" + Arrays.toString(sp)
                + ", frontSlots=" + Arrays.toString(frontSlots)
                + ", enemyDp=" + Arrays.toString(enemyDp)
                + ", enemyHp=" + Arrays.toString(enemyHp)
                + '}';
    }
}
