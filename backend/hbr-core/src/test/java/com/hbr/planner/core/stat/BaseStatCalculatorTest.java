package com.hbr.planner.core.stat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** {@link BaseStatCalculator} 偏向值计算与基础属性工具测试。 */
class BaseStatCalculatorTest {

    private static final double TOLERANCE = 1e-6;

    private static SixStats stats(double str, double dex, double vit, double spr, double intel, double luck) {
        return new SixStats(str, dex, vit, spr, intel, luck);
    }

    // ------------------------------------------------------------------
    // 偏向值计算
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

    @Test
    void derivesFractionalBiasesWithPrecision() {
        SixStats stats = stats(101.5, 200.25, 300.0, 301.0, 10.0, 11.0);
        BiasStats bias = BaseStatCalculator.calculateBiases(stats);
        assertEquals((2.0 * 101.5 + 200.25) / 3.0, bias.hpBias(), TOLERANCE);
        assertEquals((2.0 * 200.25 + 101.5) / 3.0, bias.dpBias(), TOLERANCE);
        assertEquals((2.0 * 10.0 + 11.0) / 3.0, bias.intBias(), TOLERANCE);
        assertEquals((2.0 * 11.0 + 10.0) / 3.0, bias.luckBias(), TOLERANCE);
        assertEquals((2.0 * 300.0 + 301.0) / 3.0, bias.vitBias(), TOLERANCE);
        assertEquals((2.0 * 301.0 + 300.0) / 3.0, bias.sprBias(), TOLERANCE);
    }

    // ------------------------------------------------------------------
    // SixStats / ResourceStats 工具方法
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
    }
}
