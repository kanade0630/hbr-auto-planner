package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 积分挑战词条编译产物。
 */
public record ScoreAttackRuleIr(
        int id,
        String label,
        LocalizedText name,
        LocalizedText description,
        String ruleType,
        String target,
        int grade,
        int interval,
        int term,
        int arg,
        int arg2,
        List<EffectTiming> timings,
        List<CompiledSkillPart> parts) {

    public ScoreAttackRuleIr {
        label = IrCollections.emptyIfNull(label);
        ruleType = IrCollections.emptyIfNull(ruleType);
        target = IrCollections.emptyIfNull(target);
        timings = IrCollections.copyList(timings);
        parts = IrCollections.copyList(parts);
    }
}
