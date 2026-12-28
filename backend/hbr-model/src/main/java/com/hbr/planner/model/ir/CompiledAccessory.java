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
        List<CompiledSkill> orbSkills,
        List<CompiledPassive> fixedPassives,
        List<ConditionalStatBonus> conditionalStatBonuses) {

    /**
     * 向后兼容的 10 参数构造器，固定被动与条件属性加成默认为空列表。
     */
    public CompiledAccessory(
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
        this(id, label, name, description, rarity, maxLevel, category, statBonuses,
                randomPassives, orbSkills, List.of(), List.of());
    }

    public CompiledAccessory {
        label = IrCollections.emptyIfNull(label);
        category = IrCollections.emptyIfNull(category);
        statBonuses = IrCollections.copyMap(statBonuses);
        randomPassives = IrCollections.copyList(randomPassives);
        orbSkills = IrCollections.copyList(orbSkills);
        fixedPassives = IrCollections.copyList(fixedPassives);
        conditionalStatBonuses = IrCollections.copyList(conditionalStatBonuses);
    }
}
