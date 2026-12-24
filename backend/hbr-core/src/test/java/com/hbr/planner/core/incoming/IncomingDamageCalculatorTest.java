package com.hbr.planner.core.incoming;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class IncomingDamageCalculatorTest {

    private static final double TOLERANCE = 1e-6;

    private static IncomingDamageRequest request(double vit, double spr, DefenseBiasType biasType,
            double enemyBorder, double enemyPerc, double skillMin, double skillMax, double skillDiff, boolean mark,
            boolean necklace, double passiveDefPercent) {
        return new IncomingDamageRequest(vit, spr, biasType, enemyBorder, enemyPerc, skillMin, skillMax, skillDiff,
                mark, necklace, passiveDefPercent);
    }

    // ------------------------------------------------------------------
    // Worked example (受击伤害计算逻辑.md Section 6)
    // ------------------------------------------------------------------

    @Test
    void matchesDocumentedWorkedExample() {
        IncomingDamageRequest request = request(430.0, 370.0, DefenseBiasType.HP, 460.0, 1.2, 1000.0, 2000.0, 100.0,
                true, true, 20.0);
        IncomingDamageResult result = IncomingDamageCalculator.calculate(request);
        assertEquals(410.0, result.biasValue(), TOLERANCE);
        assertEquals(50.0, result.delta(), TOLERANCE);
        assertEquals(1500.0, result.skillPower(), TOLERANCE);
        assertEquals(1800.0, result.preTaxDmg(), TOLERANCE);
        assertEquals(0.648, result.defMultiplier(), TOLERANCE);
        assertEquals(1166.4, result.avgDmg(), TOLERANCE);
        assertEquals(1049.76, result.minDmg(), TOLERANCE);
        assertEquals(1283.04, result.maxDmg(), TOLERANCE);
    }

    // ------------------------------------------------------------------
    // Bias
    // ------------------------------------------------------------------

    @Test
    void biasTypesUseTheirOwnWeighting() {
        assertEquals(410.0, DefenseBiasType.HP.computeBias(430.0, 370.0), TOLERANCE);
        assertEquals((430.0 + 2.0 * 370.0) / 3.0, DefenseBiasType.DP.computeBias(430.0, 370.0), TOLERANCE);
        assertEquals(390.0, DefenseBiasType.DP.computeBias(430.0, 370.0), TOLERANCE);
    }

    @Test
    void dpBiasFeedsIntoTheRestOfThePipeline() {
        IncomingDamageRequest request = request(430.0, 370.0, DefenseBiasType.DP, 460.0, 1.2, 1000.0, 2000.0, 100.0,
                true, true, 20.0);
        IncomingDamageResult result = IncomingDamageCalculator.calculate(request);
        assertEquals(390.0, result.biasValue(), TOLERANCE);
        assertEquals(70.0, result.delta(), TOLERANCE);
        assertEquals(1700.0, result.skillPower(), TOLERANCE);
    }

    // ------------------------------------------------------------------
    // skillPower segments
    // ------------------------------------------------------------------

    private static double skillPowerFor(double delta) {
        // vit / spr chosen so that biasValue == 0 and delta == enemyBorder.
        return IncomingDamageCalculator
                .calculate(request(0.0, 0.0, DefenseBiasType.HP, delta, 1.0, 1000.0, 2000.0, 100.0, false, false, 0.0))
                .skillPower();
    }

    @Test
    void skillPowerCoversAllFourSegments() {
        assertEquals(2000.0, skillPowerFor(150.0), TOLERANCE);
        assertEquals(2000.0, skillPowerFor(100.0), TOLERANCE);
        assertEquals(1500.0, skillPowerFor(50.0), TOLERANCE);
        assertEquals(1000.0, skillPowerFor(0.0), TOLERANCE);
        assertEquals(500.5, skillPowerFor(-50.0), TOLERANCE);
        assertEquals(1.0, skillPowerFor(-100.0), TOLERANCE);
        assertEquals(1.0, skillPowerFor(-150.0), TOLERANCE);
    }

    @Test
    void skillPowerIsContinuousAcrossSegmentBoundaries() {
        assertEquals(skillPowerFor(100.0), skillPowerFor(100.0 - 1e-9), 1e-5);
        assertEquals(skillPowerFor(0.0), skillPowerFor(1e-9), 1e-5);
        assertEquals(skillPowerFor(0.0), skillPowerFor(-1e-9), 1e-5);
        assertEquals(skillPowerFor(-100.0), skillPowerFor(-100.0 + 1e-9), 1e-5);
    }

    @Test
    void skillPowerHandlesZeroSkillDiff() {
        IncomingDamageResult positive = IncomingDamageCalculator.calculate(
                request(0.0, 0.0, DefenseBiasType.HP, 10.0, 1.0, 1000.0, 2000.0, 0.0, false, false, 0.0));
        assertEquals(2000.0, positive.skillPower(), TOLERANCE);
        IncomingDamageResult zero = IncomingDamageCalculator.calculate(
                request(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0, 2000.0, 0.0, false, false, 0.0));
        assertEquals(2000.0, zero.skillPower(), TOLERANCE);
        IncomingDamageResult negative = IncomingDamageCalculator.calculate(
                request(0.0, 0.0, DefenseBiasType.HP, -10.0, 1.0, 1000.0, 2000.0, 0.0, false, false, 0.0));
        assertEquals(1.0, negative.skillPower(), TOLERANCE);
    }

    // ------------------------------------------------------------------
    // Defense multipliers
    // ------------------------------------------------------------------

    @Test
    void defenseMultipliersStackMultiplicatively() {
        assertEquals(1.0, defMultiplier(false, false, 0.0, List.of()), TOLERANCE);
        assertEquals(0.9, defMultiplier(true, false, 0.0, List.of()), TOLERANCE);
        assertEquals(0.9, defMultiplier(false, true, 0.0, List.of()), TOLERANCE);
        assertEquals(0.81, defMultiplier(true, true, 0.0, List.of()), TOLERANCE);
        assertEquals(0.6885, defMultiplier(true, true, 15.0, List.of()), TOLERANCE);
        assertEquals(0.8, defMultiplier(false, false, 20.0, List.of()), TOLERANCE);
        assertEquals(0.64, defMultiplier(false, false, 0.0, List.of(20.0, 20.0)), TOLERANCE);
        assertEquals(0.64, defMultiplier(false, false, 20.0, List.of(20.0)), TOLERANCE);
        assertEquals(0.648, defMultiplier(true, true, 20.0, List.of()), TOLERANCE);
        assertEquals(0.0, defMultiplier(false, false, 100.0, List.of()), TOLERANCE);
    }

    @Test
    void nonPositiveDefensePercentagesAreSkipped() {
        assertEquals(1.0, defMultiplier(false, false, -10.0, List.of()), TOLERANCE);
        assertEquals(1.0, defMultiplier(false, false, 0.0, List.of(-5.0, 0.0)), TOLERANCE);
        assertEquals(0.8, defMultiplier(false, false, 0.0, List.of(-5.0, 20.0, 0.0)), TOLERANCE);
    }

    private static double defMultiplier(boolean mark, boolean necklace, double passiveDefPercent,
            List<Double> extraDefUpPercents) {
        IncomingDamageRequest request = new IncomingDamageRequest(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0,
                2000.0, 100.0, mark, necklace, passiveDefPercent, extraDefUpPercents);
        return IncomingDamageCalculator.calculate(request).defMultiplier();
    }

    @Test
    void requestNormalizesNullExtraDefenseList() {
        IncomingDamageRequest request = new IncomingDamageRequest(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0,
                2000.0, 100.0, false, false, 0.0, null);
        assertEquals(List.of(), request.extraDefUpPercents());
        assertThrows(UnsupportedOperationException.class, () -> request.extraDefUpPercents().add(10.0));
    }

    @Test
    void requestCopiesExtraDefenseListDefensively() {
        List<Double> mutable = new java.util.ArrayList<>(List.of(20.0));
        IncomingDamageRequest request = new IncomingDamageRequest(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0,
                2000.0, 100.0, false, false, 0.0, mutable);
        mutable.set(0, 50.0);
        assertEquals(List.of(20.0), request.extraDefUpPercents());
    }

    @Test
    void convenienceConstructorDefaultsToNoExtraDefense() {
        IncomingDamageRequest request = request(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0, 2000.0, 100.0,
                false, false, 0.0);
        assertEquals(List.of(), request.extraDefUpPercents());
    }

    // ------------------------------------------------------------------
    // Survival helpers
    // ------------------------------------------------------------------

    @Test
    void survivesShieldComparesAgainstAverageOrMaxRoll() {
        IncomingDamageResult result = new IncomingDamageResult(410.0, 50.0, 1500.0, 1800.0, 0.648, 1166.4, 1049.76,
                1283.04);
        assertTrue(result.survivesShield(1166.5, false));
        assertFalse(result.survivesShield(1166.4, false));
        assertFalse(result.survivesShield(1200.0, true));
        assertTrue(result.survivesShield(1283.05, true));
        assertFalse(result.survivesShield(1283.04, true));
        assertTrue(IncomingDamageCalculator.survivesShield(result, 2000.0, true));
        assertFalse(IncomingDamageCalculator.survivesShield(result, 100.0, false));
    }

    @Test
    void survivesFatalUsesCombinedEffectiveHp() {
        IncomingDamageResult result = new IncomingDamageResult(410.0, 50.0, 1500.0, 1800.0, 0.648, 1166.4, 1049.76,
                1283.04);
        assertTrue(result.survivesFatal(500.0, 700.0, false));
        assertFalse(result.survivesFatal(500.0, 666.4, false));
        assertTrue(result.survivesFatal(500.0, 783.05, true));
        assertFalse(result.survivesFatal(500.0, 783.04, true));
        assertFalse(result.survivesFatal(5000.0, 0.0, false));
        assertTrue(IncomingDamageCalculator.survivesFatal(result, 500.0, 700.0, false));
        assertFalse(IncomingDamageCalculator.survivesFatal(result, 0.0, 0.0, true));
    }

    @Test
    void survivalHelpersRejectInvalidResources() {
        IncomingDamageResult result = new IncomingDamageResult(410.0, 50.0, 1500.0, 1800.0, 0.648, 1166.4, 1049.76,
                1283.04);
        assertThrows(IllegalArgumentException.class, () -> result.survivesShield(-1.0, false));
        assertThrows(IllegalArgumentException.class, () -> result.survivesShield(Double.NaN, false));
        assertThrows(IllegalArgumentException.class,
                () -> result.survivesShield(Double.POSITIVE_INFINITY, false));
        assertThrows(IllegalArgumentException.class, () -> result.survivesFatal(-1.0, 100.0, false));
        assertThrows(IllegalArgumentException.class, () -> result.survivesFatal(100.0, -1.0, false));
        assertThrows(IllegalArgumentException.class, () -> result.survivesFatal(100.0, Double.NaN, false));
        assertThrows(IllegalArgumentException.class, () -> IncomingDamageCalculator.survivesShield(null, 1.0, false));
        assertThrows(IllegalArgumentException.class,
                () -> IncomingDamageCalculator.survivesFatal(null, 1.0, 1.0, false));
        assertThrows(IllegalArgumentException.class, () -> IncomingDamageCalculator.calculate(null));
    }

    // ------------------------------------------------------------------
    // Validation
    // ------------------------------------------------------------------

    @Test
    void rejectsNullBiasType() {
        assertThrows(IllegalArgumentException.class, () -> request(0.0, 0.0, null, 0.0, 1.0, 1000.0, 2000.0, 100.0,
                false, false, 0.0));
    }

    @Test
    void rejectsNegativeSkillDiffAndEnemyPerc() {
        assertThrows(IllegalArgumentException.class, () -> request(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0,
                2000.0, -1.0, false, false, 0.0));
        assertThrows(IllegalArgumentException.class, () -> request(0.0, 0.0, DefenseBiasType.HP, 0.0, -0.5, 1000.0,
                2000.0, 100.0, false, false, 0.0));
    }

    @Test
    void rejectsNonFiniteNumericInputs() {
        assertThrows(IllegalArgumentException.class, () -> request(Double.NaN, 0.0, DefenseBiasType.HP, 0.0, 1.0,
                1000.0, 2000.0, 100.0, false, false, 0.0));
        assertThrows(IllegalArgumentException.class, () -> request(0.0, Double.NaN, DefenseBiasType.HP, 0.0, 1.0,
                1000.0, 2000.0, 100.0, false, false, 0.0));
        assertThrows(IllegalArgumentException.class, () -> request(0.0, 0.0, DefenseBiasType.HP, Double.NaN, 1.0,
                1000.0, 2000.0, 100.0, false, false, 0.0));
        assertThrows(IllegalArgumentException.class, () -> request(0.0, 0.0, DefenseBiasType.HP, 0.0, Double.NaN,
                1000.0, 2000.0, 100.0, false, false, 0.0));
        assertThrows(IllegalArgumentException.class, () -> request(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0,
                Double.POSITIVE_INFINITY, 2000.0, 100.0, false, false, 0.0));
        assertThrows(IllegalArgumentException.class, () -> request(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0,
                Double.NEGATIVE_INFINITY, 100.0, false, false, 0.0));
        assertThrows(IllegalArgumentException.class, () -> request(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0,
                2000.0, Double.NaN, false, false, 0.0));
        assertThrows(IllegalArgumentException.class, () -> request(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0,
                2000.0, 100.0, false, false, Double.NaN));
    }

    @Test
    void rejectsDefensePercentagesAboveOneHundred() {
        assertThrows(IllegalArgumentException.class, () -> request(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0,
                2000.0, 100.0, false, false, 100.5));
        assertThrows(IllegalArgumentException.class,
                () -> new IncomingDamageRequest(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0, 2000.0, 100.0,
                        false, false, 0.0, Arrays.asList(120.0)));
    }

    @Test
    void rejectsInvalidExtraDefenseEntries() {
        assertThrows(IllegalArgumentException.class,
                () -> new IncomingDamageRequest(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0, 2000.0, 100.0,
                        false, false, 0.0, Arrays.asList((Double) null)));
        assertThrows(IllegalArgumentException.class,
                () -> new IncomingDamageRequest(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0, 2000.0, 100.0,
                        false, false, 0.0, List.of(Double.NaN)));
        assertThrows(IllegalArgumentException.class,
                () -> new IncomingDamageRequest(0.0, 0.0, DefenseBiasType.HP, 0.0, 1.0, 1000.0, 2000.0, 100.0,
                        false, false, 0.0, List.of(Double.POSITIVE_INFINITY)));
    }

    @Test
    void allowsZeroAndBoundaryDefensePercentages() {
        assertEquals(0.0, defMultiplier(false, false, 100.0, List.of()), TOLERANCE);
        assertEquals(0.0, defMultiplier(false, false, 0.0, List.of(100.0)), TOLERANCE);
        assertEquals(0.0, defMultiplier(true, true, 100.0, List.of(100.0)), TOLERANCE);
    }
}
