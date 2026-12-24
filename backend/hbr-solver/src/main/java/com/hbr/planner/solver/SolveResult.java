package com.hbr.planner.solver;

import com.hbr.planner.model.OptimizationObjective;

/**
 * Immutable rotation solve result.
 */
public record SolveResult(
        OptimizationObjective objective,
        int evaluatedTurns,
        long finalStateHash,
        String workerThreadName) {
}
