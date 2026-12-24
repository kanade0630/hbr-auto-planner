package com.hbr.planner.core.od;

/**
 * Per-row OverDrive attributes of a multi-row calculation.
 *
 * @param origHit            original hit count of the skill
 * @param addHit             additional hit count granted by chain orbs / buffs
 * @param fixedOdPercent     flat OD charge of the skill, in percent points
 * @param earringPercent     earring bonus, in percent points (the panel only allows {@code 0} or {@code 15})
 * @param extraOdRisePercent per-row extra OD rise, in percent points
 * @param resist             enemy resistance
 */
public record OverdriveRowInput(
        int origHit,
        int addHit,
        double fixedOdPercent,
        double earringPercent,
        double extraOdRisePercent,
        boolean resist) {

    /** Earring bonus used by the floating OD panel when the earring toggle is on. */
    public static final double PANEL_EARRING_PERCENT = 15.0;

    public OverdriveRowInput {
        OdValidation.requireNonNegative("origHit", origHit);
        OdValidation.requireNonNegative("addHit", addHit);
        OdValidation.requireNonNegativeFinite("fixedOdPercent", fixedOdPercent);
        OdValidation.requireNonNegativeFinite("earringPercent", earringPercent);
        OdValidation.requireFinite("extraOdRisePercent", extraOdRisePercent);
    }

    /**
     * Builds a row from the boolean earring toggle of the floating OD panel.
     *
     * @param earringEnabled {@code true} maps to {@code 15%}, {@code false} maps to {@code 0%}
     */
    public static OverdriveRowInput withEarringToggle(
            int origHit,
            int addHit,
            double fixedOdPercent,
            boolean earringEnabled,
            double extraOdRisePercent,
            boolean resist) {
        return new OverdriveRowInput(
                origHit,
                addHit,
                fixedOdPercent,
                earringEnabled ? PANEL_EARRING_PERCENT : 0.0,
                extraOdRisePercent,
                resist);
    }
}
