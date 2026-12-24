package com.hbr.planner.core.od;

import java.util.List;

/**
 * Input of the per-turn OverDrive gauge evolution.
 *
 * @param mode              gauge mode (cap, maximum OD level, per-level cost)
 * @param defaultPassiveOd  global default passive OD, applied on the first turn only
 * @param turns             turns in chronological order
 */
public record OdTurnPlanInput(OdGaugeMode mode, double defaultPassiveOd, List<OdTurnInput> turns) {

    public OdTurnPlanInput {
        OdValidation.requireNonNull("mode", mode);
        OdValidation.requireFinite("defaultPassiveOd", defaultPassiveOd);
        turns = OdValidation.copyOfNonNull("turns", turns);
    }
}
