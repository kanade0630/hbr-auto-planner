package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 有状态机制审计条目。
 */
public record StatefulMechanicEntry(
        String skillType,
        String category,
        String description,
        List<String> sampleSkillLabels) {

    public StatefulMechanicEntry {
        skillType = IrCollections.emptyIfNull(skillType);
        category = IrCollections.emptyIfNull(category);
        description = IrCollections.emptyIfNull(description);
        sampleSkillLabels = IrCollections.copyList(sampleSkillLabels);
    }
}
