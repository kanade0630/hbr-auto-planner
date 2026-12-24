package com.hbr.planner.model.ir;

/**
 * 防御辅助类效果的具体模式。
 */
public enum DefenseUtilityMode {

    /** 挑衅。 */
    PROVOKE,
    /** 无敌。 */
    INVINCIBLE,
    /** 超级幻影。 */
    SUPER_ILLUSION,
    /** 超级回避。 */
    SUPER_AVOIDANCE,
    /** 不死。 */
    IMMORTALITY,
    /** DP 不死。 */
    IMMORTALITY_DP,
    /** 援护。 */
    COVER,
    /** 超级援护。 */
    SUPER_COVER,
    /** 减益守护。 */
    DEBUFF_GUARD,
    /** 受到伤害上限。 */
    TAKEN_DAMAGE_LIMIT,
    /** 破防守护。 */
    BREAK_GUARD,
    /** 闪避。 */
    DODGE,
    /** 护盾。 */
    BARRIER,
    /** 依据命中数强制一点伤害。 */
    FORCE_ONE_DAMAGE_BY_HIT,
    /** EA 守护。 */
    EA_GUARD
}
