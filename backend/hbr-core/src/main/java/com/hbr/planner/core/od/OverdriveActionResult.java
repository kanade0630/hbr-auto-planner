package com.hbr.planner.core.od;

/**
 * Output of a single OverDrive action.
 *
 * @param earringBonusPercent interpolated earring bonus {@code e}, in percent points
 * @param odRiseMultiplier    effective OD rise coefficient {@code J}
 * @param fixedOdPartPercent  fixed charge term {@code part1}, in percent points
 * @param j25                 per-hit base charge {@code j25}, in percent points
 * @param singleHitOdPercent  per-hit charge after the enemy OD rate, in percent points
 * @param hitOdPartPercent    hit charge term {@code part2}, in percent points
 * @param totalOdPercent      total OD gain, in percent points
 * @param odFraction          total OD gain as a fraction of a full gauge
 * @param equivalentHits      total OD gain expressed in hits
 */
public record OverdriveActionResult(
        double earringBonusPercent,
        double odRiseMultiplier,
        double fixedOdPartPercent,
        double j25,
        double singleHitOdPercent,
        double hitOdPartPercent,
        double totalOdPercent,
        double odFraction,
        double equivalentHits) {
}
