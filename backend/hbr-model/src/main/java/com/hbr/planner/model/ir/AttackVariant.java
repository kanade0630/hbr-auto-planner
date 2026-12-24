package com.hbr.planner.model.ir;

/**
 * 攻击类效果的具体变体。
 */
public enum AttackVariant {

    /** 标准攻击。 */
    STANDARD,
    /** 依据 SP 结算的攻击。 */
    BY_SP,
    /** 依据自身 DP 比例结算的攻击。 */
    BY_OWN_DP_RATE,
    /** 依据 Token 结算的攻击。 */
    BY_TOKEN,
    /** 消耗 Token 的攻击。 */
    CONSUME_TOKEN,
    /** 消耗风暴 Token 的攻击。 */
    CONSUME_STORM_TOKEN,
    /** 蓄力攻击。 */
    CHARGE_ATTACK,
    /** 伤害倍率变更攻击。 */
    DAMAGE_RATE_CHANGE,
    /** 贯穿且必定暴击的攻击。 */
    PENETRATION_CRITICAL,
    /** 按固定 HP 比例结算的攻击。 */
    FIXED_HP_RATE_ATTACK,
    /** 固定伤害攻击。 */
    FIXED_DAMAGE,
    /** 二动攻击。 */
    DOUBLE_ACTION_ATTACK,
    /** 铭文攻击。 */
    INSCRIPTION_ATTACK,
    /** 无视耐性的攻击。 */
    IGNORE_RESIST,
    /** 按 DP/HP 比例结算的攻击。 */
    RATE_OF_DP_HP,
    /** 按最大 DP/HP 比例结算的攻击。 */
    RATE_OF_MAX_DP_HP,
    /** 按 DP 比例结算的攻击。 */
    RATE_OF_DP,
    /** 按最大 DP 比例结算的攻击。 */
    RATE_OF_MAX_DP,
    /** 目标 DP 比例变化相关的攻击。 */
    VS_DP_RATE_CHANGE,
    /** 目标 HP 比例变化相关的攻击。 */
    VS_HP_RATE_CHANGE,
    /** 自伤攻击。 */
    SELF_DAMAGE,
    /** 混乱伤害。 */
    CONFUSION_DAMAGE,
    /** 猛毒伤害。 */
    VENOM_DAMAGE
}
