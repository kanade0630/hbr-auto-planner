package com.hbr.planner.simulator.spi;

import com.hbr.planner.model.ir.EffectExitCond;
import java.util.Objects;

/** 状态施加参数。 */
public record StatusApplication(
        int statusId,
        String statusLabel,
        double value,
        int remaining,
        int ownerIndex,
        int targetIndex,
        boolean passive,
        EffectExitCond exitCond,
        String limitCategory) {

    public StatusApplication {
        statusLabel = statusLabel == null ? "" : statusLabel;
        limitCategory = limitCategory == null ? "" : limitCategory;
        Objects.requireNonNull(exitCond, "exitCond must not be null");
    }
}
