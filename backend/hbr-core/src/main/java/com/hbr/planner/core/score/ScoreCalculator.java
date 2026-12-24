package com.hbr.planner.core.score;

import com.hbr.planner.model.BattleMode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.OptionalDouble;

/**
 * Score estimation and its analytical inverse.
 *
 * <p>Follows section 9 of {@code 伤害计算逻辑.md}: a linear damage score below the difficulty
 * threshold, a logarithmic one above it, plus base and shield scores scaled by the turn coefficient
 * and the modifier.
 */
public final class ScoreCalculator {

    /** Unmodifiable difficulty table for difficulties 30..40. */
    public static final Map<Integer, DifficultyScoreEntry> SCORE_TABLE = buildScoreTable();

    private static final int FALLBACK_DIFFICULTY = 40;

    private static final double EX_BASE_SCORE = 100_000.0;

    private static final double EX_DAMAGE_SCORE_DIVISOR = 10_000.0;

    private static final double[] NORMAL_TURN_COEFF = {
        1.30, 1.29, 1.28, 1.27, 1.26,
        1.24, 1.23, 1.22, 1.21, 1.20, 1.19, 1.18, 1.17, 1.16, 1.15,
        1.14, 1.13, 1.12, 1.11, 1.10, 1.09, 1.08, 1.07, 1.06
    };

    private ScoreCalculator() {
    }

    private static Map<Integer, DifficultyScoreEntry> buildScoreTable() {
        Map<Integer, DifficultyScoreEntry> table = new LinkedHashMap<>();
        table.put(40, new DifficultyScoreEntry(40, 700_000.0, 13_888_889.0, 150_000.0));
        table.put(39, new DifficultyScoreEntry(39, 630_000.0, 25_000_000.0, 145_000.0));
        table.put(38, new DifficultyScoreEntry(38, 620_000.0, 25_000_000.0, 140_000.0));
        table.put(37, new DifficultyScoreEntry(37, 610_000.0, 25_000_000.0, 135_000.0));
        table.put(36, new DifficultyScoreEntry(36, 600_000.0, 25_000_000.0, 130_000.0));
        table.put(35, new DifficultyScoreEntry(35, 500_000.0, 20_000_000.0, 120_000.0));
        table.put(34, new DifficultyScoreEntry(34, 470_000.0, 20_000_000.0, 116_000.0));
        table.put(33, new DifficultyScoreEntry(33, 450_000.0, 20_000_000.0, 112_000.0));
        table.put(32, new DifficultyScoreEntry(32, 420_000.0, 20_000_000.0, 108_000.0));
        table.put(31, new DifficultyScoreEntry(31, 400_000.0, 20_000_000.0, 104_000.0));
        table.put(30, new DifficultyScoreEntry(30, 350_000.0, 13_000_000.0, 100_000.0));
        return Map.copyOf(table);
    }

    /**
     * Returns the score baseline of a difficulty, falling back to difficulty 40 when out of range.
     */
    public static DifficultyScoreEntry getDifficultyEntry(int difficulty) {
        DifficultyScoreEntry entry = SCORE_TABLE.get(difficulty);
        return entry != null ? entry : SCORE_TABLE.get(FALLBACK_DIFFICULTY);
    }

    /** Turn coefficient of the normal mode; unknown turns fall back to {@code 1.0}. */
    public static double getNormalTurnCoeff(int turn) {
        if (turn < 1 || turn > NORMAL_TURN_COEFF.length) {
            return 1.0;
        }
        return NORMAL_TURN_COEFF[turn - 1];
    }

    /** Turn coefficient of the EX scoring mode. */
    public static double getExTurnCoeff(int turn) {
        if (turn <= 5) {
            return 2.0;
        }
        if (turn <= 10) {
            return 2.0 - 0.01 * (turn - 5);
        }
        if (turn <= 30) {
            return 1.95 - 0.03 * (turn - 10);
        }
        return 1.0;
    }

