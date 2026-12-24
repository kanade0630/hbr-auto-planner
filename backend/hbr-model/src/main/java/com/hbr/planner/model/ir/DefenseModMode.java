package com.hbr.planner.model.ir;

/**
 * 防御增益/减益类效果的具体模式。
 */
public enum DefenseModMode {

    /** 防御力提升。 */
    DEFENSE_UP,
    /** 防御力降低。 */
    DEFENSE_DOWN,
    /** 依据 Token 层数提升防御力。 */
    DEFENSE_UP_PER_TOKEN,
    /** 依据敌方编组提升防御力。 */
    DEFENSE_UP_FROM_ENEMY_GROUP,
    /** 依据挑衅状态提升防御力。 */
    DEFENSE_UP_FROM_PROVOKE,
    /** 降低临界参考参数。 */
    BORDER_REF_PARAM_DOWN,
    /** 依据共鸣提升参考参数。 */
    REF_PARAM_UP_BY_RESONANCE
}
