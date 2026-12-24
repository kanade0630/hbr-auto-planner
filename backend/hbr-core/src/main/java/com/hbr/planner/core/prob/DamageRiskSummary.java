package com.hbr.planner.core.prob;

/**
 * Risk summary of a damage roll under the float distribution.
 *
 * @param solverTier             tier used for every evaluation of this summary
 * @param minDamage              damage at {@code up = -0.1}
 * @param maxDamage              damage at {@code up = +0.1}
 * @param expectedDamage         expected damage over the float distribution
 * @param floorUp90              float deviation reached with 90% survival confidence
 * @param floorDamage90          damage at {@code floorUp90}
 * @param floorUp95              float deviation reached with 95% survival confidence
 * @param floorDamage95          damage at {@code floorUp95}
 * @param targetDamage           optional target damage, may be {@code null}
 * @param reachTargetProbability probability of reaching {@code targetDamage}, {@code null} when no target
 */
public record DamageRiskSummary(FloatSolverTier solverTier, double minDamage, double maxDamage,
        double expectedDamage, double floorUp90, double floorDamage90, double floorUp95, double floorDamage95,
        Double targetDamage, Double reachTargetProbability) {
}
