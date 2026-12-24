package com.hbr.planner.core.od;

/**
 * Gauge state after settling a single turn.
 *
 * @param turnIndex         zero-based turn index
 * @param activatedOdLevel  OD level activated on this turn
 * @param inOdTurn          whether the turn sat inside an OD window
 * @param odCost            OD deducted by the activation ({@code 0} when nothing was deducted)
 * @param turnGain          total OD gained during the turn, including the first-turn passive bonus
 * @param odAssist          uncapped gauge value after the turn
 * @param odCapped          gauge value clamped to {@link OdGaugeMode#maxCap()}
 */
public record OdTurnSnapshot(
        int turnIndex,
        int activatedOdLevel,
        boolean inOdTurn,
        double odCost,
        double turnGain,
        double odAssist,
        double odCapped) {
}
