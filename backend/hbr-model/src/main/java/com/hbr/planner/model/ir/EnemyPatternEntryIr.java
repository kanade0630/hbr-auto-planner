package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 敌方行动模式条目编译产物。
 */
public record EnemyPatternEntryIr(
        int id,
        String phaseGroup,
        int order,
        boolean preemptive,
        boolean once,
        int weight,
        String condition,
        List<Integer> skillIds) {

    public EnemyPatternEntryIr {
        phaseGroup = IrCollections.emptyIfNull(phaseGroup);
        condition = IrCollections.emptyIfNull(condition);
        skillIds = IrCollections.copyList(skillIds);
    }
}
