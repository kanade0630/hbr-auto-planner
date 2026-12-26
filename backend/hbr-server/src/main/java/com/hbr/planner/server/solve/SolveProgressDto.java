package com.hbr.planner.server.solve;

import com.hbr.planner.solver.SolveProgress;

/** 对外暴露的求解进度，非有限浮点数会被清洗为 null。 */
public record SolveProgressDto(
        String jobId,
        SolveJobStatus status,
        int currentTurn,
        int targetTurns,
        long nodesExpanded,
        Double bestObjectiveValue,
        Double bestDamage,
        long elapsedMillis) {

    /** 从求解器进度构建接口对象。 */
    public static SolveProgressDto from(String jobId, SolveJobStatus status, SolveProgress progress) {
        return new SolveProgressDto(
                jobId,
                status,
                progress.currentTurn(),
                progress.targetTurns(),
                progress.nodesExpanded(),
                finiteOrNull(progress.bestObjectiveValue()),
                finiteOrNull(progress.bestDamage()),
                progress.elapsedMillis());
    }

    private static Double finiteOrNull(double value) {
        return Double.isFinite(value) ? value : null;
    }
}
