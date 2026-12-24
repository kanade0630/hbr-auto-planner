package com.hbr.planner.core;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pure math helpers shared by the battle kernel, the simulator and the solver.
 */
public final class BattleMath {

    private static final double EPSILON = 1e-9;

    private static final double EARRING_MAX_RATE = 0.15;

    private static final double EARRING_MIN_RATE = 0.05;

    private static final int EARRING_FLOOR_HIT_COUNT = 10;

    private BattleMath() {
    }

    /**
     * Rounds a value to two decimal places (half up) with a small anti-jitter tolerance.
     */
    public static double round2(double value) {
        return BigDecimal.valueOf(value + EPSILON).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }

    /**
     * Floors a value to two decimal places with a small anti-jitter tolerance.
     */
    public static double floor2(double value) {
        return BigDecimal.valueOf(value + EPSILON).setScale(2, RoundingMode.FLOOR).doubleValue();
    }

    /**
     * Clamps a value into the inclusive {@code [min, max]} range.
     *
     * @throws IllegalArgumentException if {@code min > max}
     */
    public static double clamp(double value, double min, double max) {
        if (min > max) {
            throw new IllegalArgumentException("min must not be greater than max: min=" + min + ", max=" + max);
        }
        if (value < min) {
            return min;
        }
        if (value > max) {
            return max;
        }
        return value;
    }

    /**
     * Corrected HP/DP earring damage rate curve.
     *
     * <p>The rate decreases linearly from {@code 0.15} at 1 hit to {@code 0.05} at 10 hits and stays at
     * {@code 0.05} for any higher hit count.
     *
     * @throws IllegalArgumentException if {@code hitCount <= 0}
     */
    public static double earringRate(int hitCount) {
        if (hitCount <= 0) {
            throw new IllegalArgumentException("hitCount must be positive: " + hitCount);
        }
        if (hitCount >= EARRING_FLOOR_HIT_COUNT) {
            return EARRING_MIN_RATE;
        }
        double slope = (EARRING_MAX_RATE - EARRING_MIN_RATE) / (EARRING_FLOOR_HIT_COUNT - 1);
        return EARRING_MAX_RATE - slope * (hitCount - 1);
    }
}
