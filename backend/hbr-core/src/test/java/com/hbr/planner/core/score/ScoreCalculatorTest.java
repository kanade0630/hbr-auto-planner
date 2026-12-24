package com.hbr.planner.core.score;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

class ScoreCalculatorTest {

    private static final double TOLERANCE = 1e-6;

    private static ScoreInput input(double damage, int targets, double bonusDmg, int difficulty, int turn,
            boolean hasShield, double damageCoeff, double modifier, BattleMode battleMode) {
        return new ScoreInput(damage, targets, bonusDmg, OptionalDouble.empty(), difficulty, turn, hasShield,
                damageCoeff, modifier, battleMode, OptionalDouble.empty(), OptionalDouble.empty());
    }

    private static ReverseScoreInput reverseInput(double targetTotalScore, int difficulty, int turn,
            boolean hasShield, double damageCoeff, double modifier, BattleMode battleMode) {
        return new ReverseScoreInput(targetTotalScore, difficulty, turn, hasShield, damageCoeff, modifier, battleMode,
                OptionalDouble.empty(), OptionalDouble.empty());
    }

    @Test
    void scoreTableMatchesDocumentedEntries() {
        assertEquals(11, ScoreCalculator.SCORE_TABLE.size());
        assertEntry(40, 700_000.0, 13_888_889.0, 150_000.0);
        assertEntry(39, 630_000.0, 25_000_000.0, 145_000.0);
        assertEntry(38, 620_000.0, 25_000_000.0, 140_000.0);
        assertEntry(37, 610_000.0, 25_000_000.0, 135_000.0);
        assertEntry(36, 600_000.0, 25_000_000.0, 130_000.0);
        assertEntry(35, 500_000.0, 20_000_000.0, 120_000.0);
        assertEntry(34, 470_000.0, 20_000_000.0, 116_000.0);
        assertEntry(33, 450_000.0, 20_000_000.0, 112_000.0);
        assertEntry(32, 420_000.0, 20_000_000.0, 108_000.0);
        assertEntry(31, 400_000.0, 20_000_000.0, 104_000.0);
        assertEntry(30, 350_000.0, 13_000_000.0, 100_000.0);
        assertThrows(UnsupportedOperationException.class,
                () -> ScoreCalculator.SCORE_TABLE.put(41, new DifficultyScoreEntry(41, 1.0, 2.0, 3.0)));
    }

    private static void assertEntry(int difficulty, double baseScore, double threshold, double shieldScore) {
        DifficultyScoreEntry entry = ScoreCalculator.getDifficultyEntry(difficulty);

        assertEquals(difficulty, entry.difficulty());
        assertEquals(baseScore, entry.baseScore(), TOLERANCE);
        assertEquals(threshold, entry.threshold(), TOLERANCE);
        assertEquals(shieldScore, entry.shieldScore(), TOLERANCE);
    }

    @Test
    void difficultyOutsideRangeFallsBackToForty() {
        assertEquals(ScoreCalculator.getDifficultyEntry(40), ScoreCalculator.getDifficultyEntry(41));
        assertEquals(ScoreCalculator.getDifficultyEntry(40), ScoreCalculator.getDifficultyEntry(29));
        assertEquals(ScoreCalculator.getDifficultyEntry(40), ScoreCalculator.getDifficultyEntry(0));
        assertEquals(ScoreCalculator.getDifficultyEntry(40), ScoreCalculator.getDifficultyEntry(-5));
        assertEquals(ScoreCalculator.getDifficultyEntry(40), ScoreCalculator.getDifficultyEntry(1_000));
    }

