package com.hbr.planner.server.web;

import com.hbr.planner.simulator.TurnLogEntry;
import java.util.List;

/** 单回合模拟记录。 */
public record TurnSimulationRecord(
        int turnIndex,
        BattleStateSnapshot state,
        List<TurnLogEntry> logs) {
}
