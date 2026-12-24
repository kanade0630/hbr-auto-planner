package com.hbr.planner.model.ir;

import java.util.List;
import java.util.Map;

/**
 * 编译后的风格（Style）。
 */
public record CompiledStyle(
        int id,
        String label,
        String characterLabel,
        LocalizedText name,
        LocalizedText description,
        String team,
        String role,
        String tier,
        String weaponType,
        List<String> elements,
        boolean generalized,
        String resonanceLabel,
        String roleAbilityLabel,
        Map<String, Integer> baseParams,
        int statUpPerLimitBreak,
        List<Integer> skillIds,
        List<Integer> passiveIds,
        List<Integer> latentAbilityIds,
        Map<String, Integer> abilityTreeStatTotals) {

    public CompiledStyle {
        label = IrCollections.emptyIfNull(label);
        characterLabel = IrCollections.emptyIfNull(characterLabel);
        team = IrCollections.emptyIfNull(team);
        role = IrCollections.emptyIfNull(role);
        tier = IrCollections.emptyIfNull(tier);
        weaponType = IrCollections.emptyIfNull(weaponType);
        elements = IrCollections.copyList(elements);
        resonanceLabel = IrCollections.emptyIfNull(resonanceLabel);
        roleAbilityLabel = IrCollections.emptyIfNull(roleAbilityLabel);
        baseParams = IrCollections.copyMap(baseParams);
        skillIds = IrCollections.copyList(skillIds);
        passiveIds = IrCollections.copyList(passiveIds);
        latentAbilityIds = IrCollections.copyList(latentAbilityIds);
        abilityTreeStatTotals = IrCollections.copyMap(abilityTreeStatTotals);
    }
}
