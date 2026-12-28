package com.hbr.planner.simulator.spi;

import com.hbr.planner.model.ir.EffectTiming;
import java.util.Objects;

/** 效果来源描述。 */
public record EffectSource(
        int ownerIndex,
        int skillId,
        int skillLevel,
        int targetIndex,
        EffectTiming timing,
        boolean fromPassive,
        String selectedElement) {

    public EffectSource {
        Objects.requireNonNull(timing, "timing must not be null");
        selectedElement = selectedElement == null ? "" : selectedElement;
    }

    /** 兼容既有 6 参数构造器，选取属性默认为空串。 */
    public EffectSource(
            int ownerIndex,
            int skillId,
            int skillLevel,
            int targetIndex,
            EffectTiming timing,
            boolean fromPassive) {
        this(ownerIndex, skillId, skillLevel, targetIndex, timing, fromPassive, "");
    }
}
