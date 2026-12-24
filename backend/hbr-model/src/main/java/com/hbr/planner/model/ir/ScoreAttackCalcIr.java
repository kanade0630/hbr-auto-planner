package com.hbr.planner.model.ir;

/**
 * 积分挑战评分计算参数编译产物。
 */
public record ScoreAttackCalcIr(
        double sbtr,
        double lsbtr,
        int sbnb,
        double tmdc,
        int etc,
        double minTr,
        double maxTr,
        double btcfr,
        double btr,
        int calcVer) {
}
