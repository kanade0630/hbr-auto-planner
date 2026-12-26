package com.hbr.planner.solver;

import com.hbr.planner.core.prob.DamageRiskSummary;
import com.hbr.planner.core.prob.FloatDistribution;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnResult;

import java.util.List;

/**
 * 排名后的完整排轴候选方案。
 */
public record SolveCandidate(
        int rank,
        double objectiveValue,
        double totalDamage,
        double maxSingleDamage,
        double estimatedScore,
        int totalTurns,
        List<TurnDecision> decisions,
        List<TurnResult> turnResults,
        DamageRiskSummary burstRisk,
        FloatDistribution burstDistribution
) {

    public SolveCandidate {
        decisions = decisions == null ? List.of() : List.copyOf(decisions);
        turnResults = turnResults == null ? List.of() : List.copyOf(turnResults);
    }
}
