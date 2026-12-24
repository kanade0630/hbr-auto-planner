package com.hbr.planner.core.damage;

/**
 * One active attack-buff row.
 *
 * @param name           skill name; the exact name {@code 指挥(别改)} marks a command buff
 * @param maxPower       maximum power
 * @param border         skill border
 * @param currentAttr    initial attribute
 * @param moraleFighting morale / fighting spirit bonus
 * @param orb            attack orb level (4% per level)
 * @param skillLevel     skill level
 * @param passive        passive multiplier, {@code 0} is treated as {@code 1}
 * @param layers         layer count, {@code 0} annihilates the row
 * @param isCommand      explicit command flag
 */
public record BuffSkillInput(
        String name,
        double maxPower,
        double border,
        double currentAttr,
        double moraleFighting,
        int orb,
        int skillLevel,
        double passive,
        int layers,
        boolean isCommand) {

    public BuffSkillInput {
        DamageValidation.requireFinite(maxPower, "maxPower");
        DamageValidation.requireFinite(border, "border");
        DamageValidation.requireFinite(currentAttr, "currentAttr");
        DamageValidation.requireFinite(moraleFighting, "moraleFighting");
        DamageValidation.requireFinite(passive, "passive");
        DamageValidation.requireNonNegative(maxPower, "maxPower");
        DamageValidation.requireNonNegative(border, "border");
        DamageValidation.requireNonNegative(orb, "orb");
        DamageValidation.requireNonNegative(skillLevel, "skillLevel");
        DamageValidation.requireNonNegative(layers, "layers");
    }

    /**
     * Returns a copy with another morale / fighting spirit bonus.
     *
     * @throws IllegalArgumentException if the bonus is not finite
     */
    public BuffSkillInput withMoraleFighting(double newMoraleFighting) {
        return new BuffSkillInput(name, maxPower, border, currentAttr, newMoraleFighting, orb, skillLevel, passive,
                layers, isCommand);
    }
}