    /**
     * Turn coefficient of the requested battle mode.
     *
     * @throws IllegalArgumentException if {@code mode} is {@code null}
     */
    public static double getTurnCoeff(int turn, BattleMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("mode must not be null");
        }
        return mode == BattleMode.EX ? getExTurnCoeff(turn) : getNormalTurnCoeff(turn);
    }

    /**
     * Estimates the score of a damage result.
     *
     * @throws IllegalArgumentException if the input is {@code null} or any derived value is invalid
     */
    public static ScoreResult calcScore(ScoreInput input) {
        if (input == null) {
            throw new IllegalArgumentException("input must not be null");
        }
        requireFinite(input.damage(), "damage");
        requireFinite(input.bonusDmg(), "bonusDmg");
        requireFinite(input.damageCoeff(), "damageCoeff");
        requireFinite(input.modifier(), "modifier");
        requireOptionalFinite(input.damageValueOverride(), "damageValueOverride");
        requireOptionalFinite(input.baseScoreOverride(), "baseScoreOverride");
        requireOptionalFinite(input.thresholdOverride(), "thresholdOverride");
        BattleMode mode = requireMode(input.battleMode());

        double totalDmg;
        if (input.damageValueOverride().isPresent()) {
            totalDmg = input.damageValueOverride().getAsDouble();
        } else {
            totalDmg = input.damage() * (input.targets() <= 0 ? 1 : input.targets()) + input.bonusDmg();
        }
        requireFinite(totalDmg, "totalDmg");
        if (totalDmg < 0.0) {
            throw new IllegalArgumentException("totalDmg must not be negative: " + totalDmg);
        }

        DifficultyScoreEntry entry = getDifficultyEntry(input.difficulty());
        double threshold = input.thresholdOverride().orElse(entry.threshold());
        requireFinite(threshold, "threshold");
        if (threshold <= 0.0) {
            throw new IllegalArgumentException("threshold must be positive: " + threshold);
        }

        double rawDmgScore = totalDmg < threshold
                ? input.damageCoeff() * totalDmg
                : input.damageCoeff() * (threshold * Math.log(totalDmg / threshold) + threshold);
        boolean ex = mode == BattleMode.EX;
        double damageScore = ex ? rawDmgScore / EX_DAMAGE_SCORE_DIVISOR : rawDmgScore;
        double baseScore = input.baseScoreOverride().orElse(ex ? EX_BASE_SCORE : entry.baseScore());
        double shieldScore = (ex || !input.hasShield()) ? 0.0 : entry.shieldScore();
        double turnCoeff = getTurnCoeff(input.turn(), mode);
        double totalScore = (baseScore + damageScore + shieldScore) * turnCoeff * input.modifier();
        return new ScoreResult(totalDmg, baseScore, damageScore, shieldScore, turnCoeff, input.modifier(), totalScore);
    }

    /**
     * Analytically inverts {@link #calcScore(ScoreInput)} for the damage that reaches a target score.
     *
     * @return the required total damage, or empty when the inversion overflows
     * @throws IllegalArgumentException if the input is {@code null} or any derived value is invalid
     */
    public static OptionalDouble reverseCalcScore(ReverseScoreInput input) {
        if (input == null) {
            throw new IllegalArgumentException("input must not be null");
        }
        requireFinite(input.targetTotalScore(), "targetTotalScore");
        requireFinite(input.damageCoeff(), "damageCoeff");
        requireFinite(input.modifier(), "modifier");
        requireOptionalFinite(input.baseScoreOverride(), "baseScoreOverride");
        requireOptionalFinite(input.thresholdOverride(), "thresholdOverride");
        if (input.targetTotalScore() < 0.0) {
            throw new IllegalArgumentException("targetTotalScore must not be negative: " + input.targetTotalScore());
        }
        if (input.damageCoeff() <= 0.0) {
            throw new IllegalArgumentException("damageCoeff must be positive: " + input.damageCoeff());
        }
        if (input.modifier() <= 0.0) {
            throw new IllegalArgumentException("modifier must be positive: " + input.modifier());
        }
        BattleMode mode = requireMode(input.battleMode());

        DifficultyScoreEntry entry = getDifficultyEntry(input.difficulty());
        double threshold = input.thresholdOverride().orElse(entry.threshold());
        requireFinite(threshold, "threshold");
        if (threshold <= 0.0) {
            throw new IllegalArgumentException("threshold must be positive: " + threshold);
        }
        boolean ex = mode == BattleMode.EX;
        double baseScore = input.baseScoreOverride().orElse(ex ? EX_BASE_SCORE : entry.baseScore());
        double shieldScore = (ex || !input.hasShield()) ? 0.0 : entry.shieldScore();
        double turnCoeff = getTurnCoeff(input.turn(), mode);

        double neededDmgScore = input.targetTotalScore() / (turnCoeff * input.modifier()) - baseScore - shieldScore;
        if (neededDmgScore <= 0.0) {
            return OptionalDouble.of(0.0);
        }
        double neededRaw = ex ? neededDmgScore * EX_DAMAGE_SCORE_DIVISOR : neededDmgScore;
        double thresholdRaw = input.damageCoeff() * threshold;
        if (neededRaw < thresholdRaw) {
            return OptionalDouble.of(neededRaw / input.damageCoeff());
        }
        double totalDmg = threshold * Math.exp(neededRaw / (input.damageCoeff() * threshold) - 1.0);
        return Double.isFinite(totalDmg) ? OptionalDouble.of(totalDmg) : OptionalDouble.empty();
    }

    private static BattleMode requireMode(BattleMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("battleMode must not be null");
        }
        return mode;
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }

    private static void requireOptionalFinite(OptionalDouble value, String name) {
        if (value.isPresent()) {
            requireFinite(value.getAsDouble(), name);
        }
    }
}
