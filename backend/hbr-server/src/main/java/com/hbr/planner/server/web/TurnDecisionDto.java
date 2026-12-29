package com.hbr.planner.server.web;

import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.SwapOp;
import java.util.List;

/** 回合决策 DTO。 */
public record TurnDecisionDto(
        Integer preOdLevel,
        List<SwapOp> swaps,
        List<ActionChoice> actions,
        Integer postOdLevel,
        List<Integer> roleAbilityActivations) {

    /** 兼容旧版 4 参构造器，默认不指定职能能力触发列表。 */
    public TurnDecisionDto(
            Integer preOdLevel,
            List<SwapOp> swaps,
            List<ActionChoice> actions,
            Integer postOdLevel) {
        this(preOdLevel, swaps, actions, postOdLevel, null);
    }
}
