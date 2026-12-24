package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 编译后的被动技能。
 *
 * @param timing             触发时机，为 {@code null} 时取 {@link EffectTiming#NONE}
 * @param requiredLimitBreak 需求的界限突破数
 */
public record CompiledPassive(
        int id,
        String label,
        LocalizedText name,
        LocalizedText description,
        EffectTiming timing,
        String condition,
        int activationRate,
        int limit,
        int requiredLimitBreak,
        String cardForm,
        List<CompiledSkillPart> parts) {

    public CompiledPassive {
        label = IrCollections.emptyIfNull(label);
        timing = timing == null ? EffectTiming.NONE : timing;
        condition = IrCollections.emptyIfNull(condition);
        cardForm = IrCollections.emptyIfNull(cardForm);
        parts = IrCollections.copyList(parts);
    }
}
