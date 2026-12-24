package com.hbr.planner.model.ir;

/**
 * 破坏率修正类效果的具体模式。
 */
public enum DestructionModMode {

    /** 破坏率提升。 */
    RATE_UP,
    /** 依据命中数提升破坏率。 */
    RATE_UP_BY_HIT,
    /** 依据 Token 层数提升破坏率。 */
    RATE_UP_PER_TOKEN,
    /** 破坏值提升。 */
    VALUE_UP,
    /** 破坏值降低。 */
    VALUE_DOWN,
    /** 破坏上限提升。 */
    LIMIT_UP,
    /** 破坏耐性提升。 */
    RESIST_UP,
    /** 破坏耐性降低。 */
    RESIST_DOWN,
    /** 超级破坏。 */
    SUPER_BREAK,
    /** 超级破坏降低。 */
    SUPER_BREAK_DOWN,
    /** 破防回合延长。 */
    BREAK_DOWN_TURN_UP,
    /** DP 破坏。 */
    DP_BREAK,
    /** 按固定 HP 比例造成破坏伤害。 */
    FIXED_HP_DAMAGE_RATE
}
