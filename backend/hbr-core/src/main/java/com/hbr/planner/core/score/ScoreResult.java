package com.hbr.planner.core.score;

/**
 * Breakdown of a score estimation.
 *
 * @param totalDmg    damage that participates in the score
 * @param baseScore   base score
 * @param damageScore damage score (already divided by 10000 in EX mode)
 * @param shieldScore shield score
 * @param turnCoeff   turn coefficient
 * @param modifier    score modifier
 * @param totalScore  {@code (baseScore + damageScore + shieldScore) * turnCoeff * modifier}
 */
public record ScoreResult(
        double totalDmg,
        double baseScore,
        double damageScore,
        double shieldScore,
        double turnCoeff,
        double modifier,
        double totalScore) {
}
