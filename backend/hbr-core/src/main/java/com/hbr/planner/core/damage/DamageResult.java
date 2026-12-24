package com.hbr.planner.core.damage;

import java.util.List;

/**
 * Result of a single damage evaluation.
 *
 * @param skillPower         main skill power breakdown
 * @param equipAtk           equipment attack bonus in percent
 * @param atkFactor          attack zone factor (averaged across bodies in multi-body mode)
 * @param defFactor          defence zone factor (averaged across bodies in multi-body mode)
 * @param weaknessFactor     weakness zone factor (averaged across bodies in multi-body mode)
 * @param critFactor         critical damage zone factor
 * @param preAttenuation     damage before attenuation (averaged across bodies in multi-body mode)
 * @param postAttenuation    damage after attenuation (averaged across bodies in multi-body mode)
 * @param displayedDamage    floored post-attenuation damage
 * @param attenuationApplied whether the pre-attenuation damage exceeded the attenuation threshold
 * @param bodyResults        per-body breakdowns, empty in single-body mode
 */
public record DamageResult(
        SkillPowerResult skillPower,
        double equipAtk,
        double atkFactor,
        double defFactor,
        double weaknessFactor,
        double critFactor,
        double preAttenuation,
        double postAttenuation,
        long displayedDamage,
        boolean attenuationApplied,
        List<BodyDamageResult> bodyResults) {

    public DamageResult {
        DamageValidation.requireNonNull(skillPower, "skillPower");
        bodyResults = DamageValidation.immutableCopy(bodyResults, "bodyResults");
    }
}