    @Test
    void normalTurnCoefficientsFollowTable() {
        assertEquals(1.30, ScoreCalculator.getNormalTurnCoeff(1), TOLERANCE);
        assertEquals(1.29, ScoreCalculator.getNormalTurnCoeff(2), TOLERANCE);
        assertEquals(1.28, ScoreCalculator.getNormalTurnCoeff(3), TOLERANCE);
        assertEquals(1.27, ScoreCalculator.getNormalTurnCoeff(4), TOLERANCE);
        assertEquals(1.26, ScoreCalculator.getNormalTurnCoeff(5), TOLERANCE);
        assertEquals(1.24, ScoreCalculator.getNormalTurnCoeff(6), TOLERANCE, "5 -> 6 drops by 0.02");
        assertEquals(1.23, ScoreCalculator.getNormalTurnCoeff(7), TOLERANCE);
        assertEquals(1.22, ScoreCalculator.getNormalTurnCoeff(8), TOLERANCE);
        assertEquals(1.20, ScoreCalculator.getNormalTurnCoeff(10), TOLERANCE);
        assertEquals(1.15, ScoreCalculator.getNormalTurnCoeff(15), TOLERANCE);
        assertEquals(1.06, ScoreCalculator.getNormalTurnCoeff(24), TOLERANCE);
        assertEquals(1.0, ScoreCalculator.getNormalTurnCoeff(25), TOLERANCE);
        assertEquals(1.0, ScoreCalculator.getNormalTurnCoeff(99), TOLERANCE);
        assertEquals(1.0, ScoreCalculator.getNormalTurnCoeff(0), TOLERANCE);
        assertEquals(1.0, ScoreCalculator.getNormalTurnCoeff(-3), TOLERANCE);
    }

    @Test
    void exTurnCoefficientsFollowPiecewiseFormula() {
        assertEquals(2.0, ScoreCalculator.getExTurnCoeff(-1), TOLERANCE);
        assertEquals(2.0, ScoreCalculator.getExTurnCoeff(0), TOLERANCE);
        assertEquals(2.0, ScoreCalculator.getExTurnCoeff(1), TOLERANCE);
        assertEquals(2.0, ScoreCalculator.getExTurnCoeff(5), TOLERANCE);
        assertEquals(1.99, ScoreCalculator.getExTurnCoeff(6), TOLERANCE);
        assertEquals(1.98, ScoreCalculator.getExTurnCoeff(7), TOLERANCE);
        assertEquals(1.95, ScoreCalculator.getExTurnCoeff(10), TOLERANCE);
        assertEquals(1.92, ScoreCalculator.getExTurnCoeff(11), TOLERANCE);
        assertEquals(1.65, ScoreCalculator.getExTurnCoeff(20), TOLERANCE);
        assertEquals(1.35, ScoreCalculator.getExTurnCoeff(30), TOLERANCE);
        assertEquals(1.0, ScoreCalculator.getExTurnCoeff(31), TOLERANCE);
        assertEquals(1.0, ScoreCalculator.getExTurnCoeff(40), TOLERANCE);
    }

