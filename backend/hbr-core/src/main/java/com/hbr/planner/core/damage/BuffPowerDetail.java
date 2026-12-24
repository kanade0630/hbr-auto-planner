package com.hbr.planner.core.damage;

/**
 * Breakdown of one active attack-buff row.
 *
 * @param basePower        base power before the row multiplier
 * @param orbPower         orb power before the row multiplier
 * @param overDiffPower    over-difference power before the row multiplier
 * @param multiplierFactor row multiplier {@code (passive or 1) * layers}
 * @param finalPower       {@code (basePower + orbPower + overDiffPower) * multiplierFactor}
 */
public record BuffPowerDetail(
        double basePower,
        double orbPower,
        double overDiffPower,
        double multiplierFactor,
        double finalPower) {
}
