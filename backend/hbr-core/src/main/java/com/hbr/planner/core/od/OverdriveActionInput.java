package com.hbr.planner.core.od;

/**
 * Input of a single OverDrive action (one skill cast), following the Copy-OD formula.
 *
 * @param origHit           original hit count of the skill (drives the earring coefficient)
 * @param addHit            additional hit count granted by chain orbs / buffs
 * @param fixedOdPercent    flat OD charge of the skill, in percent points
 * @param targets           number of enemies hit (only multiplies the hit charge term)
 * @param earringPercent    full-rank OD earring bonus, in percent points
 * @param odRatePercent     enemy OD gain rate, in percent points
 * @param odRisePercent     global extra OD rise, in percent points
 * @param extraOdRisePercent per-row extra OD rise, in percent points
 * @param resist            enemy resistance: zeroes the hit charge term only
 */
public record OverdriveActionInput(
        int origHit,
        int addHit,
        double fixedOdPercent,
        int targets,
        double earringPercent,
        double odRatePercent,
        double odRisePercent,
        double extraOdRisePercent,
        boolean resist) {

    public OverdriveActionInput {
        OdValidation.requireNonNegative("origHit", origHit);
        OdValidation.requireNonNegative("addHit", addHit);
        OdValidation.requireNonNegative("targets", targets);
        OdValidation.requireNonNegativeFinite("fixedOdPercent", fixedOdPercent);
        OdValidation.requireNonNegativeFinite("earringPercent", earringPercent);
        OdValidation.requireNonNegativeFinite("odRatePercent", odRatePercent);
        OdValidation.requireFinite("odRisePercent", odRisePercent);
        OdValidation.requireFinite("extraOdRisePercent", extraOdRisePercent);
    }

    /**
     * Convenience factory without a per-row extra OD rise.
     */
    public static OverdriveActionInput of(
            int origHit,
            int addHit,
            double fixedOdPercent,
            int targets,
            double earringPercent,
            double odRatePercent,
            double odRisePercent,
            boolean resist) {
        return new OverdriveActionInput(
                origHit,
                addHit,
                fixedOdPercent,
                targets,
                earringPercent,
                odRatePercent,
                odRisePercent,
                0.0,
                resist);
    }
}
