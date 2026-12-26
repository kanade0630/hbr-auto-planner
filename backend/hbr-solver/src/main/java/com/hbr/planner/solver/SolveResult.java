package com.hbr.planner.solver;

import com.hbr.planner.model.OptimizationObjective;

import java.util.List;

/**
 * 排轴求解结果。
 */
public record SolveResult(
        OptimizationObjective objective,
        int evaluatedTurns,
        long nodesExpanded,
        long elapsedMillis,
        boolean cancelled,
        long finalStateHash,
        String workerThreadName,
        List<SolveCandidate> candidates
) {

    public SolveResult {
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
    }
}
