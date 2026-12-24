package com.hbr.planner.simulator.spi;

import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnResult;

/** 单回合流程扩展点。 */
public interface TurnFlow {

    TurnResult step(BattleContext ctx, BattleRuntimeState state, TurnDecision decision);
}
