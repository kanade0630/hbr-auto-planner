package com.hbr.planner.model.ir;

import java.util.List;
import java.util.Map;

/**
 * 编译后的饰品。
 */
public record CompiledAccessory(
        int id,
        String label,
        LocalizedText name,
        LocalizedText description,
        int rarity,
        int maxLevel,
        String category,
        Map<String, Double> statBonuses,
        List<CompiledPassive> randomPassives,
        List<CompiledSkill> orbSkills) {

    public CompiledAccessory {
        label = IrCollections.emptyIfNull(label);
        category = IrCollections.emptyIfNull(category);
        statBonuses = IrCollections.copyMap(statBonuses);
        randomPassives = IrCollections.copyList(randomPassives);
        orbSkills = IrCollections.copyList(orbSkills);
    }
}
