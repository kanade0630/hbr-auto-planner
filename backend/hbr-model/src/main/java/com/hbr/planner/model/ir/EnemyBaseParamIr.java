package com.hbr.planner.model.ir;

/**
 * 敌方基础参数编译产物。
 */
public record EnemyBaseParamIr(
        long dp,
        long hp,
        int paramBorder,
        double atkRate,
        int destructionRatePerHit,
        int maxDestructionRate,
        int initialDestructionRate,
        int breakDownTurn,
        int odRate,
        int paramDef,
        int paramDiffRate) {
}
