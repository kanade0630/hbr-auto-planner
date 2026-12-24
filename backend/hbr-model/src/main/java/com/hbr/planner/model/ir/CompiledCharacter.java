package com.hbr.planner.model.ir;

import java.util.List;
import java.util.Map;

/**
 * 编译后的角色。
 */
public record CompiledCharacter(
        int id,
        String label,
        LocalizedText name,
        String team,
        int minLevel,
        int maxLevel,
        Map<String, List<Integer>> baseParamRanges,
        int reincarnationCount,
        List<CompiledSkill> masterSkills,
        List<CompiledPassive> masterPassives) {

    public CompiledCharacter {
        label = IrCollections.emptyIfNull(label);
        team = IrCollections.emptyIfNull(team);
        baseParamRanges = IrCollections.copyNestedIntListMap(baseParamRanges);
        masterSkills = IrCollections.copyList(masterSkills);
        masterPassives = IrCollections.copyList(masterPassives);
    }
}
