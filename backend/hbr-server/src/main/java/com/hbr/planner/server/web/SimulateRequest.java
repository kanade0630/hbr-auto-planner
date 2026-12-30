package com.hbr.planner.server.web;

import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.simulator.IncomingDamageMode;
import java.util.List;

/** 模拟请求。 */
public record SimulateRequest(
        BattleSetupRequest setup,
        List<TurnDecisionDto> turns,
        ScoreEstimateOptions scoreOptions,
        FloatProbOptions floatProbOptions,
        IncomingDamageMode incomingDamageMode) {

    /** 兼容旧版 4 参构造器，默认继承 {@code setup.incomingDamageMode()} 或均伤口径。 */
    public SimulateRequest(
            BattleSetupRequest setup,
            List<TurnDecisionDto> turns,
            ScoreEstimateOptions scoreOptions,
            FloatProbOptions floatProbOptions) {
        this(setup, turns, scoreOptions, floatProbOptions, null);
    }
}
