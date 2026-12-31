package com.hbr.planner.simulator.spi;

import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.simulator.StatusCatalog;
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
        String limitCategory,
        int elementMask) {

    /** 兼容旧版 9 参数构造器，状态属性掩码默认为无属性。 */
    public StatusApplication(
            int statusId,
            String statusLabel,
            double value,
            int remaining,
            int ownerIndex,
            int targetIndex,
            boolean passive,
            EffectExitCond exitCond,
            String limitCategory) {
        this(statusId, statusLabel, value, remaining, ownerIndex, targetIndex, passive, exitCond, limitCategory,
                StatusCatalog.ELEMENT_NONE);
    }

    public StatusApplication {
        statusLabel = statusLabel == null ? "" : statusLabel;
        limitCategory = limitCategory == null ? "" : limitCategory;
        Objects.requireNonNull(exitCond, "exitCond must not be null");
        elementMask = elementMask & StatusCatalog.ELEMENT_ALL_MASK;
    }
}
