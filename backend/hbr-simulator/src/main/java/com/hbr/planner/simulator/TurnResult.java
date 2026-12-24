package com.hbr.planner.simulator;

import java.util.List;
import java.util.Objects;

/** 单回合模拟结果。 */
public record TurnResult(BattleRuntimeState state, List<TurnLogEntry> log) {

    public TurnResult {
        Objects.requireNonNull(state, "state must not be null");
        log = List.copyOf(Objects.requireNonNull(log, "log must not be null"));
    }
}
