package com.hbr.planner.server.solve;

import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.solver.SolveResult;
import java.util.List;

/** 对外暴露的求解结果。 */
public record SolveResultDto(
        OptimizationObjective objective,
        int evaluatedTurns,
        long nodesExpanded,
        long elapsedMillis,
        boolean cancelled,
        long finalStateHash,
        String workerThreadName,
        List<SolveCandidateDto> candidates) {

    /** 将求解器结果转换为接口 DTO。 */
    public static SolveResultDto from(SolveResult result) {
        List<SolveCandidateDto> candidates = result.candidates().stream()
                .map(SolveCandidateDto::from)
                .toList();
        return new SolveResultDto(
                result.objective(),
                result.evaluatedTurns(),
                result.nodesExpanded(),
                result.elapsedMillis(),
                result.cancelled(),
                result.finalStateHash(),
                result.workerThreadName(),
                candidates);
    }
}
