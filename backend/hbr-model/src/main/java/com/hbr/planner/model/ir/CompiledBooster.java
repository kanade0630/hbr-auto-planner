package com.hbr.planner.model.ir;

import java.util.Map;

/**
 * 编译后的增幅器。
 */
public record CompiledBooster(
        int id,
        String label,
        LocalizedText name,
        int slotCount,
        Map<String, Double> statBonuses) {

    public CompiledBooster {
        label = IrCollections.emptyIfNull(label);
        statBonuses = IrCollections.copyMap(statBonuses);
    }
}
