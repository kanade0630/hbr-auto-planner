package com.hbr.planner.server.web;

import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.ProbabilisticMode;
import java.util.List;

/** 模拟请求。 */
public record SimulateRequest(
        BattleSetupRequest setup,
        List<TurnDecisionDto> turns,
        ScoreEstimateOptions scoreOptions,
        FloatProbOptions floatProbOptions,
        IncomingDamageMode incomingDamageMode,
        ProbabilisticMode probabilisticMode) {

    /** 兼容旧版 4 参构造器，默认继承 {@code setup} 的受击伤害与概率求值口径。 */
    public SimulateRequest(
            BattleSetupRequest setup,
            List<TurnDecisionDto> turns,
            ScoreEstimateOptions scoreOptions,
            FloatProbOptions floatProbOptions) {
        this(setup, turns, scoreOptions, floatProbOptions, null, null);
    }

    /** 兼容旧版 5 参构造器，概率求值口径默认继承 {@code setup.probabilisticMode()}。 */
    public SimulateRequest(
            BattleSetupRequest setup,
            List<TurnDecisionDto> turns,
            ScoreEstimateOptions scoreOptions,
            FloatProbOptions floatProbOptions,
            IncomingDamageMode incomingDamageMode) {
        this(setup, turns, scoreOptions, floatProbOptions, incomingDamageMode, null);
    }
}
