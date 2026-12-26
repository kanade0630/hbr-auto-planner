package com.hbr.planner.solver;

/**
 * 搜索进度快照。
 */
public record SolveProgress(
        int currentTurn,
        int targetTurns,
        long nodesExpanded,
        double bestObjectiveValue,
        double bestDamage,
        long elapsedMillis
) {
}
