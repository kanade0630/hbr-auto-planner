package com.hbr.planner.model.ir;

/**
 * Token 类效果的具体模式。
 */
public enum TokenModMode {

    /** 设置 Token。 */
    SET,
    /** 受击时设置 Token。 */
    SET_BY_ATTACKED,
    /** 攻击时设置 Token。 */
    SET_BY_ATTACKING,
    /** DP 被回复时设置 Token。 */
    SET_BY_HEALED_DP,
    /** 削减 Token。 */
    DOWN,
    /** 变更时间轴。 */
    CHANGE_TIMELINE
}
