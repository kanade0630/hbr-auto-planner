package com.hbr.planner.core.hit;

/**
 * OverDrive attributes of a single attack resolution.
 *
 * @param fixedOdPercent      flat OD charge of the skill, in percent points
 * @param targets             number of enemies hit
 * @param earringPercent      OD earring bonus, in percent points
 * @param odRatePercent       enemy OD gain rate, in percent points
 * @param odRisePercent       global extra OD rise, in percent points
 * @param extraOdRisePercent  per-action extra OD rise, in percent points
 * @param resist              enemy resistance: zeroes the hit charge term only
 */
public record AttackOdParams(
        double fixedOdPercent,
        int targets,
        double earringPercent,
        double odRatePercent,
        double odRisePercent,
        double extraOdRisePercent,
        boolean resist) {

    /** Neutral OD parameters: no flat charge, a single target and no earring / rise bonus. */
    public static final AttackOdParams DEFAULT = new AttackOdParams(0.0, 1, 0.0, 100.0, 0.0, 0.0, false);

    public AttackOdParams {
        HitValidation.requireNonNegative("targets", targets);
        HitValidation.requireNonNegativeFinite("fixedOdPercent", fixedOdPercent);
        HitValidation.requireNonNegativeFinite("earringPercent", earringPercent);
        HitValidation.requireNonNegativeFinite("odRatePercent", odRatePercent);
        HitValidation.requireFinite("odRisePercent", odRisePercent);
        HitValidation.requireFinite("extraOdRisePercent", extraOdRisePercent);
    }
}
