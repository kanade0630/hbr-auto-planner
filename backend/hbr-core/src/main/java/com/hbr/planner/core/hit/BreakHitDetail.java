package com.hbr.planner.core.hit;

/**
 * Per-hit detail of the weighted break simulation.
 *
 * @param hitIndex        one-based hit index
 * @param hitType         hit type (body or chain tier)
 * @param multiplier      damage share multiplier of the hit
 * @param drInc           break-rate increment contributed by the hit
 * @param weightedDamage  hit contribution to the weighted break (uses the pre-increment break rate)
 * @param cumDrBefore     accumulated break rate before the hit
 * @param cumDrAfter      accumulated break rate after the hit
 */
public record BreakHitDetail(
        int hitIndex,
        BreakHitType hitType,
        double multiplier,
        double drInc,
        double weightedDamage,
        double cumDrBefore,
        double cumDrAfter) {
}
