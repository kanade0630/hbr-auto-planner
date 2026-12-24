package com.hbr.planner.core.damage;

/**
 * Tunable constants of the damage attenuation curves.
 *
 * <p>The defaults mirror the official {@code battle_config.json} values: a normal decay starting at
 * one billion with a hard cap of two billion, plus the two-layer EX decay starting at ten million.
 *
 * @param normalThreshold pre-attenuation damage below which no attenuation is applied
 * @param normalCap       hard upper bound of the normal attenuation curve
 * @param normalDecay     exponential decay coefficient of the normal curve
 * @param exThreshold     pre-attenuation damage below which no EX attenuation is applied
 * @param exA             logarithmic coefficient of the EX first layer
 * @param exB             logarithmic slope of the EX first layer
 */
public record AttenuationConfig(
        double normalThreshold,
        double normalCap,
        double normalDecay,
        double exThreshold,
        double exA,
        double exB) {

    /** Official battle configuration. */
    public static final AttenuationConfig DEFAULT =
            new AttenuationConfig(1_000_000_000.0, 2_000_000_000.0, 0.7, 10_000_000.0, 443_400_000.0, 0.02046);

    public AttenuationConfig {
        requireFinite(normalThreshold, "normalThreshold");
        requireFinite(normalCap, "normalCap");
        requireFinite(normalDecay, "normalDecay");
        requireFinite(exThreshold, "exThreshold");
        requireFinite(exA, "exA");
        requireFinite(exB, "exB");
        requirePositive(normalThreshold, "normalThreshold");
        requirePositive(normalDecay, "normalDecay");
        requirePositive(exThreshold, "exThreshold");
        requirePositive(exA, "exA");
        requirePositive(exB, "exB");
        if (normalCap <= normalThreshold) {
            throw new IllegalArgumentException(
                    "normalCap must be greater than normalThreshold: normalCap=" + normalCap
                            + ", normalThreshold=" + normalThreshold);
        }
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }

    private static void requirePositive(double value, String name) {
        if (value <= 0.0) {
            throw new IllegalArgumentException(name + " must be positive: " + value);
        }
    }
}
