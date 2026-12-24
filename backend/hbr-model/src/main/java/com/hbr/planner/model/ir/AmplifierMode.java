package com.hbr.planner.model.ir;

/**
 * 增益/减益放大类效果的具体模式。
 */
public enum AmplifierMode {

    /** 回复量提升。 */
    GIVE_HEAL_UP,
    /** 前排回复量提升。 */
    GIVE_HEAL_UP_FRONT,
    /** 攻击增益效果提升。 */
    GIVE_ATTACK_BUFF_UP,
    /** 前排攻击增益效果提升。 */
    GIVE_ATTACK_BUFF_UP_FRONT,
    /** 防御减益效果提升。 */
    GIVE_DEFENSE_DEBUFF_UP,
    /** 暴击伤害增益效果提升。 */
    GIVE_CRITICAL_DAMAGE_BUFF_UP,
    /** 减益效果提升。 */
    GIVE_DEBUFF_UP,
    /** 减益持续回合延长。 */
    GIVE_DEBUFF_TURN_UP,
    /** 增益持续回合延长。 */
    GIVE_BUFF_TURN_UP
}
