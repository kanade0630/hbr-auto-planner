package com.hbr.planner.simulator;

/** 回合日志条目。 */
public sealed interface TurnLogEntry permits ActionLog, TurnEventLog {
}
