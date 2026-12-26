package com.hbr.planner.server.web;

import com.hbr.planner.server.battle.BattleSetupRequest;
import java.util.List;

/** 模拟请求。 */
public record SimulateRequest(
        BattleSetupRequest setup,
        List<TurnDecisionDto> turns,
        ScoreEstimateOptions scoreOptions,
        FloatProbOptions floatProbOptions) {
}
