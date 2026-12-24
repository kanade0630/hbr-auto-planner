package com.hbr.planner.core.stat;

import java.util.Objects;

/**
 * Optional DP / HP base resources.
 */
public record ResourceStats(double dp, double hp) {

    /** All-zero resources. */
    public static final ResourceStats ZERO = new ResourceStats(0.0, 0.0);

    public ResourceStats {
        if (!Double.isFinite(dp)) {
            throw new IllegalArgumentException("dp must be finite: " + dp);
        }
        if (!Double.isFinite(hp)) {
            throw new IllegalArgumentException("hp must be finite: " + hp);
        }
    }

    /**
     * Component-wise sum.
     */
    public ResourceStats plus(ResourceStats other) {
        Objects.requireNonNull(other, "other");
        return new ResourceStats(dp + other.dp, hp + other.hp);
    }
}
