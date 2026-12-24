package com.hbr.planner.core.stat;

/**
 * Equipment white-value bonuses (accessories / booster / chips) plus their DP / HP bonuses.
 */
public record EquipmentStatBonuses(SixStats accessories, SixStats booster, SixStats chips,
        ResourceStats accessoryResources, ResourceStats boosterResources, ResourceStats chipResources) {

    /** No equipment bonuses at all. */
    public static final EquipmentStatBonuses NONE = new EquipmentStatBonuses(SixStats.ZERO, SixStats.ZERO,
            SixStats.ZERO, ResourceStats.ZERO, ResourceStats.ZERO, ResourceStats.ZERO);

    public EquipmentStatBonuses {
        accessories = accessories == null ? SixStats.ZERO : accessories;
        booster = booster == null ? SixStats.ZERO : booster;
        chips = chips == null ? SixStats.ZERO : chips;
        accessoryResources = accessoryResources == null ? ResourceStats.ZERO : accessoryResources;
        boosterResources = boosterResources == null ? ResourceStats.ZERO : boosterResources;
        chipResources = chipResources == null ? ResourceStats.ZERO : chipResources;
    }

    /**
     * Convenience constructor without resource bonuses.
     */
    public EquipmentStatBonuses(SixStats accessories, SixStats booster, SixStats chips) {
        this(accessories, booster, chips, ResourceStats.ZERO, ResourceStats.ZERO, ResourceStats.ZERO);
    }

    /**
     * Sum of the three six-stat equipment bonuses.
     */
    public SixStats totalSixStats() {
        return SixStats.sum(accessories, booster, chips);
    }

    /**
     * Sum of the three resource equipment bonuses.
     */
    public ResourceStats totalResources() {
        return accessoryResources.plus(boosterResources).plus(chipResources);
    }
}
