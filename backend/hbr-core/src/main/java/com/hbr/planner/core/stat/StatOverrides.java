package com.hbr.planner.core.stat;

/**
 * Front-end overrides replacing individual computed white values.
 *
 * <p>A {@code null} field keeps the computed value.
 */
public record StatOverrides(Double str, Double dex, Double vit, Double spr, Double intel, Double luck, Double dp,
        Double hp) {

    /** No overrides at all. */
    public static final StatOverrides NONE = new StatOverrides(null, null, null, null, null, null, null, null);

    public StatOverrides {
        requireFinite(str, "str");
        requireFinite(dex, "dex");
        requireFinite(vit, "vit");
        requireFinite(spr, "spr");
        requireFinite(intel, "intel");
        requireFinite(luck, "luck");
        requireFinite(dp, "dp");
        requireFinite(hp, "hp");
    }

    /**
     * Convenience constructor without DP / HP overrides.
     */
    public StatOverrides(Double str, Double dex, Double vit, Double spr, Double intel, Double luck) {
        this(str, dex, vit, spr, intel, luck, null, null);
    }

    private static void requireFinite(Double value, String name) {
        if (value != null && !Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " override must be finite: " + value);
        }
    }
}
