package com.hbr.planner.solver;

import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.simulator.BattleContext;
import java.util.Objects;

/**
 * Immutable rotation solve request.
 */
public record SolveRequest(BattleContext context, OptimizationObjective objective, int targetTurns) {

    public SolveRequest {
        Objects.requireNonNull(context, "context must not be null");
        Objects.requireNonNull(objective, "objective must not be null");
        if (targetTurns <= 0) {
            throw new IllegalArgumentException("targetTurns must be positive: " + targetTurns);
        }
    }
}
