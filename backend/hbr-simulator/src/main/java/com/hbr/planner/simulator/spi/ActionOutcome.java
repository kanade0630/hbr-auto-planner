package com.hbr.planner.simulator.spi;

import com.hbr.planner.simulator.ActionLog;

/** 行动结算结果。 */
public record ActionOutcome(
        boolean valid,
        String reason,
        ActionLog log,
        double totalDamage,
        boolean dpBroken,
        boolean enemyDefeated,
        int dpBrokenCount) {

    /** 兼容旧版 6 参数构造器，{@code dpBrokenCount} 按 {@code dpBroken ? 1 : 0} 推导。 */
    public ActionOutcome(
            boolean valid,
            String reason,
            ActionLog log,
            double totalDamage,
            boolean dpBroken,
            boolean enemyDefeated) {
        this(valid, reason, log, totalDamage, dpBroken, enemyDefeated, dpBroken ? 1 : 0);
    }

    public ActionOutcome {
        reason = reason == null ? "" : reason;
        dpBrokenCount = Math.max(0, dpBrokenCount);
    }
}
