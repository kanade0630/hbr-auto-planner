package com.hbr.planner.core.damage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** 装备配置兼容构造器与参数校验测试。 */
class EquipmentConfigTest {

    @Test
    void legacyFourArgConstructorDefaultsNewFields() {
        EquipmentConfig config = new EquipmentConfig(true, true, true, 3);
        assertTrue(config.ring());
        assertTrue(config.silverNecklace());
        assertTrue(config.hpEarring());
        assertEquals(3, config.hitCount());
        assertEquals(0.0, config.odEarringPercent());
        assertFalse(config.breakNecklace());
    }

    @Test
    void sixArgConstructorAcceptsValidValues() {
        EquipmentConfig config = new EquipmentConfig(false, false, false, 0, 15.0, true);
        assertEquals(15.0, config.odEarringPercent());
        assertTrue(config.breakNecklace());
    }

    @Test
    void rejectsNegativeOrNonFiniteOdEarringPercent() {
        assertThrows(IllegalArgumentException.class,
                () -> new EquipmentConfig(false, false, false, 0, -0.1, false));
        assertThrows(IllegalArgumentException.class,
                () -> new EquipmentConfig(false, false, false, 0, Double.NaN, false));
        assertThrows(IllegalArgumentException.class,
                () -> new EquipmentConfig(false, false, false, 0, Double.POSITIVE_INFINITY, false));
    }
}
