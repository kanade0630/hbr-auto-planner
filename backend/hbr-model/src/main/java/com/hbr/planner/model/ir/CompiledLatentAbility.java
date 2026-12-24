package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 编译后的潜能能力。
 *
 * @param timing 触发时机，为 {@code null} 时取 {@link EffectTiming#NONE}
 */
public record CompiledLatentAbility(
        int id,
        String label,
        String styleLabel,
        LocalizedText name,
        LocalizedText description,
        EffectTiming timing,
        String condition,
        int limit,
        List<CompiledSkillPart> parts) {

    public CompiledLatentAbility {
        label = IrCollections.emptyIfNull(label);
        styleLabel = IrCollections.emptyIfNull(styleLabel);
        timing = timing == null ? EffectTiming.NONE : timing;
        condition = IrCollections.emptyIfNull(condition);
        parts = IrCollections.copyList(parts);
    }
}
