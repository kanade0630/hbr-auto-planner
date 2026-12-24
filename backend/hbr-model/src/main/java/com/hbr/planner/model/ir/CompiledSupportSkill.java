package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 编译后的共鸣（支援）技能。
 *
 * @param timing 触发时机，为 {@code null} 时取 {@link EffectTiming#NONE}
 */
public record CompiledSupportSkill(
        int id,
        String label,
        LocalizedText name,
        LocalizedText description,
        EffectTiming timing,
        String condition,
        List<CompiledSkillPart> parts) {

    public CompiledSupportSkill {
        label = IrCollections.emptyIfNull(label);
        timing = timing == null ? EffectTiming.NONE : timing;
        condition = IrCollections.emptyIfNull(condition);
        parts = IrCollections.copyList(parts);
    }
}
