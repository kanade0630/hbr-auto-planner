package com.hbr.planner.server.web;

import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.SwapOp;
import java.util.List;

/** 回合决策 DTO。 */
public record TurnDecisionDto(
        Integer preOdLevel,
        List<SwapOp> swaps,
        List<ActionChoice> actions,
        Integer postOdLevel) {
}
