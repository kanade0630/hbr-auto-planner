package com.hbr.planner.core.stat;

/**
 * Full additive input of the white-value calculator.
 *
 * <p>Every optional component is null-safe and normalized to its zero value.
 */
public record BaseStatInput(SixStats characterBase, SixStats styleGrowth, SixStats limitBreakBonus,
        SixStats abilityTreeBonus, SixStats reinforcementBonus, SixStats reincarnationBonus,
        EquipmentStatBonuses equipmentBonuses, ResourceStats baseResources, StatOverrides overrides) {

    public BaseStatInput {
        characterBase = characterBase == null ? SixStats.ZERO : characterBase;
        styleGrowth = styleGrowth == null ? SixStats.ZERO : styleGrowth;
        limitBreakBonus = limitBreakBonus == null ? SixStats.ZERO : limitBreakBonus;
        abilityTreeBonus = abilityTreeBonus == null ? SixStats.ZERO : abilityTreeBonus;
        reinforcementBonus = reinforcementBonus == null ? SixStats.ZERO : reinforcementBonus;
        reincarnationBonus = reincarnationBonus == null ? SixStats.ZERO : reincarnationBonus;
        equipmentBonuses = equipmentBonuses == null ? EquipmentStatBonuses.NONE : equipmentBonuses;
        baseResources = baseResources == null ? ResourceStats.ZERO : baseResources;
        overrides = overrides == null ? StatOverrides.NONE : overrides;
    }
}
