package com.hbr.planner.core.hit;

/**
 * A single hit of a resolved attack.
 *
 * @param hitIndex        one-based hit index
 * @param hitType         hit type (body or chain tier)
 * @param target          pool the hit was resolved against
 * @param ratio           damage ratio of the hit
 * @param breakRateBefore break rate the hit enjoyed (always the pre-increment value)
 * @param breakRateAfter  break rate after the hit settled
 * @param rawDamage       damage of the hit before attenuation
 * @param dpDamage        damage dealt to the DP pool
 * @param hpDamage        damage dealt to the HP pool
 * @param triggeredBreak  {@code true} when this hit depleted the DP pool
 */
public record ResolvedHit(
        int hitIndex,
        BreakHitType hitType,
        HitTarget target,
        double ratio,
        double breakRateBefore,
        double breakRateAfter,
        double rawDamage,
        double dpDamage,
        double hpDamage,
        boolean triggeredBreak) {
}
