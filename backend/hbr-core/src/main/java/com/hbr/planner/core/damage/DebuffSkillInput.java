package com.hbr.planner.core.damage;

/**
 * One active defence-down or weakness row.
 *
 * @param name          skill name
 * @param maxPower      maximum power
 * @param minPower      minimum power
 * @param border        skill border
 * @param currentAttr   initial attribute
 * @param moraleDebuffs morale bonus
 * @param orb           orb level (2% per level)
 * @param skillLevel    skill level
 * @param passive       passive multiplier, {@code 0} is treated as {@code 1}
 * @param layers        layer count, {@code 0} annihilates the row
 */
public record DebuffSkillInput(
        String name,
        double maxPower,
        double minPower,
        double border,
        double currentAttr,
        double moraleDebuffs,
        int orb,
        int skillLevel,
        double passive,
        int layers) {

    public DebuffSkillInput {
        DamageValidation.requireFinite(maxPower, "maxPower");
        DamageValidation.requireFinite(minPower, "minPower");
        DamageValidation.requireFinite(border, "border");
        DamageValidation.requireFinite(currentAttr, "currentAttr");
        DamageValidation.requireFinite(moraleDebuffs, "moraleDebuffs");
        DamageValidation.requireFinite(passive, "passive");
        DamageValidation.requireNonNegative(maxPower, "maxPower");
        DamageValidation.requireNonNegative(minPower, "minPower");
        DamageValidation.requireNonNegative(border, "border");
        DamageValidation.requireNonNegative(orb, "orb");
        DamageValidation.requireNonNegative(skillLevel, "skillLevel");
        DamageValidation.requireNonNegative(layers, "layers");
    }

    /**
     * Returns a copy with another morale bonus.
     *
     * @throws IllegalArgumentException if the bonus is not finite
     */
    public DebuffSkillInput withMoraleDebuffs(double newMoraleDebuffs) {
        return new DebuffSkillInput(name, maxPower, minPower, border, currentAttr, newMoraleDebuffs, orb, skillLevel,
                passive, layers);
    }
}
