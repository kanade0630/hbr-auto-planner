package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 积分挑战超越（OverDrive）覆写编译产物。
 */
public record ScoreAttackOdOverrideIr(
        boolean exMode,
        List<Double> odDamageMultipliers,
        List<Integer> odSpRecovery,
        List<Integer> odTurnCounts,
        int maxOdLevel) {

    public ScoreAttackOdOverrideIr {
        odDamageMultipliers = IrCollections.copyList(odDamageMultipliers);
        odSpRecovery = IrCollections.copyList(odSpRecovery);
        odTurnCounts = IrCollections.copyList(odTurnCounts);
    }
}
