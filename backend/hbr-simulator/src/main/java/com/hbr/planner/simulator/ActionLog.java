package com.hbr.planner.simulator;

/** 行动结算日志。 */
public record ActionLog(
        int memberIndex,
        int skillId,
        int targetIndex,
        double damage,
        double dpDelta,
        double hpDelta,
        double breakRateAfter,
        double odDelta,
        int spBefore,
        int spAfter,
        String note) implements TurnLogEntry {

    public ActionLog {
        note = note == null ? "" : note;
    }
}
