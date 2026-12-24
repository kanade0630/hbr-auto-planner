package com.hbr.planner.core.damage;

/**
 * Breakdown of the main skill power computation.
 *
 * @param minPowerLv     level-scaled minimum power
 * @param maxPowerLv     level-scaled maximum power
 * @param delta0         raw attribute difference
 * @param deltaEff       difference after subtracting the skill border
 * @param currentPower   four-segment interpolated power
 * @param orbPower       orb power based on unscaled level-1 values
 * @param overDiffPower  over-difference power
 * @param skillPower     total skill power
 * @param multiplier     final multiplier, clamped to at least 1
 */
public record SkillPowerResult(
        double minPowerLv,
        double maxPowerLv,
        double delta0,
        double deltaEff,
        double currentPower,
        double orbPower,
        double overDiffPower,
        double skillPower,
        double multiplier) {
}
