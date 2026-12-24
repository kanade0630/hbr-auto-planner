package com.hbr.planner.model.ir;

import java.util.Map;

/**
 * 编译后的芯片。
 */
public record CompiledChip(
        int id,
        String label,
        LocalizedText name,
        int rarity,
        Map<String, Double> statBonuses) {

    public CompiledChip {
        label = IrCollections.emptyIfNull(label);
        statBonuses = IrCollections.copyMap(statBonuses);
    }
}
