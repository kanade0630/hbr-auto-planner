package com.hbr.planner.core.damage;

import com.hbr.planner.core.BattleMath;
import java.util.OptionalDouble;

/**
 * Damage attenuation and its analytical inverse.
 *
 * <p>Two curves are supported:
 * <ul>
 *   <li>the normal curve, an exponential decay between {@code normalThreshold} and {@code normalCap};</li>
 *   <li>the EX curve, a logarithmic first layer that is stacked on top of the normal curve.</li>
 * </ul>
 *
 * <p>Both inverses are solved analytically, which removes the legacy binary-search ceiling at two
 * billion pre-attenuation damage.
 */
public final class DamageAttenuation {

    private static final double MAX_SAFE_INTEGER = 9_007_199_254_740_991.0;

    private DamageAttenuation() {
    }

    /** Applies the normal attenuation curve using {@link AttenuationConfig#DEFAULT}. */
    public static double applyNormal(double damage, double floatVal) {
        return applyNormal(damage, floatVal, AttenuationConfig.DEFAULT);
    }

    /** Applies the normal attenuation curve using the supplied configuration. */
    public static double applyNormal(double damage, double floatVal, AttenuationConfig config) {
        requireConfig(config);
        requireNonNegative(damage, "damage");
        requireNonNegative(floatVal, "floatVal");
        double scaled = damage * floatVal;
        if (scaled <= config.normalThreshold()) {
            return scaled;
        }
        double span = config.normalCap() - config.normalThreshold();
        double expTerm = span * Math.exp(config.normalDecay() * (1.0 - scaled / config.normalThreshold()));
        if (expTerm <= 0.0 || config.normalCap() - expTerm >= config.normalCap()) {
            return config.normalCap();
        }
        return BattleMath.floor2(Math.min(config.normalCap() - expTerm, config.normalCap()));
    }

    /** Applies the two-layer EX attenuation curve using {@link AttenuationConfig#DEFAULT}. */
    public static double applyEx(double damage, double floatVal) {
        return applyEx(damage, floatVal, AttenuationConfig.DEFAULT);
    }

    /** Applies the two-layer EX attenuation curve using the supplied configuration. */
    public static double applyEx(double damage, double floatVal, AttenuationConfig config) {
        requireConfig(config);
        requireNonNegative(damage, "damage");
        requireNonNegative(floatVal, "floatVal");
        double scaled = damage * floatVal;
        if (scaled <= config.exThreshold()) {
            return scaled;
        }
        double logVal = config.exThreshold()
                + config.exA() * Math.log(1.0
                        + config.exB() * (scaled - config.exThreshold()) / config.exThreshold());
        double firstLayer = BattleMath.floor2(Math.min(logVal, MAX_SAFE_INTEGER));
        if (firstLayer > config.normalThreshold()) {
            return applyNormal(firstLayer, 1.0, config);
        }
        return firstLayer;
    }

    /**
     * Analytically inverts the normal attenuation curve using {@link AttenuationConfig#DEFAULT}.
     *
     * @return the pre-attenuation damage, or empty when the target is unreachable
     */
    public static OptionalDouble reverseNormal(double target) {
        return reverseNormal(target, AttenuationConfig.DEFAULT);
    }

    /** Analytically inverts the normal attenuation curve using the supplied configuration. */
    public static OptionalDouble reverseNormal(double target, AttenuationConfig config) {
        requireConfig(config);
        requireNonNegative(target, "target");
        if (target >= config.normalCap()) {
            return OptionalDouble.empty();
        }
        if (target <= config.normalThreshold()) {
            return OptionalDouble.of(target);
        }
        double span = config.normalCap() - config.normalThreshold();
        double damage = config.normalThreshold()
                * (config.normalDecay() - Math.log((config.normalCap() - target) / span))
                / config.normalDecay();
        return Double.isFinite(damage) ? OptionalDouble.of(damage) : OptionalDouble.empty();
    }

    /**
     * Analytically inverts the two-layer EX attenuation curve using {@link AttenuationConfig#DEFAULT}.
     *
     * @return the pre-attenuation damage, or empty when the target is unreachable
     */
    public static OptionalDouble reverseEx(double target) {
        return reverseEx(target, AttenuationConfig.DEFAULT);
    }

    /** Analytically inverts the two-layer EX attenuation curve using the supplied configuration. */
    public static OptionalDouble reverseEx(double target, AttenuationConfig config) {
        requireConfig(config);
        requireNonNegative(target, "target");
        if (target >= config.normalCap()) {
            return OptionalDouble.empty();
        }
        double firstLayer;
        if (target > config.normalThreshold()) {
            OptionalDouble unwrapped = reverseNormal(target, config);
            if (unwrapped.isEmpty()) {
                return OptionalDouble.empty();
            }
            firstLayer = unwrapped.getAsDouble();
        } else {
            firstLayer = target;
        }
        if (firstLayer <= config.exThreshold()) {
            return OptionalDouble.of(firstLayer);
        }
        double damage = config.exThreshold()
                + config.exThreshold() * (Math.exp((firstLayer - config.exThreshold()) / config.exA()) - 1.0)
                        / config.exB();
        return Double.isFinite(damage) ? OptionalDouble.of(damage) : OptionalDouble.empty();
    }

    private static void requireConfig(AttenuationConfig config) {
        if (config == null) {
            throw new IllegalArgumentException("config must not be null");
        }
    }

    private static void requireNonNegative(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be a finite non-negative value: " + value);
        }
    }
}
