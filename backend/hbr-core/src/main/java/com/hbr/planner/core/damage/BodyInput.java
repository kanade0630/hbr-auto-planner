package com.hbr.planner.core.damage;

import java.util.List;

/**
 * Skill rows owned by a single body in multi-body mode.
 *
 * @param buffs      active attack-buff rows
 * @param debuffs    active defence-down rows
 * @param weaknesses weakness rows
 */
public record BodyInput(List<BuffSkillInput> buffs, List<DebuffSkillInput> debuffs,
        List<DebuffSkillInput> weaknesses) {

    public BodyInput {
        buffs = DamageValidation.immutableCopy(buffs, "buffs");
        debuffs = DamageValidation.immutableCopy(debuffs, "debuffs");
        weaknesses = DamageValidation.immutableCopy(weaknesses, "weaknesses");
    }
}
