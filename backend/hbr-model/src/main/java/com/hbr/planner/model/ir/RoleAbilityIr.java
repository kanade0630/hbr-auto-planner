package com.hbr.planner.model.ir;

/**
 * 职能能力编译产物。
 */
public record RoleAbilityIr(
        String label,
        String icon,
        LocalizedText name,
        LocalizedText description,
        LocalizedText subText) {

    public RoleAbilityIr {
        label = IrCollections.emptyIfNull(label);
        icon = IrCollections.emptyIfNull(icon);
    }
}
