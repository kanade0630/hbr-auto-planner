package com.hbr.planner.core.stat;

import java.util.List;
import java.util.Objects;

/**
 * The six character white values (力 / 灵 / 体力 / 精神 / 智 / 运).
 */
public record SixStats(double str, double dex, double vit, double spr, double intel, double luck) {

    /** All-zero stats. */
    public static final SixStats ZERO = new SixStats(0.0, 0.0, 0.0, 0.0, 0.0, 0.0);

    public SixStats {
        requireFinite(str, "str");
        requireFinite(dex, "dex");
        requireFinite(vit, "vit");
        requireFinite(spr, "spr");
        requireFinite(intel, "intel");
        requireFinite(luck, "luck");
    }

    /**
     * Component-wise sum.
     */
    public SixStats plus(SixStats other) {
        Objects.requireNonNull(other, "other");
        return new SixStats(str + other.str, dex + other.dex, vit + other.vit, spr + other.spr,
                intel + other.intel, luck + other.luck);
    }

    /**
     * Component-wise sum of the given parts.
     */
    public static SixStats sum(SixStats... parts) {
        Objects.requireNonNull(parts, "parts");
        SixStats total = ZERO;
        for (SixStats part : parts) {
            total = total.plus(Objects.requireNonNull(part, "part"));
        }
        return total;
    }

    /**
     * Component-wise sum of the given parts.
     */
    public static SixStats sum(List<SixStats> parts) {
        Objects.requireNonNull(parts, "parts");
        SixStats total = ZERO;
        for (SixStats part : parts) {
            total = total.plus(Objects.requireNonNull(part, "part"));
        }
        return total;
    }

    /**
     * Derives the six weighted biases of this stat block.
     */
    public BiasStats toBiasStats() {
        return BaseStatCalculator.calculateBiases(this);
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }
}
