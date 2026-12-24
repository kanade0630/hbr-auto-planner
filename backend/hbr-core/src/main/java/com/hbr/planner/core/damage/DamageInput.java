package com.hbr.planner.core.damage;

import com.hbr.planner.model.BattleMode;
import java.util.List;

/**
 * Full input of a single damage evaluation.
 *
 * @param skill             main damage skill
 * @param buffs             active attack-buff rows (ignored in multi-body mode)
 * @param passiveAtk        passive attack bonus in percent
 * @param equipment         equipment attack bonus
 * @param debuffs           active defence-down rows (ignored in multi-body mode)
 * @param passiveDef        passive defence-down bonus in percent
 * @param weaknesses        weakness rows (ignored in multi-body mode)
 * @param weaponWeak        weapon weakness as a decimal multiplier
 * @param elementWeak       element weakness as a decimal multiplier
 * @param critDamage        structured critical damage zone
 * @param chainMul          chain multiplier
 * @param breakMul          break multiplier as a decimal (300% is {@code 3.0})
 * @param odMul             overdrive multiplier
 * @param floatVal          random float multiplier
 * @param battleMode        battle mode selecting the attenuation curve
 * @param attenuationConfig attenuation constants
 * @param hideWhiteBonus    when true, white-value bonuses are treated as zero
 * @param bodies            per-body skill rows; an empty list selects single-body mode
 */
public record DamageInput(
        SkillInput skill,
        List<BuffSkillInput> buffs,
        double passiveAtk,
        EquipmentConfig equipment,
        List<DebuffSkillInput> debuffs,
        double passiveDef,
        List<DebuffSkillInput> weaknesses,
        double weaponWeak,
        double elementWeak,
        CritDamageConfig critDamage,
        double chainMul,
        double breakMul,
        double odMul,
        double floatVal,
        BattleMode battleMode,
        AttenuationConfig attenuationConfig,
        boolean hideWhiteBonus,
        List<BodyInput> bodies) {

    public DamageInput {
        DamageValidation.requireNonNull(skill, "skill");
        DamageValidation.requireNonNull(equipment, "equipment");
        DamageValidation.requireNonNull(critDamage, "critDamage");
        DamageValidation.requireNonNull(battleMode, "battleMode");
        DamageValidation.requireNonNull(attenuationConfig, "attenuationConfig");
        DamageValidation.requireFinite(passiveAtk, "passiveAtk");
        DamageValidation.requireFinite(passiveDef, "passiveDef");
        DamageValidation.requireFinite(weaponWeak, "weaponWeak");
        DamageValidation.requireFinite(elementWeak, "elementWeak");
        DamageValidation.requireFinite(chainMul, "chainMul");
        DamageValidation.requireFinite(breakMul, "breakMul");
        DamageValidation.requireFinite(odMul, "odMul");
        DamageValidation.requireFinite(floatVal, "floatVal");
        buffs = DamageValidation.immutableCopy(buffs, "buffs");
        debuffs = DamageValidation.immutableCopy(debuffs, "debuffs");
        weaknesses = DamageValidation.immutableCopy(weaknesses, "weaknesses");
        bodies = DamageValidation.immutableCopy(bodies, "bodies");
    }

    /**
     * Converts a break rate in percent into the decimal multiplier expected by {@link #breakMul()}.
     *
     * @throws IllegalArgumentException if {@code percent} is not finite
     */
    public static double breakMulFromPercent(double percent) {
        DamageValidation.requireFinite(percent, "percent");
        return percent / 100.0;
    }
}
