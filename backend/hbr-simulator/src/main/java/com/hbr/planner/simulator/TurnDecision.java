package com.hbr.planner.simulator;

import java.util.List;
import java.util.Objects;

/** 一回合的完整决策。 */
public record TurnDecision(
        int preOdLevel,
        List<SwapOp> swaps,
        List<ActionChoice> actions,
        int postOdLevel) {

    private static final TurnDecision EMPTY = new TurnDecision(0, List.of(), List.of(), 0);

    public TurnDecision {
        if (preOdLevel < 0 || postOdLevel < 0) {
            throw new IllegalArgumentException("OD 等级不得为负数");
        }
        swaps = List.copyOf(Objects.requireNonNull(swaps, "swaps must not be null"));
        actions = List.copyOf(Objects.requireNonNull(actions, "actions must not be null"));
        if (actions.size() > BattleRuntimeState.FRONT_SLOTS) {
            throw new IllegalArgumentException("单回合行动数不得超过 3");
        }
    }

    /** 返回空决策。 */
    public static TurnDecision empty() {
        return EMPTY;
    }
}
