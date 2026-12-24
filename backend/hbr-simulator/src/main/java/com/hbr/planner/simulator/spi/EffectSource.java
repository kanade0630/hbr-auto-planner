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
        boolean fromPassive) {

    public EffectSource {
        Objects.requireNonNull(timing, "timing must not be null");
    }
}
