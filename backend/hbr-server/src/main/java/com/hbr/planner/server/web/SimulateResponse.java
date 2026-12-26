package com.hbr.planner.server.web;

import com.hbr.planner.core.score.ScoreResult;
import java.util.List;

/** 模拟响应。 */
public record SimulateResponse(
        List<TurnSimulationRecord> turns,
        BattleStateSnapshot finalState,
        ScoreResult scoreEstimate,
        FloatRiskReport floatRisk) {
}
