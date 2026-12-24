package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 效果生命周期编译产物。
 *
 * @param ignoreResistance 是否无视耐性
 * @param category         效果分类
 * @param limitType        上限类型，为 {@code null} 时取 {@link EffectLimitType#NONE}
 * @param exitCond         退出条件，为 {@code null} 时取 {@link EffectExitCond#NONE}
 * @param exitVal          退出条件参数
 */
public record EffectLifecycleIr(
        boolean ignoreResistance,
        String category,
        EffectLimitType limitType,
        EffectExitCond exitCond,
        List<Integer> exitVal) {

    public EffectLifecycleIr {
        category = IrCollections.emptyIfNull(category);
        limitType = limitType == null ? EffectLimitType.NONE : limitType;
        exitCond = exitCond == null ? EffectExitCond.NONE : exitCond;
        exitVal = IrCollections.copyList(exitVal);
    }
}
