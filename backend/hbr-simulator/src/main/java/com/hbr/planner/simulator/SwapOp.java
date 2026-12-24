package com.hbr.planner.simulator;

/** 前后排交换操作。 */
public record SwapOp(int posA, int posB) {

    public SwapOp {
        if (posA < 0 || posA >= BattleRuntimeState.PARTY_SLOTS
                || posB < 0 || posB >= BattleRuntimeState.PARTY_SLOTS) {
            throw new IllegalArgumentException("交换位置必须位于 0 到 5 之间");
        }
        if (posA == posB) {
            throw new IllegalArgumentException("交换位置不能相同");
        }
    }
}
