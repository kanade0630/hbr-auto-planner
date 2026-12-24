package com.hbr.planner.core.stat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class BaseStatCalculatorTest {

    private static final double TOLERANCE = 1e-6;

    private static SixStats stats(double str, double dex, double vit, double spr, double intel, double luck) {
        return new SixStats(str, dex, vit, spr, intel, luck);
    }

    // ------------------------------------------------------------------
    // Additive composition
    // ------------------------------------------------------------------

    @Test
    void sumsEveryComponentAdditively() {
        BaseStatInput input = new BaseStatInput(
                stats(100, 90, 80, 70, 60, 50),
                stats(10, 9, 8, 7, 6, 5),
                stats(1, 2, 3, 4, 5, 6),
                stats(7, 6, 5, 4, 3, 2),
                stats(2, 2, 2, 2, 2, 2),
                stats(3, 3, 3, 3, 3, 3),
                new EquipmentStatBonuses(
                        stats(5, 5, 5, 5, 5, 5),
                        stats(6, 6, 6, 6, 6, 6),
                        stats(7, 7, 7, 7, 7, 7),
                        new ResourceStats(100, 200),
                        new ResourceStats(10, 20),
                        new ResourceStats(1, 2)),
                new ResourceStats(1000, 2000),
                StatOverrides.NONE);

        BaseStatResult result = BaseStatCalculator.calculate(input);
        SixStats expected = stats(100 + 10 + 1 + 7 + 2 + 3 + 5 + 6 + 7,
                90 + 9 + 2 + 6 + 2 + 3 + 5 + 6 + 7,
                80 + 8 + 3 + 5 + 2 + 3 + 5 + 6 + 7,
                70 + 7 + 4 + 4 + 2 + 3 + 5 + 6 + 7,
                60 + 6 + 5 + 3 + 2 + 3 + 5 + 6 + 7,
                50 + 5 + 6 + 2 + 2 + 3 + 5 + 6 + 7);
        assertEquals(expected, result.computedStats());
        assertEquals(expected, result.finalStats());
        assertEquals(new ResourceStats(1000 + 100 + 10 + 1, 2000 + 200 + 20 + 2), result.computedResources());
        assertEquals(result.computedResources(), result.finalResources());
    }

    @Test
    void nullComponentsAreNormalizedToZero() {
        BaseStatInput input = new BaseStatInput(null, null, null, null, null, null, null, null, null);
        BaseStatResult result = BaseStatCalculator.calculate(input);
        assertEquals(SixStats.ZERO, result.computedStats());
        assertEquals(SixStats.ZERO, result.finalStats());
        assertEquals(ResourceStats.ZERO, result.computedResources());
        assertEquals(ResourceStats.ZERO, result.finalResources());
        assertEquals(new BiasStats(0, 0, 0, 0, 0, 0), result.biasStats());
    }

    @Test
    void equipmentBonusesNormalizeNullParts() {
        EquipmentStatBonuses bonuses = new EquipmentStatBonuses(null, SixStats.ZERO, null, null,
                new ResourceStats(5, 6), null);
        assertEquals(SixStats.ZERO, bonuses.totalSixStats());
        assertEquals(new ResourceStats(5, 6), bonuses.totalResources());
        assertEquals(SixStats.ZERO, EquipmentStatBonuses.NONE.totalSixStats());
        assertEquals(ResourceStats.ZERO, EquipmentStatBonuses.NONE.totalResources());

        EquipmentStatBonuses threeArg = new EquipmentStatBonuses(stats(1, 1, 1, 1, 1, 1), null, null);
        assertEquals(stats(1, 1, 1, 1, 1, 1), threeArg.totalSixStats());
        assertEquals(ResourceStats.ZERO, threeArg.totalResources());
    }

    // ------------------------------------------------------------------
    // Overrides
    // ------------------------------------------------------------------

    @Test
    void partialOverridesReplaceOnlyTheGivenStats() {
        BaseStatInput input = new BaseStatInput(
                stats(100, 90, 80, 70, 60, 50),
                null, null, null, null, null, EquipmentStatBonuses.NONE, new ResourceStats(1000, 2000),
                new StatOverrides(null, 999.0, null, null, null, null));
        BaseStatResult result = BaseStatCalculator.calculate(input);
        assertEquals(stats(100, 90, 80, 70, 60, 50), result.computedStats());
        assertEquals(stats(100, 999, 80, 70, 60, 50), result.finalStats());
        assertEquals(new ResourceStats(1000, 2000), result.finalResources());
    }

    @Test
    void fullOverridesReplaceEveryStat() {
        BaseStatInput input = new BaseStatInput(
                stats(1, 2, 3, 4, 5, 6),
                null, null, null, null, null, EquipmentStatBonuses.NONE, new ResourceStats(10, 20),
                new StatOverrides(11.0, 12.0, 13.0, 14.0, 15.0, 16.0, 17.0, 18.0));
        BaseStatResult result = BaseStatCalculator.calculate(input);
        assertEquals(stats(1, 2, 3, 4, 5, 6), result.computedStats());
        assertEquals(stats(11, 12, 13, 14, 15, 16), result.finalStats());
        assertEquals(new ResourceStats(10, 20), result.computedResources());
        assertEquals(new ResourceStats(17, 18), result.finalResources());
    }

    @Test
    void resourceOverridesWorkIndependently() {
        BaseStatInput input = new BaseStatInput(
                SixStats.ZERO, null, null, null, null, null, EquipmentStatBonuses.NONE,
                new ResourceStats(500, 600), new StatOverrides(null, null, null, null, null, null, 700.0, null));
        BaseStatResult result = BaseStatCalculator.calculate(input);
        assertEquals(new ResourceStats(500, 600), result.computedResources());
        assertEquals(new ResourceStats(700, 600), result.finalResources());
    }

    @Test
    void biasesReflectPostOverrideStats() {
        BaseStatInput input = new BaseStatInput(
                stats(100, 90, 80, 70, 60, 50),
                null, null, null, null, null, EquipmentStatBonuses.NONE, null,
                new StatOverrides(300.0, null, null, null, null, null));
        BaseStatResult result = BaseStatCalculator.calculate(input);
        assertEquals((2.0 * 300 + 90) / 3.0, result.biasStats().hpBias(), TOLERANCE);
        assertEquals((2.0 * 90 + 300) / 3.0, result.biasStats().dpBias(), TOLERANCE);
    }

    @Test
    void overrideHelpersAcceptNullOverrides() {
        assertEquals(stats(1, 2, 3, 4, 5, 6),
                BaseStatCalculator.applyOverrides(stats(1, 2, 3, 4, 5, 6), null));
        assertEquals(new ResourceStats(1, 2),
                BaseStatCalculator.applyResourceOverrides(new ResourceStats(1, 2), null));
        assertEquals(stats(1, 2, 3, 4, 5, 6),
                BaseStatCalculator.applyOverrides(stats(1, 2, 3, 4, 5, 6), StatOverrides.NONE));
    }

    @Test
    void sixStatConvenienceConstructorDefaultsResourcesToNull() {
        StatOverrides overrides = new StatOverrides(1.0, 2.0, 3.0, 4.0, 5.0, 6.0);
        assertEquals(null, overrides.dp());
        assertEquals(null, overrides.hp());
        assertEquals(null, StatOverrides.NONE.str());
        assertEquals(null, StatOverrides.NONE.hp());
    }

    // ------------------------------------------------------------------
    // Biases
    // ------------------------------------------------------------------

    @Test
    void derivesAllSixBiases() {
        SixStats stats = stats(300, 210, 430, 370, 150, 120);
        BiasStats bias = BaseStatCalculator.calculateBiases(stats);
        assertEquals((2.0 * 300 + 210) / 3.0, bias.hpBias(), TOLERANCE);
        assertEquals((2.0 * 210 + 300) / 3.0, bias.dpBias(), TOLERANCE);
        assertEquals((2.0 * 150 + 120) / 3.0, bias.intBias(), TOLERANCE);
        assertEquals((2.0 * 120 + 150) / 3.0, bias.luckBias(), TOLERANCE);
        assertEquals((2.0 * 430 + 370) / 3.0, bias.vitBias(), TOLERANCE);
        assertEquals((2.0 * 370 + 430) / 3.0, bias.sprBias(), TOLERANCE);
        assertEquals(410.0, bias.vitBias(), TOLERANCE);
        assertEquals(390.0, bias.sprBias(), TOLERANCE);
        assertEquals(bias, stats.toBiasStats());
    }

    // ------------------------------------------------------------------
    // SixStats / ResourceStats helpers
    // ------------------------------------------------------------------

    @Test
    void sixStatsPlusAndSumHelpers() {
        SixStats a = stats(1, 2, 3, 4, 5, 6);
        SixStats b = stats(10, 20, 30, 40, 50, 60);
        assertEquals(stats(11, 22, 33, 44, 55, 66), a.plus(b));
        assertEquals(stats(11, 22, 33, 44, 55, 66), SixStats.sum(a, b));
        assertEquals(stats(11, 22, 33, 44, 55, 66), SixStats.sum(List.of(a, b)));
        assertEquals(SixStats.ZERO, SixStats.sum());
        assertEquals(SixStats.ZERO, SixStats.sum(List.of()));
        assertEquals(a, SixStats.sum(a, SixStats.ZERO));
    }

    @Test
    void resourceStatsPlus() {
        assertEquals(new ResourceStats(15, 25), new ResourceStats(5, 10).plus(new ResourceStats(10, 15)));
        assertEquals(ResourceStats.ZERO, ResourceStats.ZERO.plus(ResourceStats.ZERO));
    }

    @Test
    void rejectsNullArguments() {
        assertThrows(NullPointerException.class, () -> SixStats.ZERO.plus(null));
        assertThrows(NullPointerException.class, () -> SixStats.sum((SixStats[]) null));
        assertThrows(NullPointerException.class, () -> SixStats.sum((List<SixStats>) null));
        assertThrows(NullPointerException.class, () -> SixStats.sum(Arrays.asList(SixStats.ZERO, null)));
        assertThrows(NullPointerException.class, () -> ResourceStats.ZERO.plus(null));
        assertThrows(NullPointerException.class, () -> BaseStatCalculator.calculateBiases(null));
        assertThrows(NullPointerException.class,
                () -> BaseStatCalculator.applyOverrides(null, StatOverrides.NONE));
        assertThrows(NullPointerException.class,
                () -> BaseStatCalculator.applyResourceOverrides(null, StatOverrides.NONE));
        assertThrows(IllegalArgumentException.class, () -> BaseStatCalculator.calculate(null));
    }

    @Test
    void rejectsNonFiniteValues() {
        assertThrows(IllegalArgumentException.class, () -> stats(Double.NaN, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> stats(0, Double.NaN, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> stats(0, 0, Double.NaN, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> stats(0, 0, 0, Double.NaN, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> stats(0, 0, 0, 0, Double.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> stats(0, 0, 0, 0, 0, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> stats(Double.POSITIVE_INFINITY, 0, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> new ResourceStats(Double.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> new ResourceStats(0, Double.NEGATIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,
                () -> new StatOverrides(Double.NaN, null, null, null, null, null));
        assertThrows(IllegalArgumentException.class,
                () -> new StatOverrides(null, null, null, null, null, null, Double.NaN, null));
        assertThrows(IllegalArgumentException.class,
                () -> new StatOverrides(null, null, null, null, null, null, null, Double.POSITIVE_INFINITY));
    }
}
