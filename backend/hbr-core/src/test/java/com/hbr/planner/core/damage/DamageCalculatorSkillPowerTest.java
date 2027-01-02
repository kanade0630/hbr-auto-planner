package com.hbr.planner.core.damage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class DamageCalculatorSkillPowerTest {

    private static final double TOLERANCE = 1e-9;

    private static SkillInput skill(double maxPower, int level, double baseDiff, double currentWeighted,
            double whiteBonus, double enemyAttr, boolean isCrit, int orb, double deviation, double token,
            double special) {
        return new SkillInput(maxPower, level, baseDiff, currentWeighted, whiteBonus, enemyAttr, isCrit, orb,
                deviation, token, special);
    }

    @Test
    void spModelMaxPowerDistinguishesSingleAndGroup() {
        assertEquals(750.0, DamageCalculator.spModelMaxPower(0.0, false), TOLERANCE);
        assertEquals(750.0, DamageCalculator.spModelMaxPower(0.0, true), TOLERANCE);
        assertEquals(6_750.0, DamageCalculator.spModelMaxPower(10.0, false), TOLERANCE);
        assertEquals(5_250.0, DamageCalculator.spModelMaxPower(10.0, true), TOLERANCE);
        assertEquals(1_290.0, DamageCalculator.spModelMaxPower(3.0, false), TOLERANCE);
    }

    @Test
    void spModelMaxPowerRejectsInvalidSp() {
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.spModelMaxPower(-1.0, false));
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.spModelMaxPower(Double.NaN, false));
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.spModelMaxPower(Double.POSITIVE_INFINITY, true));
    }

    @Test
    void spModelBaseDiffCeils() {
        assertEquals(105.0, DamageCalculator.spModelBaseDiff(0.0), TOLERANCE);
        assertEquals(135.0, DamageCalculator.spModelBaseDiff(10.0), TOLERANCE);
        assertEquals(137.0, DamageCalculator.spModelBaseDiff(10.5), TOLERANCE);
    }

    @Test
    void spModelBaseDiffRejectsInvalidSp() {
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.spModelBaseDiff(-0.1));
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.spModelBaseDiff(Double.NaN));
    }

    @Test
    void calcDeviationsFollowsBiasFormulas() {
        StatDeviations deviations = DamageCalculator.calcDeviations(300.0, 600.0, 450.0, 750.0);

        assertEquals(400.0, deviations.hpBias(), TOLERANCE);
        assertEquals(500.0, deviations.dpBias(), TOLERANCE);
        assertEquals(550.0, deviations.intBias(), TOLERANCE);
        assertEquals(650.0, deviations.luckBias(), TOLERANCE);
    }

    @Test
    void calcDeviationsRejectsNonFiniteStats() {
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.calcDeviations(Double.NaN, 0.0, 0.0, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.calcDeviations(0.0, Double.POSITIVE_INFINITY, 0.0, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.calcDeviations(0.0, 0.0, Double.NEGATIVE_INFINITY, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.calcDeviations(0.0, 0.0, 0.0, Double.NaN));
    }

    @Test
    void section11SkillPowerMatchesDocumentedValues() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, 550.0, 0.0, 400.0, true, 5, 1.0, 1.0, 1.0));

        assertEquals(10_875.0, result.minPowerLv(), TOLERANCE);
        assertEquals(17_700.0, result.maxPowerLv(), TOLERANCE);
        assertEquals(200.0, result.delta0(), TOLERANCE);
        assertEquals(50.0, result.deltaEff(), TOLERANCE);
        assertEquals(17_700.0, result.currentPower(), TOLERANCE);
        assertEquals(1_350.0, result.orbPower(), TOLERANCE);
        assertEquals(2_212.5, result.overDiffPower(), TOLERANCE);
        assertEquals(21_262.5, result.skillPower(), TOLERANCE);
        assertEquals(21_262.5, result.multiplier(), TOLERANCE);
    }

    @Test
    void levelZeroScalesBelowOne() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 0, 150.0, 550.0, 0.0, 400.0, true, 0, 1.0, 1.0, 1.0));

        assertEquals(7_125.0, result.minPowerLv(), TOLERANCE);
        assertEquals(14_700.0, result.maxPowerLv(), TOLERANCE);
        assertEquals(14_700.0, result.currentPower(), TOLERANCE);
        assertEquals(0.0, result.orbPower(), TOLERANCE);
        assertEquals(1_837.5, result.overDiffPower(), TOLERANCE);
        assertEquals(16_537.5, result.multiplier(), TOLERANCE);
    }

    @Test
    void overDiffSegmentUsesMaxLevelPower() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, 1_000.0, 0.0, 400.0, false, 0, 1.0, 1.0, 1.0));

        assertEquals(600.0, result.delta0(), TOLERANCE);
        assertEquals(450.0, result.deltaEff(), TOLERANCE);
        assertEquals(17_700.0, result.currentPower(), TOLERANCE);
        assertEquals(19_912.5, result.overDiffPower(), TOLERANCE);
        assertEquals(37_612.5, result.skillPower(), TOLERANCE);
    }

    @Test
    void currentPowerInterpolatesInsideBaseDiff() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, 75.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));

        assertEquals(-75.0, result.deltaEff(), TOLERANCE);
        assertEquals(14_287.5, result.currentPower(), TOLERANCE);
        assertEquals(0.0, result.orbPower(), TOLERANCE);
        assertEquals(0.0, result.overDiffPower(), TOLERANCE);
        assertEquals(14_287.5, result.skillPower(), TOLERANCE);
    }

    @Test
    void currentPowerRampsFromZeroOnNegativeDelta() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, -75.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));

        assertEquals(-225.0, result.deltaEff(), TOLERANCE);
        assertEquals(5_437.5, result.currentPower(), TOLERANCE);
        assertEquals(5_437.5, result.skillPower(), TOLERANCE);
    }

    @Test
    void currentPowerIsZeroBelowNegativeBaseDiff() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, -300.0, 0.0, 0.0, false, 5, 1.0, 1.0, 1.0));

        assertEquals(0.0, result.currentPower(), TOLERANCE);
        assertEquals(0.0, result.orbPower(), TOLERANCE);
        assertEquals(0.0, result.overDiffPower(), TOLERANCE);
        assertEquals(0.0, result.skillPower(), TOLERANCE);
        assertEquals(1.0, result.multiplier(), TOLERANCE, "multiplier is clamped to at least 1");
    }

    @Test
    void currentPowerBoundaryAtNegativeBaseDiffIsZero() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, -150.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));

        assertEquals(0.0, result.currentPower(), TOLERANCE);
        assertEquals(1.0, result.multiplier(), TOLERANCE);
    }

    @Test
    void forceMissWhenDeltaBelowNegativeOneThousand() {
        SkillPowerResult boundary =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, -1000.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));
        assertEquals(1.0, boundary.multiplier(), TOLERANCE, "x == -1000 仍保留保底值 1");

        SkillPowerResult miss =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, -1001.0, 0.0, 0.0, false, 5, 1.0, 1.0, 1.0));
        assertEquals(0.0, miss.currentPower(), TOLERANCE);
        assertEquals(0.0, miss.skillPower(), TOLERANCE);
        assertEquals(0.0, miss.multiplier(), TOLERANCE, "x < -1000 应强制 Miss 返回 0");
    }

    @Test
    void currentPowerBoundaryAtZeroDeltaUsesInterpolatedSegment() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, 0.0, 0.0, 0.0, false, 5, 1.0, 1.0, 1.0));

        assertEquals(10_875.0, result.currentPower(), TOLERANCE);
        assertEquals(750.0, result.orbPower(), TOLERANCE);
        assertEquals(11_625.0, result.skillPower(), TOLERANCE);
    }

    @Test
    void currentPowerBoundaryAtBaseDiffReachesMax() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, 150.0, 0.0, 0.0, false, 5, 1.0, 1.0, 1.0));

        assertEquals(0.0, result.deltaEff(), TOLERANCE);
        assertEquals(17_700.0, result.currentPower(), TOLERANCE);
        assertEquals(1_200.0, result.orbPower(), TOLERANCE);
        assertEquals(0.0, result.overDiffPower(), TOLERANCE, "over-diff power needs a strictly positive deltaEff");
        assertEquals(18_900.0, result.skillPower(), TOLERANCE);
    }

    @Test
    void orbPowerSaturatesWhenDeltaEffReachesOrbThreshold() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, 300.0, 0.0, 0.0, false, 5, 1.0, 1.0, 1.0));

        assertEquals(150.0, result.deltaEff(), TOLERANCE);
        assertEquals(1_500.0, result.orbPower(), TOLERANCE);
        assertEquals(6_637.5, result.overDiffPower(), TOLERANCE);
        assertEquals(25_837.5, result.skillPower(), TOLERANCE);
    }

    @Test
    void orbPowerBoundaryAtOrbThresholdUsesSaturatedSegment() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, 250.0, 0.0, 0.0, false, 5, 1.0, 1.0, 1.0));

        assertEquals(100.0, result.deltaEff(), TOLERANCE);
        assertEquals(1_500.0, result.orbPower(), TOLERANCE);
        assertEquals(4_425.0, result.overDiffPower(), TOLERANCE);
        assertEquals(23_625.0, result.skillPower(), TOLERANCE);
    }

    @Test
    void orbPowerRampsOnNegativeDelta() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, -100.0, 0.0, 0.0, false, 5, 1.0, 1.0, 1.0));

        assertEquals(3_625.0, result.currentPower(), TOLERANCE);
        assertEquals(450.0, result.orbPower(), TOLERANCE);
        assertEquals(4_075.0, result.skillPower(), TOLERANCE);
    }

    @Test
    void orbPowerIsZeroBelowNegativeOrbSpan() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, -250.0, 0.0, 0.0, false, 5, 1.0, 1.0, 1.0));

        assertEquals(0.0, result.currentPower(), TOLERANCE);
        assertEquals(0.0, result.orbPower(), TOLERANCE);
        assertEquals(1.0, result.multiplier(), TOLERANCE);
    }

    @Test
    void orbPowerIsZeroWithoutOrb() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, 300.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));

        assertEquals(0.0, result.orbPower(), TOLERANCE);
    }

    @Test
    void zeroBaseDiffSkipsInterpolationSegments() {
        SkillPowerResult positive =
                DamageCalculator.calcSkillPower(skill(15_000.0, 1, 0.0, 10.0, 0.0, 0.0, false, 3, 1.0, 1.0, 1.0));
        SkillPowerResult negative =
                DamageCalculator.calcSkillPower(skill(15_000.0, 1, 0.0, -10.0, 0.0, 0.0, false, 3, 1.0, 1.0, 1.0));

        assertEquals(15_000.0, positive.currentPower(), TOLERANCE);
        assertEquals(525.0, positive.orbPower(), TOLERANCE);
        assertEquals(375.0, positive.overDiffPower(), TOLERANCE);
        assertEquals(15_900.0, positive.skillPower(), TOLERANCE);
        assertEquals(0.0, negative.currentPower(), TOLERANCE);
        assertEquals(375.0, negative.orbPower(), TOLERANCE);
        assertEquals(0.0, negative.overDiffPower(), TOLERANCE);
        assertEquals(375.0, negative.skillPower(), TOLERANCE);
    }

    @Test
    void zeroMaxPowerProducesClampedMultiplier() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(0.0, 1, 100.0, 0.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));

        assertEquals(0.0, result.minPowerLv(), TOLERANCE);
        assertEquals(0.0, result.maxPowerLv(), TOLERANCE);
        assertEquals(0.0, result.skillPower(), TOLERANCE);
        assertEquals(1.0, result.multiplier(), TOLERANCE);
    }

    @Test
    void multiplierAppliesDeviationTokenAndSpecial() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, 550.0, 0.0, 400.0, true, 5, 1.2, 1.0, 1.75));

        assertEquals(21_262.5, result.skillPower(), TOLERANCE);
        assertEquals(44_651.25, result.multiplier(), TOLERANCE);
    }

    @Test
    void multiplierIsClampedToOne() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(1.0, 1, 100.0, 0.0, 0.0, 0.0, false, 0, 0.001, 0.001, 0.001));

        assertEquals(0.5, result.skillPower(), TOLERANCE);
        assertEquals(1.0, result.multiplier(), TOLERANCE);
    }

    @Test
    void critToggleAddsFiftyToDelta() {
        SkillPowerResult crit =
                DamageCalculator.calcSkillPower(skill(15_000.0, 1, 100.0, 0.0, 0.0, 0.0, true, 0, 1.0, 1.0, 1.0));
        SkillPowerResult noCrit =
                DamageCalculator.calcSkillPower(skill(15_000.0, 1, 100.0, 0.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));

        assertEquals(50.0, crit.delta0(), TOLERANCE);
        assertEquals(11_250.0, crit.currentPower(), TOLERANCE);
        assertEquals(0.0, noCrit.delta0(), TOLERANCE);
        assertEquals(7_500.0, noCrit.currentPower(), TOLERANCE);
    }

    @Test
    void whiteBonusShiftsDelta() {
        SkillPowerResult result =
                DamageCalculator.calcSkillPower(skill(15_000.0, 10, 150.0, 500.0, 100.0, 400.0, true, 0, 1.0, 1.0, 1.0));

        assertEquals(250.0, result.delta0(), TOLERANCE);
        assertEquals(100.0, result.deltaEff(), TOLERANCE);
        assertEquals(4_425.0, result.overDiffPower(), TOLERANCE);
        assertEquals(22_125.0, result.skillPower(), TOLERANCE);
    }

    @Test
    void withWhiteBonusReturnsCopy() {
        SkillInput original = skill(1_000.0, 1, 100.0, 0.0, 25.0, 0.0, false, 0, 1.0, 1.0, 1.0);
        SkillInput updated = original.withWhiteBonus(75.0);

        assertEquals(25.0, original.whiteBonus(), TOLERANCE);
        assertEquals(75.0, updated.whiteBonus(), TOLERANCE);
        assertEquals(1_000.0, updated.maxPower(), TOLERANCE);
        assertThrows(IllegalArgumentException.class, () -> original.withWhiteBonus(Double.NaN));
    }

    @Test
    void skillInputRejectsInvalidValues() {
        assertThrows(IllegalArgumentException.class,
                () -> skill(-1.0, 1, 100.0, 0.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, -1, 100.0, 0.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, 1, -100.0, 0.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, 1, 100.0, 0.0, 0.0, 0.0, false, -1, 1.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(Double.NaN, 1, 100.0, 0.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, 1, Double.NaN, 0.0, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, 1, 100.0, Double.NaN, 0.0, 0.0, false, 0, 1.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, 1, 100.0, 0.0, Double.NaN, 0.0, false, 0, 1.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, 1, 100.0, 0.0, 0.0, Double.NaN, false, 0, 1.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, 1, 100.0, 0.0, 0.0, 0.0, false, 0, Double.NaN, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, 1, 100.0, 0.0, 0.0, 0.0, false, 0, 1.0, Double.NaN, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, 1, 100.0, 0.0, 0.0, 0.0, false, 0, 1.0, 1.0, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> skill(1.0, 1, 100.0, 0.0, 0.0, 0.0, false, 0, Double.POSITIVE_INFINITY, 1.0, 1.0));
    }

    @Test
    void calcSkillPowerRejectsNullInput() {
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calcSkillPower(null));
    }

    @Test
    void skillPowerResultIsValueObject() {
        SkillPowerResult first = new SkillPowerResult(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0);
        SkillPowerResult second = new SkillPowerResult(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7.0, 8.0, 9.0);

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertEquals(1.0, first.minPowerLv(), TOLERANCE);
        assertEquals(9.0, first.multiplier(), TOLERANCE);
    }

    @Test
    void statDeviationsIsValueObject() {
        StatDeviations first = new StatDeviations(1.0, 2.0, 3.0, 4.0);
        StatDeviations second = new StatDeviations(1.0, 2.0, 3.0, 4.0);

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertEquals(4.0, first.luckBias(), TOLERANCE);
    }

    @Test
    void activeGuideFormulasMatchOrbThresholdsAndOverDiff() {
        // 升攻 Buff：border=200, min=50, max=65, orb=2(+4%/级, 额外差值 +60*2=120 => orbSpan=320), x=160, lv=1
        double buffMid = DamageCalculator.calcActiveBuffPower(50.0, 65.0, 200.0, 160.0, 0.0, 2, 1, false);
        double expectedBuffBase = 50.0 + (65.0 - 50.0) * (160.0 / 200.0); // 62.0
        double expectedBuffOrb = 0.04 * 2 * (50.0 + (65.0 - 50.0) * (160.0 / 320.0)); // 4.6
        assertEquals(expectedBuffBase + expectedBuffOrb, buffMid, TOLERANCE);

        // 升攻 Buff 含超差与指挥类排除超差
        double buffOver = DamageCalculator.calcActiveBuffPower(50.0, 65.0, 200.0, 300.0, 50.0, 0, 1, false);
        assertEquals(65.0 + 150.0 * 65.0 * 0.0002, buffOver, TOLERANCE);
        double commandBuff = DamageCalculator.calcActiveBuffPower(50.0, 65.0, 200.0, 500.0, 0.0, 3, 1, true);
        assertEquals(65.0 + 0.04 * 3 * 65.0, commandBuff, TOLERANCE);

        // 减益 Debuff：orb=3(+2%/级, 额外差值 +20*3=60), delta=200(超差 70)
        double debuff = DamageCalculator.calcActiveDebuffPower(30.0, 45.0, 130.0, 900.0, 50.0, 750.0, 3, 1);
        double expectedDebuffOrb = 0.02 * 3 * 45.0; // delta=200 >= 190
        double expectedDebuffOver = 70.0 * 45.0 * 0.0010;
        assertEquals(45.0 + expectedDebuffOrb + expectedDebuffOver, debuff, TOLERANCE);

        // 回复 Heal：orb=5(+6%/级, 额外差值 +60*5=300 => orbSpan=500), x=500, 超差=300
        double heal = DamageCalculator.calcActiveHealPower(300.0, 900.0, 200.0, 500.0, 0.0, 5, 1);
        assertEquals(900.0 + 0.06 * 5 * 900.0 + 300.0 * 900.0 * 0.0005, heal, TOLERANCE);

        // 暴击率 CritRate：orb=4(+2%/级, 额外差值 +60*4=240), 无超差
        double critRate = DamageCalculator.calcActiveCritRatePower(50.0, 70.0, 200.0, 600.0, 0.0, 4, 1);
        assertEquals(70.0 + 0.02 * 4 * 70.0, critRate, TOLERANCE);
    }
}
