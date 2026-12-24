package com.hbr.planner.core.score;

import com.hbr.planner.model.BattleMode;
import java.util.OptionalDouble;

/**
 * Input of the reverse score calculation.
 *
 * @param targetTotalScore  total score to reach
 * @param difficulty        difficulty level, falls back to 40 when outside 30..40
 * @param turn              turn count driving the turn coefficient
 * @param hasShield         whether the shield score is awarded (normal mode only)
 * @param damageCoeff       damage score coefficient, must be positive
 * @param modifier          score modifier, must be positive
 * @param battleMode        battle mode
 * @param baseScoreOverride replaces the table / EX base score when present
 * @param thresholdOverride replaces the table threshold when present
 */
public record ReverseScoreInput(
        double targetTotalScore,
        int difficulty,
        int turn,
        boolean hasShield,
        double damageCoeff,
        double modifier,
        BattleMode battleMode,
        OptionalDouble baseScoreOverride,
        OptionalDouble thresholdOverride) {

    public ReverseScoreInput {
        baseScoreOverride = baseScoreOverride == null ? OptionalDouble.empty() : baseScoreOverride;
        thresholdOverride = thresholdOverride == null ? OptionalDouble.empty() : thresholdOverride;
    }
}
