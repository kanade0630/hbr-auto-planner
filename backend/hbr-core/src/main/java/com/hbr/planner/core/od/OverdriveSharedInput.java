package com.hbr.planner.core.od;

/**
 * Global OverDrive attributes shared by every row of a multi-row calculation.
 *
 * @param targets       number of enemies hit
 * @param odRatePercent enemy OD gain rate, in percent points
 * @param odRisePercent global extra OD rise, in percent points
 */
public record OverdriveSharedInput(int targets, double odRatePercent, double odRisePercent) {

    public OverdriveSharedInput {
        OdValidation.requireNonNegative("targets", targets);
        OdValidation.requireNonNegativeFinite("odRatePercent", odRatePercent);
        OdValidation.requireFinite("odRisePercent", odRisePercent);
    }
}
