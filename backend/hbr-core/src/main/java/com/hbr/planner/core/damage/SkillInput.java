package com.hbr.planner.core.damage;

/**
 * Input of the main damage skill.
 *
 * @param maxPower        level-1 maximum power
 * @param skillLevel      skill level (0 keeps the raw scaling factors below 1)
 * @param baseDiff        skill border difference
 * @param currentWeighted weighted white value of the attacker
 * @param whiteBonus      morale / fighting spirit / disaster / -100 correction bonus
 * @param enemyAttr       enemy border
 * @param isCrit          whether the hit crits (adds +50 to the attribute difference)
 * @param orb             damage orb level (2% per level)
 * @param deviation       bias multiplier
 * @param token           token multiplier
 * @param special         skill specific multiplier
 */
public record SkillInput(
        double maxPower,
        int skillLevel,
        double baseDiff,
        double currentWeighted,
        double whiteBonus,
        double enemyAttr,
        boolean isCrit,
        int orb,
        double deviation,
        double token,
        double special) {

    public SkillInput {
        DamageValidation.requireFinite(maxPower, "maxPower");
        DamageValidation.requireFinite(baseDiff, "baseDiff");
        DamageValidation.requireFinite(currentWeighted, "currentWeighted");
        DamageValidation.requireFinite(whiteBonus, "whiteBonus");
        DamageValidation.requireFinite(enemyAttr, "enemyAttr");
        DamageValidation.requireFinite(deviation, "deviation");
        DamageValidation.requireFinite(token, "token");
        DamageValidation.requireFinite(special, "special");
        DamageValidation.requireNonNegative(maxPower, "maxPower");
        DamageValidation.requireNonNegative(baseDiff, "baseDiff");
        DamageValidation.requireNonNegative(skillLevel, "skillLevel");
        DamageValidation.requireNonNegative(orb, "orb");
    }

    /**
     * Returns a copy with another white-value bonus.
     *
     * @throws IllegalArgumentException if the bonus is not finite
     */
    public SkillInput withWhiteBonus(double newWhiteBonus) {
        return new SkillInput(maxPower, skillLevel, baseDiff, currentWeighted, newWhiteBonus, enemyAttr, isCrit, orb,
                deviation, token, special);
    }
}
