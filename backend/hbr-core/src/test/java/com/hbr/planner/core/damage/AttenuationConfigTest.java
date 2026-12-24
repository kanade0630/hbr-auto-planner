package com.hbr.planner.core.damage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AttenuationConfigTest {

    private static final double TOLERANCE = 1e-12;

    @Test
    void defaultMatchesOfficialConstants() {
        AttenuationConfig config = AttenuationConfig.DEFAULT;

        assertEquals(1_000_000_000.0, config.normalThreshold(), TOLERANCE);
        assertEquals(2_000_000_000.0, config.normalCap(), TOLERANCE);
        assertEquals(0.7, config.normalDecay(), TOLERANCE);
        assertEquals(10_000_000.0, config.exThreshold(), TOLERANCE);
        assertEquals(443_400_000.0, config.exA(), TOLERANCE);
        assertEquals(0.02046, config.exB(), TOLERANCE);
    }

    @Test
    void recordExposesValueSemantics() {
        AttenuationConfig first = new AttenuationConfig(100.0, 200.0, 0.5, 10.0, 50.0, 0.25);
        AttenuationConfig second = new AttenuationConfig(100.0, 200.0, 0.5, 10.0, 50.0, 0.25);

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertTrue(first.toString().contains("normalThreshold=100.0"));
        assertNotEquals(first, AttenuationConfig.DEFAULT);
    }

    @Test
    void rejectsNonFiniteValues() {
        double[] bad = {Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (double value : bad) {
            assertThrows(IllegalArgumentException.class,
                    () -> new AttenuationConfig(value, 2.0, 0.5, 10.0, 50.0, 0.25));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttenuationConfig(1.0, value, 0.5, 10.0, 50.0, 0.25));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttenuationConfig(1.0, 2.0, value, 10.0, 50.0, 0.25));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttenuationConfig(1.0, 2.0, 0.5, value, 50.0, 0.25));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttenuationConfig(1.0, 2.0, 0.5, 10.0, value, 0.25));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttenuationConfig(1.0, 2.0, 0.5, 10.0, 50.0, value));
        }
    }

    @Test
    void rejectsNonPositiveThresholdsAndCoefficients() {
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(0.0, 2.0, 0.5, 10.0, 50.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(-1.0, 2.0, 0.5, 10.0, 50.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(1.0, 2.0, 0.0, 10.0, 50.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(1.0, 2.0, -0.5, 10.0, 50.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(1.0, 2.0, 0.5, 0.0, 50.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(1.0, 2.0, 0.5, -10.0, 50.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(1.0, 2.0, 0.5, 10.0, 0.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(1.0, 2.0, 0.5, 10.0, -50.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(1.0, 2.0, 0.5, 10.0, 50.0, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(1.0, 2.0, 0.5, 10.0, 50.0, -0.25));
    }

    @Test
    void rejectsCapNotAboveThreshold() {
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(2.0, 2.0, 0.5, 10.0, 50.0, 0.25));
        assertThrows(IllegalArgumentException.class,
                () -> new AttenuationConfig(2.0, 1.0, 0.5, 10.0, 50.0, 0.25));
    }
}
