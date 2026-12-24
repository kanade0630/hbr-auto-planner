package com.hbr.planner.model.ir;

/**
 * 特殊状态编译产物。
 */
public record SpecialStatusIr(
        int id,
        int typeId,
        String label,
        String type,
        String positiveType,
        String category,
        String limitCategory,
        boolean removeBuff,
        boolean removeDebuff,
        boolean debuffGuard,
        boolean iconElement,
        boolean showIconFromPassive,
        boolean forcedOne) {

    public SpecialStatusIr {
        label = IrCollections.emptyIfNull(label);
        type = IrCollections.emptyIfNull(type);
        positiveType = IrCollections.emptyIfNull(positiveType);
        category = IrCollections.emptyIfNull(category);
        limitCategory = IrCollections.emptyIfNull(limitCategory);
    }
}
