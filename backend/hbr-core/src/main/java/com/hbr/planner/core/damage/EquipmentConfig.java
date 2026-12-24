package com.hbr.planner.core.damage;

/**
 * Equipment attack bonuses.
 *
 * @param ring           attribute ring, +10%
 * @param silverNecklace stellar battle / silver ice necklace, +10%
 * @param hpEarring      HP/DP earring, scaled by {@link com.hbr.planner.core.BattleMath#earringRate(int)}
 * @param hitCount       hit count driving the earring rate, must be positive when the earring is equipped
 */
public record EquipmentConfig(boolean ring, boolean silverNecklace, boolean hpEarring, int hitCount) {

    public EquipmentConfig {
        DamageValidation.requireNonNegative(hitCount, "hitCount");
        if (hpEarring && hitCount <= 0) {
            throw new IllegalArgumentException("hitCount must be positive when the HP/DP earring is equipped: "
                    + hitCount);
        }
    }
}
