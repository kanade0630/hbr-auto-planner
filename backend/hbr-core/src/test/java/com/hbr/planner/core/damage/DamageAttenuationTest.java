package com.hbr.planner.core.damage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;

class DamageAttenuationTest {

    private static final double TOLERANCE = 1e-6;

    private static final AttenuationConfig SMALL =
            new AttenuationConfig(100.0, 200.0, 0.5, 10.0, 50.0, 0.5);

    @Test
    void normalPassesThroughBelowThreshold() {
        assertEquals(0.0, DamageAttenuation.applyNormal(0.0, 1.0), TOLERANCE);
        assertEquals(999_999_999.0, DamageAttenuation.applyNormal(999_999_999.0, 1.0), TOLERANCE);
        assertEquals(1_000_000_000.0, DamageAttenuation.applyNormal(1_000_000_000.0, 1.0), TOLERANCE);
        assertEquals(500_000_000.0, DamageAttenuation.applyNormal(1_000_000_000.0, 0.5), TOLERANCE);
    }

    @Test
    void normalAppliesFloatBeforeThresholdCheck() {
        assertEquals(1_000_000_000.0, DamageAttenuation.applyNormal(500_000_000.0, 2.0), TOLERANCE);
        assertEquals(1_054_460_864.1, DamageAttenuation.applyNormal(900_000_000.0, 1.2), TOLERANCE);
        assertEquals(1_217_295_461.75, DamageAttenuation.applyNormal(1_500_000_000.0, 0.9), TOLERANCE);
    }

