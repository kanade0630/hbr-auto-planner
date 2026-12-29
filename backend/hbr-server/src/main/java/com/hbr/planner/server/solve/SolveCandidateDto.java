package com.hbr.planner.server.solve;

import com.hbr.planner.core.prob.DamageRiskSummary;
import com.hbr.planner.core.prob.FloatDistribution;
import com.hbr.planner.server.web.BattleStateSnapshot;
import com.hbr.planner.server.web.TurnDecisionDto;
import com.hbr.planner.server.web.TurnSimulationRecord;
import com.hbr.planner.solver.SolveCandidate;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnResult;
import java.util.ArrayList;
import java.util.List;

/** 对外暴露的单个排轴候选方案。 */
public record SolveCandidateDto(
        int rank,
        Double objectiveValue,
        Double totalDamage,
        Double maxSingleDamage,
        Double estimatedScore,
        int totalTurns,
        List<TurnDecisionDto> decisions,
        List<TurnSimulationRecord> turnResults,
        DamageRiskSummary burstRisk,
        FloatDistribution burstDistribution) {

    /** 将求解器候选结果转换为接口 DTO。 */
    public static SolveCandidateDto from(SolveCandidate candidate) {
        List<TurnDecisionDto> decisions = new ArrayList<>();
        for (TurnDecision decision : candidate.decisions()) {
            decisions.add(new TurnDecisionDto(
                    decision.preOdLevel(),
                    decision.swaps(),
                    decision.actions(),
                    decision.postOdLevel(),
                    decision.roleAbilityActivations()));
        }
        List<TurnSimulationRecord> turnResults = new ArrayList<>();
        int turnIndex = 0;
        for (TurnResult result : candidate.turnResults()) {
            turnResults.add(new TurnSimulationRecord(
                    turnIndex++,
                    BattleStateSnapshot.from(result.state()),
                    result.log()));
        }
        return new SolveCandidateDto(
                candidate.rank(),
                finiteOrNull(candidate.objectiveValue()),
                finiteOrNull(candidate.totalDamage()),
                finiteOrNull(candidate.maxSingleDamage()),
                finiteOrNull(candidate.estimatedScore()),
                candidate.totalTurns(),
                List.copyOf(decisions),
                List.copyOf(turnResults),
                candidate.burstRisk(),
                candidate.burstDistribution());
    }

    private static Double finiteOrNull(double value) {
        return Double.isFinite(value) ? value : null;
    }
}
