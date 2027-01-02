package com.hbr.planner.simulator;

/**
 * 成员宝珠强化等级配置（各项等级均自动夹紧至 {@code [0, 5]}）。
 *
 * @param skillDamageOrb 技能伤害宝珠等级（0-5）
 * @param debuffOrb      减益宝珠等级（0-5）
 * @param attackBuffOrb  升攻宝珠等级（0-5）
 * @param healOrb        回复宝珠等级（0-5）
 * @param critRateOrb    暴击率宝珠等级（0-5）
 * @param defenseOrb     防御宝珠等级（0-5，每级提供 6% 独立乘算减伤）
 */
public record OrbEnhancementConfig(
        int skillDamageOrb,
        int debuffOrb,
        int attackBuffOrb,
        int healOrb,
        int critRateOrb,
        int defenseOrb) {

    /** 全部宝珠强化等级为 0 的默认空配置。 */
    public static final OrbEnhancementConfig NONE = new OrbEnhancementConfig(0, 0, 0, 0, 0, 0);

    public OrbEnhancementConfig {
        skillDamageOrb = clampLevel(skillDamageOrb);
        debuffOrb = clampLevel(debuffOrb);
        attackBuffOrb = clampLevel(attackBuffOrb);
        healOrb = clampLevel(healOrb);
        critRateOrb = clampLevel(critRateOrb);
        defenseOrb = clampLevel(defenseOrb);
    }

    private static int clampLevel(int level) {
        return Math.max(0, Math.min(5, level));
    }
}