    @Test
    void getTurnCoeffDispatchesOnBattleMode() {
        assertEquals(ScoreCalculator.getNormalTurnCoeff(3), ScoreCalculator.getTurnCoeff(3, BattleMode.NORMAL),
                TOLERANCE);
        assertEquals(ScoreCalculator.getExTurnCoeff(3), ScoreCalculator.getTurnCoeff(3, BattleMode.EX), TOLERANCE);
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.getTurnCoeff(3, null));
    }

    @Test
    void linearSegmentBelowThreshold() {
        ScoreResult result =
                ScoreCalculator.calcScore(input(1_000_000.0, 1, 0.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL));

        assertEquals(1_000_000.0, result.totalDmg(), TOLERANCE);
        assertEquals(700_000.0, result.baseScore(), TOLERANCE);
        assertEquals(1_000_000.0, result.damageScore(), TOLERANCE);
        assertEquals(150_000.0, result.shieldScore(), TOLERANCE);
        assertEquals(1.30, result.turnCoeff(), TOLERANCE);
        assertEquals(1.0, result.modifier(), TOLERANCE);
        assertEquals(2_405_000.0, result.totalScore(), TOLERANCE);
    }

    @Test
    void logarithmicSegmentAtAndAboveThreshold() {
        ScoreResult result =
                ScoreCalculator.calcScore(input(20_000_000.0, 1, 0.0, 40, 5, true, 1.0, 1.0, BattleMode.NORMAL));

        assertEquals(20_000_000.0, result.totalDmg(), TOLERANCE);
        assertEquals(18_953_376.61812575, result.damageScore(), 1e-6);
        assertEquals(1.26, result.turnCoeff(), TOLERANCE);
        assertEquals(24_952_254.538838446, result.totalScore(), 1e-6);
    }

    @Test
    void thresholdBoundaryUsesLinearSegment() {
        ScoreResult below =
                ScoreCalculator.calcScore(input(13_888_888.0, 1, 0.0, 40, 1, false, 1.0, 1.0, BattleMode.NORMAL));
        ScoreResult at =
                ScoreCalculator.calcScore(input(13_888_889.0, 1, 0.0, 40, 1, false, 1.0, 1.0, BattleMode.NORMAL));

        assertEquals(13_888_888.0, below.damageScore(), TOLERANCE);
        assertEquals(13_888_889.0, at.damageScore(), TOLERANCE, "at the threshold the log branch collapses to the threshold");
    }

    @Test
    void targetsAndBonusDmgAreApplied() {
        ScoreResult result = ScoreCalculator.calcScore(
                input(3_000_000.0, 3, 100_000.0, 35, 10, false, 2.0, 1.5, BattleMode.NORMAL));

        assertEquals(9_100_000.0, result.totalDmg(), TOLERANCE);
        assertEquals(500_000.0, result.baseScore(), TOLERANCE);
        assertEquals(18_200_000.0, result.damageScore(), TOLERANCE);
        assertEquals(0.0, result.shieldScore(), TOLERANCE);
        assertEquals(1.20, result.turnCoeff(), TOLERANCE);
        assertEquals(1.5, result.modifier(), TOLERANCE);
        assertEquals(33_660_000.0, result.totalScore(), TOLERANCE);
    }

    @Test
    void nonPositiveTargetsFallBackToOne() {
        ScoreResult zeroTargets =
                ScoreCalculator.calcScore(input(500_000.0, 0, 0.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL));
        ScoreResult negativeTargets =
                ScoreCalculator.calcScore(input(500_000.0, -4, 0.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL));

        assertEquals(500_000.0, zeroTargets.totalDmg(), TOLERANCE);
        assertEquals(1_755_000.0, zeroTargets.totalScore(), TOLERANCE);
        assertEquals(500_000.0, negativeTargets.totalDmg(), TOLERANCE);
        assertEquals(1_755_000.0, negativeTargets.totalScore(), TOLERANCE);
    }

    @Test
    void difficultyFallbackIsUsedForScoring() {
        ScoreResult result =
                ScoreCalculator.calcScore(input(100_000.0, 1, 0.0, 99, 1, true, 1.0, 1.0, BattleMode.NORMAL));

        assertEquals(700_000.0, result.baseScore(), TOLERANCE);
        assertEquals(150_000.0, result.shieldScore(), TOLERANCE);
        assertEquals(1_235_000.0, result.totalScore(), TOLERANCE);
    }

    @Test
    void exModeDividesDamageScoreAndDropsShield() {
        ScoreResult result =
                ScoreCalculator.calcScore(input(2_000_000_000.0, 1, 0.0, 40, 3, true, 1.0, 3.0, BattleMode.EX));

        assertEquals(2_000_000_000.0, result.totalDmg(), TOLERANCE);
        assertEquals(100_000.0, result.baseScore(), TOLERANCE, "EX mode uses a flat 100000 base score");
        assertEquals(8_291.407415742371, result.damageScore(), 1e-6);
        assertEquals(0.0, result.shieldScore(), TOLERANCE, "EX mode never awards shield score");
        assertEquals(2.0, result.turnCoeff(), TOLERANCE);
        assertEquals(649_748.4444944542, result.totalScore(), 1e-6);
    }

    @Test
    void exModeBeyondTurnThirtyUsesFlatCoefficient() {
        ScoreResult result =
                ScoreCalculator.calcScore(input(100_000_000_000.0, 1, 0.0, 40, 31, false, 1.0, 1.0, BattleMode.EX));

        assertEquals(13_724.772744526166, result.damageScore(), 1e-6);
        assertEquals(1.0, result.turnCoeff(), TOLERANCE);
        assertEquals(113_724.77274452617, result.totalScore(), 1e-6);
    }

    @Test
    void baseScoreOverrideWins() {
        ScoreInput input = new ScoreInput(5_000_000.0, 1, 0.0, OptionalDouble.empty(), 33, 8, true, 1.0, 1.0,
                BattleMode.NORMAL, OptionalDouble.of(250_000.0), OptionalDouble.of(1_000_000.0));

        ScoreResult result = ScoreCalculator.calcScore(input);

        assertEquals(250_000.0, result.baseScore(), TOLERANCE);
        assertEquals(2_609_437.9124341, result.damageScore(), 1e-6);
        assertEquals(112_000.0, result.shieldScore(), TOLERANCE);
        assertEquals(1.22, result.turnCoeff(), TOLERANCE);
        assertEquals(3_625_154.2531696022, result.totalScore(), 1e-6);
    }

    @Test
    void baseScoreOverrideAlsoAppliesToExMode() {
        ScoreInput input = new ScoreInput(1_000_000.0, 1, 0.0, OptionalDouble.empty(), 40, 1, false, 1.0, 1.0,
                BattleMode.EX, OptionalDouble.of(5_000.0), OptionalDouble.empty());

        ScoreResult result = ScoreCalculator.calcScore(input);

        assertEquals(5_000.0, result.baseScore(), TOLERANCE);
        assertEquals(100.0, result.damageScore(), TOLERANCE);
        assertEquals(10_200.0, result.totalScore(), TOLERANCE);
    }

    @Test
    void damageValueOverrideReplacesComputedTotal() {
        ScoreInput input = new ScoreInput(1_000_000.0, 2, 50_000.0, OptionalDouble.of(123_456_789.0), 40, 2, true, 1.0,
                1.0, BattleMode.NORMAL, OptionalDouble.empty(), OptionalDouble.empty());

        ScoreResult result = ScoreCalculator.calcScore(input);

        assertEquals(123_456_789.0, result.totalDmg(), TOLERANCE);
        assertEquals(44_233_362.02383442, result.damageScore(), 1e-6);
        assertEquals(1.29, result.turnCoeff(), TOLERANCE);
        assertEquals(58_157_537.010746405, result.totalScore(), 1e-6);
    }

    @Test
    void calcScoreRejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.calcScore(null));
        assertThrows(IllegalArgumentException.class,
                () -> ScoreCalculator.calcScore(input(Double.NaN, 1, 0.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class,
                () -> ScoreCalculator.calcScore(input(1.0, 1, Double.NaN, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class,
                () -> ScoreCalculator.calcScore(input(1.0, 1, 0.0, 40, 1, true, Double.NaN, 1.0, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.calcScore(
                input(1.0, 1, 0.0, 40, 1, true, 1.0, Double.POSITIVE_INFINITY, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class,
                () -> ScoreCalculator.calcScore(input(-1.0, 1, 0.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.calcScore(
                new ScoreInput(1.0, 1, 0.0, OptionalDouble.of(-1.0), 40, 1, true, 1.0, 1.0, BattleMode.NORMAL,
                        OptionalDouble.empty(), OptionalDouble.empty())));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.calcScore(
                new ScoreInput(1.0, 1, 0.0, OptionalDouble.empty(), 40, 1, true, 1.0, 1.0, BattleMode.NORMAL,
                        OptionalDouble.of(Double.NaN), OptionalDouble.empty())));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.calcScore(
                new ScoreInput(1.0, 1, 0.0, OptionalDouble.empty(), 40, 1, true, 1.0, 1.0, BattleMode.NORMAL,
                        OptionalDouble.empty(), OptionalDouble.of(0.0))));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.calcScore(
                new ScoreInput(1.0, 1, 0.0, OptionalDouble.empty(), 40, 1, true, 1.0, 1.0, BattleMode.NORMAL,
                        OptionalDouble.empty(), OptionalDouble.of(Double.NaN))));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.calcScore(
                new ScoreInput(1.0, 1, 0.0, OptionalDouble.empty(), 40, 1, true, 1.0, 1.0, null,
                        OptionalDouble.empty(), OptionalDouble.empty())));
    }

    @Test
    void reverseScoreLinearSegment() {
        OptionalDouble result =
                ScoreCalculator.reverseCalcScore(reverseInput(2_405_000.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL));

        assertTrue(result.isPresent());
        assertEquals(1_000_000.0, result.orElseThrow(), TOLERANCE);
    }

    @Test
    void reverseScoreLogarithmicSegment() {
        OptionalDouble result =
                ScoreCalculator.reverseCalcScore(reverseInput(100_000_000.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL));

        assertTrue(result.isPresent());
        assertEquals(1_222_130_177.8902395, result.orElseThrow(), 1e-3);
    }

    @Test
    void reverseScoreReturnsZeroWhenBaseCoversTarget() {
        OptionalDouble result =
                ScoreCalculator.reverseCalcScore(reverseInput(100_000.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL));

        assertTrue(result.isPresent());
        assertEquals(0.0, result.orElseThrow(), 0.0);
    }

    @Test
    void reverseScoreDropsShieldScoreWhenShieldIsBroken() {
        OptionalDouble result =
                ScoreCalculator.reverseCalcScore(reverseInput(2_405_000.0, 40, 1, false, 1.0, 1.0, BattleMode.NORMAL));

        assertTrue(result.isPresent());
        assertEquals(1_150_000.0, result.orElseThrow(), TOLERANCE);

        ScoreResult forward =
                ScoreCalculator.calcScore(input(1_150_000.0, 1, 0.0, 40, 1, false, 1.0, 1.0, BattleMode.NORMAL));
        assertEquals(0.0, forward.shieldScore(), TOLERANCE);
        assertEquals(2_405_000.0, forward.totalScore(), TOLERANCE);
    }

    @Test
    void reverseScoreInExMode() {
        OptionalDouble result =
                ScoreCalculator.reverseCalcScore(reverseInput(5_000_000.0, 40, 3, true, 1.0, 3.0, BattleMode.EX));

        assertTrue(result.isPresent());
        assertEquals(1.0371883633588884e236, result.orElseThrow(), 1e220);
    }

    @Test
    void reverseScoreIsEmptyWhenResultOverflows() {
        assertTrue(ScoreCalculator
                .reverseCalcScore(reverseInput(1e300, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL))
                .isEmpty());
    }

    @Test
    void reverseScoreRoundTripsThroughCalcScore() {
        double[] targets = {2_405_000.0, 2_500_000.0, 50_000_000.0, 100_000_000.0, 1_000_000_000.0};
        for (double target : targets) {
            double damage = ScoreCalculator
                    .reverseCalcScore(reverseInput(target, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL))
                    .orElseThrow();
            ScoreResult forward =
                    ScoreCalculator.calcScore(input(damage, 1, 0.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL));
            assertEquals(target, forward.totalScore(), Math.max(1e-6, Math.abs(target) * 1e-12),
                    "round trip for target " + target);
        }
    }

    @Test
    void reverseScoreRoundTripsInExMode() {
        double[] targets = {2_000_000.0, 5_000_000.0};
        for (double target : targets) {
            double damage = ScoreCalculator
                    .reverseCalcScore(reverseInput(target, 40, 3, true, 1.0, 3.0, BattleMode.EX))
                    .orElseThrow();
            ScoreResult forward =
                    ScoreCalculator.calcScore(input(damage, 1, 0.0, 40, 3, true, 1.0, 3.0, BattleMode.EX));
            assertEquals(target, forward.totalScore(), Math.max(1e-6, Math.abs(target) * 1e-12),
                    "EX round trip for target " + target);
        }
    }

    @Test
    void reverseScoreHonoursOverrides() {
        ReverseScoreInput input = new ReverseScoreInput(3_625_154.2531696022, 33, 8, true, 1.0, 1.0,
                BattleMode.NORMAL, OptionalDouble.of(250_000.0), OptionalDouble.of(1_000_000.0));

        OptionalDouble result = ScoreCalculator.reverseCalcScore(input);

        assertTrue(result.isPresent());
        assertEquals(5_000_000.0, result.orElseThrow(), 1e-3);
    }

    @Test
    void reverseScoreRejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.reverseCalcScore(null));
        assertThrows(IllegalArgumentException.class,
                () -> ScoreCalculator.reverseCalcScore(reverseInput(Double.NaN, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator
                .reverseCalcScore(reverseInput(1.0, 40, 1, true, 0.0, 1.0, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator
                .reverseCalcScore(reverseInput(1.0, 40, 1, true, -1.0, 1.0, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator
                .reverseCalcScore(reverseInput(1.0, 40, 1, true, Double.NaN, 1.0, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator
                .reverseCalcScore(reverseInput(1.0, 40, 1, true, 1.0, 0.0, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator
                .reverseCalcScore(reverseInput(1.0, 40, 1, true, 1.0, Double.NaN, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator
                .reverseCalcScore(reverseInput(-1.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL)));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.reverseCalcScore(new ReverseScoreInput(
                1.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL, OptionalDouble.of(Double.NaN),
                OptionalDouble.empty())));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.reverseCalcScore(new ReverseScoreInput(
                1.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL, OptionalDouble.empty(), OptionalDouble.of(0.0))));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.reverseCalcScore(new ReverseScoreInput(
                1.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL, OptionalDouble.empty(), OptionalDouble.of(Double.NaN))));
        assertThrows(IllegalArgumentException.class, () -> ScoreCalculator.reverseCalcScore(new ReverseScoreInput(
                1.0, 40, 1, true, 1.0, 1.0, null, OptionalDouble.empty(), OptionalDouble.empty())));
    }

    @Test
    void scoreDtosAreValueObjects() {
        DifficultyScoreEntry entry = new DifficultyScoreEntry(40, 700_000.0, 13_888_889.0, 150_000.0);
        ScoreInput scoreInput = input(1.0, 1, 0.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL);
        ScoreResult result = new ScoreResult(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0);
        ReverseScoreInput reverse = reverseInput(1.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL);

        assertEquals(entry, new DifficultyScoreEntry(40, 700_000.0, 13_888_889.0, 150_000.0));
        assertEquals(entry.hashCode(), new DifficultyScoreEntry(40, 700_000.0, 13_888_889.0, 150_000.0).hashCode());
        assertEquals(40, entry.difficulty());
        assertTrue(entry.toString().contains("difficulty=40"));

        assertEquals(scoreInput, input(1.0, 1, 0.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL));
        assertEquals(scoreInput.hashCode(),
                input(1.0, 1, 0.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL).hashCode());
        assertFalse(scoreInput.damageValueOverride().isPresent());
        assertFalse(scoreInput.baseScoreOverride().isPresent());
        assertFalse(scoreInput.thresholdOverride().isPresent());

        assertEquals(result, new ScoreResult(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0));
        assertEquals(result.hashCode(), new ScoreResult(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0).hashCode());
        assertEquals(7.0, result.totalScore(), TOLERANCE);

        assertEquals(reverse, reverseInput(1.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL));
        assertEquals(reverse.hashCode(),
                reverseInput(1.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL).hashCode());
        assertFalse(reverse.baseScoreOverride().isPresent());
        assertFalse(reverse.thresholdOverride().isPresent());
    }

    @Test
    void nullOptionalsAreNormalizedToEmpty() {
        ScoreInput scoreInput = new ScoreInput(1_000_000.0, 1, 0.0, null, 40, 1, true, 1.0, 1.0,
                BattleMode.NORMAL, null, null);
        ReverseScoreInput reverse = new ReverseScoreInput(1.0, 40, 1, true, 1.0, 1.0, BattleMode.NORMAL, null, null);

        assertFalse(scoreInput.damageValueOverride().isPresent());
        assertFalse(scoreInput.baseScoreOverride().isPresent());
        assertFalse(scoreInput.thresholdOverride().isPresent());
        assertFalse(reverse.baseScoreOverride().isPresent());
        assertFalse(reverse.thresholdOverride().isPresent());

        ScoreResult result = ScoreCalculator.calcScore(scoreInput);

        assertEquals(1_000_000.0, result.totalDmg(), TOLERANCE);
        assertEquals(700_000.0, result.baseScore(), TOLERANCE);
        assertEquals(13_888_889.0, ScoreCalculator.getDifficultyEntry(40).threshold(), TOLERANCE);
        assertTrue(ScoreCalculator.reverseCalcScore(reverse).isPresent());
    }
}
