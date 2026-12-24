package com.hbr.planner.core.od;

import com.hbr.planner.model.BattleMode;

/**
 * OverDrive gauge configuration: battle mode plus display unit.
 *
 * <p>The gauge cap, the maximum reachable OD level and the per-level OD cost are all derived from the
 * battle mode; the display unit only changes how the very same quantity is presented.
 */
public enum OdGaugeMode {
    /** Normal scoring, percent gauge: cap {@code 300%}, OD1..OD3, {@code 100%} per level. */
    NORMAL_PERCENT(BattleMode.NORMAL, OdDisplayUnit.PERCENT, 300.0, 3, 100.0),
    /** Normal scoring, hit gauge: cap {@code 120 hits}, OD1..OD3, {@code 40 hits} per level. */
    NORMAL_HITS(BattleMode.NORMAL, OdDisplayUnit.HITS, 120.0, 3, 40.0),
    /** EX scoring, percent gauge: cap {@code 500%}, OD1..OD5, {@code 100%} per level. */
    EX_PERCENT(BattleMode.EX, OdDisplayUnit.PERCENT, 500.0, 5, 100.0),
    /** EX scoring, hit gauge: cap {@code 200 hits}, OD1..OD5, {@code 40 hits} per level. */
    EX_HITS(BattleMode.EX, OdDisplayUnit.HITS, 200.0, 5, 40.0);

    private final BattleMode battleMode;
    private final OdDisplayUnit unit;
    private final double maxCap;
    private final int maxOdLevel;
    private final double costPerLevel;

    OdGaugeMode(BattleMode battleMode, OdDisplayUnit unit, double maxCap, int maxOdLevel, double costPerLevel) {
        this.battleMode = battleMode;
        this.unit = unit;
        this.maxCap = maxCap;
        this.maxOdLevel = maxOdLevel;
        this.costPerLevel = costPerLevel;
    }

    public BattleMode battleMode() {
        return battleMode;
    }

    public OdDisplayUnit unit() {
        return unit;
    }

    /** Upper bound of the gauge in the unit of this mode. */
    public double maxCap() {
        return maxCap;
    }

    /** Highest reachable OD level ({@code 3} for normal scoring, {@code 5} for EX scoring). */
    public int maxOdLevel() {
        return maxOdLevel;
    }

    /** OD consumed by a single OD level, expressed in the unit of this mode. */
    public double costPerLevel() {
        return costPerLevel;
    }

    /**
     * Resolves the gauge mode for the given battle mode and display unit.
     *
     * @throws IllegalArgumentException if any argument is {@code null}
     */
    public static OdGaugeMode of(BattleMode battleMode, OdDisplayUnit unit) {
        OdValidation.requireNonNull("battleMode", battleMode);
        OdValidation.requireNonNull("unit", unit);
        if (battleMode == BattleMode.EX) {
            return unit == OdDisplayUnit.PERCENT ? EX_PERCENT : EX_HITS;
        }
        return unit == OdDisplayUnit.PERCENT ? NORMAL_PERCENT : NORMAL_HITS;
    }
}
