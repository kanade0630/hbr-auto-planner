package com.hbr.planner.simulator.spi;

import com.hbr.planner.simulator.ActionLog;

/** 行动结算结果。 */
public record ActionOutcome(
        boolean valid,
        String reason,
        ActionLog log,
        double totalDamage,
        boolean dpBroken,
        boolean enemyDefeated) {

    public ActionOutcome {
        reason = reason == null ? "" : reason;
    }
}
