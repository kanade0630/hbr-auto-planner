package com.hbr.planner.core.od;

/**
 * OD activation level parsed from a round label.
 *
 * @param odLevel  activated OD level ({@code 0} when the label carries no OD marker)
 * @param inOdTurn {@code true} when the label marks a turn that already sits inside an OD window
 */
public record OdTurnLabel(int odLevel, boolean inOdTurn) {

    public OdTurnLabel {
        OdValidation.requireNonNegative("odLevel", odLevel);
    }
}
