package com.hbr.planner.core.od;

import java.util.List;

/**
 * Result of the per-turn OverDrive gauge evolution.
 *
 * @param mode           gauge mode used for the simulation
 * @param turns          per-turn snapshots in chronological order
 * @param finalOdAssist  uncapped gauge value after the last turn ({@code 0} for an empty plan)
 * @param finalOdCapped  capped gauge value after the last turn ({@code 0} for an empty plan)
 */
public record OdGaugeSimulationResult(
        OdGaugeMode mode,
        List<OdTurnSnapshot> turns,
        double finalOdAssist,
        double finalOdCapped) {

    public OdGaugeSimulationResult {
        OdValidation.requireNonNull("mode", mode);
        turns = OdValidation.copyOfNonNull("turns", turns);
    }
}