    @Test
    void normalDecaysAboveThreshold() {
        assertEquals(1_000_000_069.99, DamageAttenuation.applyNormal(1_000_000_100.0, 1.0), TOLERANCE);
        assertEquals(1_067_606_180.09, DamageAttenuation.applyNormal(1_100_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_130_641_764.6, DamageAttenuation.applyNormal(1_200_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_189_415_754.02, DamageAttenuation.applyNormal(1_300_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_244_216_258.54, DamageAttenuation.applyNormal(1_400_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_295_311_910.28, DamageAttenuation.applyNormal(1_500_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_342_953_180.18, DamageAttenuation.applyNormal(1_600_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_428_790_936.15, DamageAttenuation.applyNormal(1_800_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_467_408_198.99, DamageAttenuation.applyNormal(1_900_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_499_926_404.3, DamageAttenuation.applyNormal(1_990_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_503_414_696.2, DamageAttenuation.applyNormal(2_000_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_753_403_036.05, DamageAttenuation.applyNormal(3_000_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_998_163_695.22, DamageAttenuation.applyNormal(10_000_000_000.0, 1.0), TOLERANCE);
    }

    @Test
    void normalReturnsExactCapWhenExponentVanishes() {
        assertEquals(1_999_999_999.99, DamageAttenuation.applyNormal(50_000_000_000.0, 1.0), TOLERANCE);
        assertEquals(2_000_000_000.0, DamageAttenuation.applyNormal(54_000_000_000.0, 1.0), 0.0);
        assertEquals(2_000_000_000.0, DamageAttenuation.applyNormal(100_000_000_000.0, 1.0), 0.0);
        assertEquals(2_000_000_000.0, DamageAttenuation.applyNormal(1_000_000_000_000.0, 1.0), 0.0);
        assertEquals(2_000_000_000.0, DamageAttenuation.applyNormal(1_000_000_000_000_000_000.0, 1.0), 0.0);
    }

    @Test
    void normalHonoursCustomConfig() {
        assertEquals(50.0, DamageAttenuation.applyNormal(50.0, 1.0, SMALL), TOLERANCE);
        assertEquals(100.0, DamageAttenuation.applyNormal(100.0, 1.0, SMALL), TOLERANCE);
        assertEquals(122.11, DamageAttenuation.applyNormal(150.0, 1.0, SMALL), TOLERANCE);
        assertEquals(198.88, DamageAttenuation.applyNormal(1_000.0, 1.0, SMALL), TOLERANCE);
        assertEquals(200.0, DamageAttenuation.applyNormal(1_000_000.0, 1.0, SMALL), 0.0);
        assertEquals(150.0, DamageAttenuation.applyNormal(150.0, 1.0, AttenuationConfig.DEFAULT), 0.0,
                "custom overload must delegate to the supplied config");
    }

    @Test
    void exPassesThroughBelowExThreshold() {
        assertEquals(0.0, DamageAttenuation.applyEx(0.0, 1.0), TOLERANCE);
        assertEquals(9_900_000.0, DamageAttenuation.applyEx(9_900_000.0, 1.0), TOLERANCE);
        assertEquals(10_000_000.0, DamageAttenuation.applyEx(10_000_000.0, 1.0), TOLERANCE);
        assertEquals(10_000_000.0, DamageAttenuation.applyEx(20_000_000.0, 0.5), TOLERANCE);
    }

    @Test
    void exAppliesLogarithmicFirstLayer() {
        assertEquals(10_000_000.9, DamageAttenuation.applyEx(10_000_001.0, 1.0), TOLERANCE);
        assertEquals(18_980_404.57, DamageAttenuation.applyEx(20_000_000.0, 1.0), TOLERANCE);
        assertEquals(44_879_305.08, DamageAttenuation.applyEx(50_000_000.0, 1.0), TOLERANCE);
        assertEquals(84_942_037.02, DamageAttenuation.applyEx(100_000_000.0, 1.0), TOLERANCE);
        assertEquals(317_904_220.58, DamageAttenuation.applyEx(500_000_000.0, 1.0), TOLERANCE);
        assertEquals(500_883_523.29, DamageAttenuation.applyEx(1_000_000_000.0, 1.0), TOLERANCE);
        assertEquals(630_031_193.3, DamageAttenuation.applyEx(1_500_000_000.0, 1.0), TOLERANCE);
    }

    @Test
    void exStacksNormalLayerWhenFirstLayerExceedsNormalThreshold() {
        assertEquals(1_227_704_648.95, DamageAttenuation.applyEx(10_000_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_812_387_112.65, DamageAttenuation.applyEx(1_000_000_000_000.0, 1.0), TOLERANCE);
        assertEquals(1_999_999_514.16, DamageAttenuation.applyEx(1e30, 1.0), TOLERANCE);
        assertEquals(2_000_000_000.0, DamageAttenuation.applyEx(1e300, 1.0), 0.0);
    }

    @Test
    void exClampsFirstLayerToMaxSafeInteger() {
        AttenuationConfig wideEx = new AttenuationConfig(1e18, 2e18, 0.7, 10_000_000.0, 1e20, 1.0);

        assertEquals(9_007_199_254_740_991.0, DamageAttenuation.applyEx(1e18, 1.0, wideEx), 0.0);
        assertEquals(2_000_000_000.0, DamageAttenuation.applyEx(1e18, 1.0,
                new AttenuationConfig(1e9, 2e9, 0.7, 10_000_000.0, 1e20, 1.0)), 0.0);
    }

    @Test
    void exHonoursCustomConfig() {
        assertEquals(10.0, DamageAttenuation.applyEx(10.0, 1.0, SMALL), TOLERANCE);
        assertEquals(30.27, DamageAttenuation.applyEx(20.0, 1.0, SMALL), TOLERANCE);
        assertEquals(160.57, DamageAttenuation.applyEx(5_000.0, 1.0, SMALL), TOLERANCE);
    }

    @Test
    void reverseNormalReturnsIdentityBelowThreshold() {
        assertEquals(0.0, DamageAttenuation.reverseNormal(0.0).orElseThrow(), TOLERANCE);
        assertEquals(500_000_000.0, DamageAttenuation.reverseNormal(500_000_000.0).orElseThrow(), TOLERANCE);
        assertEquals(1_000_000_000.0, DamageAttenuation.reverseNormal(1_000_000_000.0).orElseThrow(), TOLERANCE);
    }

    @Test
    void reverseNormalIsEmptyAtOrAboveCap() {
        assertTrue(DamageAttenuation.reverseNormal(2_000_000_000.0).isEmpty());
        assertTrue(DamageAttenuation.reverseNormal(2_000_000_001.0).isEmpty());
        assertTrue(DamageAttenuation.reverseNormal(1e30).isEmpty());
        assertTrue(DamageAttenuation.reverseNormal(200.0, SMALL).isEmpty());
    }

    @Test
    void reverseNormalUsesAnalyticalInverse() {
        assertEquals(1_150_515_022.3683233, DamageAttenuation.reverseNormal(1_100_000_000.0).orElseThrow(), 1e-6);
        assertEquals(1_990_210_257.9427788, DamageAttenuation.reverseNormal(1_500_000_000.0).orElseThrow(), 1e-6);
        assertEquals(2_999_999_999.951375, DamageAttenuation.reverseNormal(1_753_403_036.05).orElseThrow(), 1e-6);
        assertEquals(30_604_665_481.352016, DamageAttenuation.reverseNormal(1_999_999_999.0).orElseThrow(), 1e-6);
    }

    @Test
    void reverseNormalExceedsLegacyTwoBillionCeiling() {
        double reversed = DamageAttenuation.reverseNormal(1_998_163_695.22).orElseThrow();

        assertTrue(reversed > 2_000_000_000.0, "analytical inverse must not be clamped to the 2e9 binary-search bound");
        assertEquals(10_000_000_000.0, reversed, 10.0, "relative 1e-9 tolerance: the target is floor2-quantised");
    }

    @Test
    void reverseNormalRoundTripsThroughApplyNormal() {
        double[] targets = {1_100_000_000.0, 1_295_311_910.28, 1_500_000_000.0, 1_753_403_036.05, 1_998_163_695.22};
        for (double target : targets) {
            double reversed = DamageAttenuation.reverseNormal(target).orElseThrow();
            assertEquals(target, DamageAttenuation.applyNormal(reversed, 1.0), 1e-6, "round trip for " + target);
        }
    }

    @Test
    void reverseNormalInvertsAppliedDamage() {
        double[] damageValues = {1_200_000_000.0, 2_500_000_000.0, 10_000_000_000.0};
        for (double damage : damageValues) {
            double reversed = DamageAttenuation.reverseNormal(DamageAttenuation.applyNormal(damage, 1.0)).orElseThrow();
            assertEquals(damage, reversed, damage * 1e-9, "inverse of apply for " + damage);
        }
    }

    @Test
    void reverseNormalHonoursCustomConfig() {
        assertEquals(149.97452221124684, DamageAttenuation.reverseNormal(122.11, SMALL).orElseThrow(), 1e-9);
        assertEquals(238.6294361119891, DamageAttenuation.reverseNormal(150.0, SMALL).orElseThrow(), 1e-9);
        assertEquals(50.0, DamageAttenuation.reverseNormal(50.0, SMALL).orElseThrow(), 1e-9);
    }

    @Test
    void reverseNormalIsEmptyWhenInverseIsNotFinite() {
        AttenuationConfig tinyDecay =
                new AttenuationConfig(1.0, 2.0, Double.MIN_VALUE, 1.0, 1.0, 1.0);

        assertTrue(DamageAttenuation.reverseNormal(1.5, tinyDecay).isEmpty());
    }

    @Test
    void reverseExReturnsIdentityBelowExThreshold() {
        assertEquals(0.0, DamageAttenuation.reverseEx(0.0).orElseThrow(), TOLERANCE);
        assertEquals(9_900_000.0, DamageAttenuation.reverseEx(9_900_000.0).orElseThrow(), TOLERANCE);
        assertEquals(10_000_000.0, DamageAttenuation.reverseEx(10_000_000.0).orElseThrow(), TOLERANCE);
    }

    @Test
    void reverseExInvertsLogarithmicLayer() {
        assertEquals(56_141_872.56539908, DamageAttenuation.reverseEx(50_000_000.0).orElseThrow(), 1e-6);
        assertEquals(49_999_999.99507764, DamageAttenuation.reverseEx(44_879_305.08).orElseThrow(), 1e-6);
        assertEquals(4_079_133_683.169396, DamageAttenuation.reverseEx(1_000_000_000.0).orElseThrow(), 1e-3);
    }

    @Test
    void reverseExUnwrapsNormalLayerFirst() {
        assertEquals(9_999_999_999.832207, DamageAttenuation.reverseEx(1_227_704_648.95).orElseThrow(), 1e-3);
        assertEquals(42_045_786_414.974144, DamageAttenuation.reverseEx(1_500_000_000.0).orElseThrow(), 1e-3);
    }

    @Test
    void reverseExIsEmptyAtOrAboveNormalCap() {
        assertTrue(DamageAttenuation.reverseEx(2_000_000_000.0).isEmpty());
        assertTrue(DamageAttenuation.reverseEx(5_000_000_000.0).isEmpty());
    }

    @Test
    void reverseExIsEmptyWhenNormalInverseIsUnavailable() {
        AttenuationConfig tinyDecay =
                new AttenuationConfig(1.0, 2.0, Double.MIN_VALUE, 1.0, 1.0, 1.0);

        assertTrue(DamageAttenuation.reverseEx(1.5, tinyDecay).isEmpty());
        assertEquals(0.5, DamageAttenuation.reverseEx(0.5, tinyDecay).orElseThrow(), TOLERANCE);
    }

    @Test
    void reverseExIsEmptyWhenInverseOverflows() {
        AttenuationConfig tinyExA =
                new AttenuationConfig(1_000_000_000.0, 2_000_000_000.0, 0.7, 1.0, Double.MIN_VALUE, 1.0);

        assertTrue(DamageAttenuation.reverseEx(1_500_000_000.0, tinyExA).isEmpty());
    }

    @Test
    void reverseExRoundTripsThroughApplyEx() {
        double[] targets = {50_000_000.0, 317_904_220.58, 500_883_523.29, 1_227_704_648.95};
        for (double target : targets) {
            double reversed = DamageAttenuation.reverseEx(target).orElseThrow();
            assertEquals(target, DamageAttenuation.applyEx(reversed, 1.0), 1e-2, "round trip for " + target);
        }
    }

    @Test
    void reverseExInvertsAppliedDamage() {
        double[] damageValues = {500_000_000.0, 2_000_000_000.0, 10_000_000_000.0};
        for (double damage : damageValues) {
            double reversed = DamageAttenuation.reverseEx(DamageAttenuation.applyEx(damage, 1.0)).orElseThrow();
            assertEquals(damage, reversed, damage * 1e-9, "inverse of applyEx for " + damage);
        }
    }

    @Test
    void reverseExHonoursCustomConfig() {
        assertEquals(34.510818569849356, DamageAttenuation.reverseEx(50.0, SMALL).orElseThrow(), 1e-9);
        assertEquals(1_925.8871886121449, DamageAttenuation.reverseEx(150.0, SMALL).orElseThrow(), 1e-9);
        assertEquals(5.0, DamageAttenuation.reverseEx(5.0, SMALL).orElseThrow(), 1e-9);
    }

    @Test
    void rejectsNullConfig() {
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.applyNormal(1.0, 1.0, null));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.applyEx(1.0, 1.0, null));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.reverseNormal(1.0, null));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.reverseEx(1.0, null));
    }

    @Test
    void rejectsNegativeAndNonFiniteInputs() {
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.applyNormal(-1.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.applyNormal(1.0, -1.0));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.applyEx(-1.0, 1.0));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.applyEx(1.0, -1.0));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.reverseNormal(-1.0));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.reverseEx(-1.0));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.applyNormal(Double.NaN, 1.0));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.applyNormal(1.0, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.applyEx(Double.NaN, 1.0));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.applyEx(1.0, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.reverseNormal(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> DamageAttenuation.reverseEx(Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> DamageAttenuation.applyNormal(Double.POSITIVE_INFINITY, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> DamageAttenuation.applyEx(Double.POSITIVE_INFINITY, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> DamageAttenuation.reverseNormal(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,
                () -> DamageAttenuation.reverseEx(Double.POSITIVE_INFINITY));
    }

    @Test
    void acceptsZeroFloatAndDamage() {
        assertEquals(0.0, DamageAttenuation.applyNormal(1_500_000_000.0, 0.0), 0.0);
        assertEquals(0.0, DamageAttenuation.applyEx(1_500_000_000.0, 0.0), 0.0);
        assertFalse(DamageAttenuation.reverseNormal(1_500_000_000.0).isEmpty());
    }
}
