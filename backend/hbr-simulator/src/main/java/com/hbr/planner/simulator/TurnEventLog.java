package com.hbr.planner.simulator;

/** 回合阶段事件日志。 */
public record TurnEventLog(
        String phase,
        int turn,
        int subTurn,
        TurnKind turnKind,
        String message) implements TurnLogEntry {

    public TurnEventLog {
        phase = phase == null ? "" : phase;
        message = message == null ? "" : message;
        java.util.Objects.requireNonNull(turnKind, "turnKind must not be null");
    }
}
