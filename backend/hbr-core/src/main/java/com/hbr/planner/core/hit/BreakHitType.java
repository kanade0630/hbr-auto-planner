package com.hbr.planner.core.hit;

/**
 * Type of a single hit inside a skill.
 */
public enum BreakHitType {
    /** Original body hit; its damage share comes from the per-hit distribution. */
    BODY(Double.NaN),
    /** Super chain hit, {@code 50%} damage multiplier. */
    SUPER_CHAIN(0.50),
    /** Big chain hit, {@code 25%} damage multiplier. */
    BIG_CHAIN(0.25),
    /** Mid chain hit, {@code 12%} damage multiplier. */
    MID_CHAIN(0.12),
    /** Small chain hit, {@code 6%} damage multiplier. */
    SMALL_CHAIN(0.06);

    private final double chainMultiplier;

    BreakHitType(double chainMultiplier) {
        this.chainMultiplier = chainMultiplier;
    }

    /** {@code true} for every chain tier, {@code false} for {@link #BODY}. */
    public boolean isChain() {
        return this != BODY;
    }

    /**
     * Damage multiplier of the chain tier.
     *
     * @return the fixed chain multiplier, or {@link Double#NaN} for {@link #BODY} (which has no fixed
     *         multiplier because its share is taken from the per-hit distribution)
     */
    public double chainMultiplier() {
        return chainMultiplier;
    }
}
