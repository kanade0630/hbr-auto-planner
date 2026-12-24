package com.hbr.planner.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class BattleMathSmokeTest {

    private static final double TOLERANCE = 1e-9;

    @Test
    void round2RoundsToTwoDecimals() {
        assertEquals(1.24, BattleMath.round2(1.235), TOLERANCE);
        assertEquals(1.23, BattleMath.round2(1.234), TOLERANCE);
        assertEquals(0.00, BattleMath.round2(0.0), TOLERANCE);
        assertEquals(-1.23, BattleMath.round2(-1.234), TOLERANCE);
    }

    @Test
    void round2ToleratesFloatingPointJitter() {
        assertEquals(1.01, BattleMath.round2(1.0099999999), TOLERANCE);
    }

    @Test
    void floor2FloorsToTwoDecimals() {
        assertEquals(1.23, BattleMath.floor2(1.239), TOLERANCE);
        assertEquals(1.23, BattleMath.floor2(1.23), TOLERANCE);
        assertEquals(0.00, BattleMath.floor2(0.0), TOLERANCE);
        assertEquals(-1.24, BattleMath.floor2(-1.231), TOLERANCE);
    }

    @Test
    void floor2ToleratesFloatingPointJitter() {
        assertEquals(1.23, BattleMath.floor2(1.2299999999), TOLERANCE);
    }

    @Test
    void clampKeepsValueInsideBounds() {
        assertEquals(5.0, BattleMath.clamp(5.0, 0.0, 10.0), TOLERANCE);
        assertEquals(0.0, BattleMath.clamp(-1.0, 0.0, 10.0), TOLERANCE);
        assertEquals(10.0, BattleMath.clamp(11.0, 0.0, 10.0), TOLERANCE);
        assertEquals(3.0, BattleMath.clamp(3.0, 3.0, 3.0), TOLERANCE);
    }

    @Test
    void clampRejectsInvertedBounds() {
        assertThrows(IllegalArgumentException.class, () -> BattleMath.clamp(1.0, 10.0, 0.0));
    }

    @Test
    void earringRateFollowsCorrectedCurve() {
        assertEquals(0.15, BattleMath.earringRate(1), TOLERANCE);
        assertEquals(0.05, BattleMath.earringRate(10), TOLERANCE);
        assertEquals(0.05, BattleMath.earringRate(11), TOLERANCE);
        assertEquals(0.05, BattleMath.earringRate(99), TOLERANCE);
    }

    @Test
    void earringRateMatchesDocumentedEngineFormulaForOneToTenHits() {
        for (int hitCount = 1; hitCount <= 10; hitCount++) {
            double expected = (15.0 - (10.0 / 9.0) * hitCount + (10.0 / 9.0)) / 100.0;
            assertEquals(expected, BattleMath.earringRate(hitCount), 1e-12,
                    "unexpected rate for hitCount=" + hitCount);
        }
        assertEquals(0.1388888888888889, BattleMath.earringRate(2), 1e-12);
        assertEquals(0.1055555555555556, BattleMath.earringRate(5), 1e-12);
        assertEquals(0.0611111111111111, BattleMath.earringRate(9), 1e-12);
    }

    @Test
    void earringRateRejectsNonPositiveHitCount() {
        assertThrows(IllegalArgumentException.class, () -> BattleMath.earringRate(0));
        assertThrows(IllegalArgumentException.class, () -> BattleMath.earringRate(-3));
    }
}
