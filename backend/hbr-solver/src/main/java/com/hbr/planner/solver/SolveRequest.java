package com.hbr.planner.solver;

import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.simulator.BattleContext;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 一次排轴求解请求。
 */
public record SolveRequest(
        BattleContext context,
        SolveOptions options,
        AtomicBoolean cancelFlag,
        SolveProgressListener progressListener
) {

    public SolveRequest {
        if (context == null) {
            throw new IllegalArgumentException("战斗上下文不能为空");
        }
        if (options == null) {
            throw new IllegalArgumentException("搜索参数不能为空");
        }
        if (cancelFlag == null) {
            cancelFlag = new AtomicBoolean(false);
        }
    }

    /**
     * 使用默认参数创建请求。
     */
    public SolveRequest(BattleContext context, OptimizationObjective objective, int targetTurns) {
        this(context, SolveOptions.defaults(objective, targetTurns), new AtomicBoolean(false), null);
    }

    public OptimizationObjective objective() {
        return options.objective();
    }

    public int targetTurns() {
        return options.targetTurns();
    }
}
