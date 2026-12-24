package com.hbr.planner.core.score;

/**
 * Score baseline of one difficulty.
 *
 * @param difficulty  difficulty level
 * @param baseScore   base score
 * @param threshold   damage threshold separating the linear and logarithmic damage score segments
 * @param shieldScore shield score awarded when the shield survives
 */
public record DifficultyScoreEntry(int difficulty, double baseScore, double threshold, double shieldScore) {
}
