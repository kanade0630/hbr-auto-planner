package com.hbr.planner.model.ir;

/**
 * SP 增减类效果的具体模式。
 */
public enum SpModifyMode {

    /** 回复 SP。 */
    HEAL,
    /** 在回合开始前回复 SP。 */
    HEAL_ON_PRE_TURN,
    /** 依据 Token 回复 SP。 */
    HEAL_BY_TOKEN,
    /** 削减 SP。 */
    DAMAGE,
    /** 持续削减 SP。 */
    CONTINUOUS_DAMAGE,
    /** 指定 SP 值。 */
    SPECIFY,
    /** 指定 SP 削减值。 */
    SPECIFY_DAMAGE,
    /** 覆写 SP 值。 */
    OVERWRITE,
    /** 降低技能消耗。 */
    REDUCE_COST,
    /** 覆写 SP 上限。 */
    LIMIT_OVERWRITE,
    /** 抑制 SP 回复。 */
    SUPPRESS
}
