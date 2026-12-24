package com.hbr.planner.model.ir;

/**
 * 攻击增益/减益类效果的具体模式。
 */
public enum AttackModMode {

    /** 攻击力提升。 */
    ATTACK_UP,
    /** 攻击力降低。 */
    ATTACK_DOWN,
    /** 攻击力提升（含普通攻击）。 */
    ATTACK_UP_INCLUDE_NORMAL,
    /** 攻击力提升（仅普通攻击）。 */
    ATTACK_UP_ONLY_NORMAL,
    /** 依据 Token 层数提升攻击力。 */
    ATTACK_UP_PER_TOKEN,
    /** 依据 Token 提升攻击力。 */
    ATTACK_UP_BY_TOKEN,
    /** 依据命中数提升攻击倍率。 */
    ATTACK_UP_RANGE_BY_HIT,
    /** 依据超越状态提升攻击倍率。 */
    ATTACK_UP_RANGE_BY_OVERDRIVE,
    /** 依据全伤害倍率提升攻击倍率。 */
    ATTACK_UP_RANGE_BY_ALL_DAMAGE_RATE,
    /** 依据超越状态提升伤害。 */
    DAMAGE_UP_BY_OVERDRIVE,
    /** 追加属性。 */
    ADDITIONAL_ELEMENT,
    /** 追加属性（含普通攻击）。 */
    ADDITIONAL_ELEMENT_INCLUDE_NORMAL,
    /** 追加属性（仅普通攻击）。 */
    ADDITIONAL_ELEMENT_ONLY_NORMAL,
    /** 神盾连锁导致的攻击力降低。 */
    AEGIS_CHAIN_ATTACK_DOWN,
    /** 覆写目标 DP 比例相关的攻击修正。 */
    VS_DP_RATE_OVERWRITE,
    /** 覆写目标 HP 比例相关的攻击修正。 */
    VS_HP_RATE_OVERWRITE,
    /** 伤害上限。 */
    DAMAGE_LIMIT,
    /** 伤害衰减。 */
    DAMAGE_DECAY
}
