package com.hbr.planner.model.ir;

/**
 * 技能消耗修正编译产物。
 */
public record CostModifierIr(int overwriteCost, String overwriteCond) {

    public CostModifierIr {
        overwriteCond = IrCollections.emptyIfNull(overwriteCond);
    }
}
