package com.hbr.planner.model.ir;

/**
 * 敌方血条编译产物。
 */
public record EnemyBarIr(String kind, long value, String groupLabel, boolean inherit) {

    public EnemyBarIr {
        kind = IrCollections.emptyIfNull(kind);
        groupLabel = IrCollections.emptyIfNull(groupLabel);
    }
}
