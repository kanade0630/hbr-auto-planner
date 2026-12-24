package com.hbr.planner.core.hit;

import java.util.List;

/**
 * Output of the weighted break simulation.
 *
 * @param earringBonus         unrounded break earring bonus
 * @param earringBonusRounded  break earring bonus rounded to three decimals (used per hit)
 * @param drMultiplierSummary  {@code 1 + earringBonus + necklace + otherDr}
 * @param drMultiplierPerHit   {@code 1 + earringBonusRounded + necklace + otherDr}
 * @param totalChainMult       summed chain multiplier
 * @param hitDetails           per-hit details in resolution order
 * @param theoreticalDrInc     theoretical DR increment (unrounded earring, uncapped)
 * @param theoreticalBreakInc  theoretical break-rate increment (unrounded earring, uncapped)
 * @param actualFinalDr        break rate after the skill, capped by {@code maxDr} when present
 * @param weightedBreak        summed weighted break
 * @param averageDr            average break rate fed back into the damage calculator
 */
public record WeightedBreakResult(
        double earringBonus,
        double earringBonusRounded,
        double drMultiplierSummary,
        double drMultiplierPerHit,
        double totalChainMult,
        List<BreakHitDetail> hitDetails,
        double theoreticalDrInc,
        double theoreticalBreakInc,
        double actualFinalDr,
        double weightedBreak,
        double averageDr) {

    public WeightedBreakResult {
        hitDetails = HitValidation.copyOfNonNull("hitDetails", hitDetails);
    }
}
