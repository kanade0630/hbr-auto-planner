package com.hbr.planner.core.score;

import com.hbr.planner.model.BattleMode;
import java.util.OptionalDouble;

/**
 * Input of the score estimation.
 *
 * @param damage              damage per target
 * @param targets             target count, values below 1 are treated as 1
 * @param bonusDmg            flat bonus damage
 * @param damageValueOverride replaces the computed total damage when present
 * @param difficulty          difficulty level, falls back to 40 when outside 30..40
 * @param turn                turn count driving the turn coefficient
 * @param hasShield           whether the shield score is awarded (normal mode only)
 * @param damageCoeff         damage score coefficient
 * @param modifier            score modifier
 * @param battleMode          battle mode
 * @param baseScoreOverride   replaces the table / EX base score when present
 * @param thresholdOverride   replaces the table threshold when present
 */
public record ScoreInput(
        double damage,
        int targets,
        double bonusDmg,
        OptionalDouble damageValueOverride,
        int difficulty,
        int turn,
        boolean hasShield,
        double damageCoeff,
        double modifier,
        BattleMode battleMode,
        OptionalDouble baseScoreOverride,
        OptionalDouble thresholdOverride) {

    public ScoreInput {
        damageValueOverride = damageValueOverride == null ? OptionalDouble.empty() : damageValueOverride;
        baseScoreOverride = baseScoreOverride == null ? OptionalDouble.empty() : baseScoreOverride;
        thresholdOverride = thresholdOverride == null ? OptionalDouble.empty() : thresholdOverride;
    }
}
