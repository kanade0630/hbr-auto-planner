package com.hbr.planner.model.ir;

/**
 * 弱点与耐性修正类效果的具体模式。
 */
public enum ResistModMode {

    /** 耐性提升。 */
    RESIST_UP,
    /** 耐性降低。 */
    RESIST_DOWN,
    /** 覆写耐性降低。 */
    RESIST_DOWN_OVERWRITE,
    /** 机关导致的耐性降低。 */
    RESIST_DOWN_GIMMICK,
    /** 易伤（脆弱）。 */
    FRAGILE,
    /** 异常状态耐性。 */
    BAD_STATUS_RESIST,
    /** 异常状态耐性提升。 */
    BAD_STATUS_RESIST_UP,
    /** 异常状态耐性降低。 */
    BAD_STATUS_RESIST_DOWN,
    /** 机关导致的减益耐性覆写。 */
    DEBUFF_RESIST_OVERWRITE_GIMMICK,
    /** 允许学习自然属性。 */
    LEARNING_NATURE_ELEMENT_ENABLE,
    /** 禁止学习自然属性。 */
    LEARNING_NATURE_ELEMENT_DISABLE,
    /** 学习自然属性提升。 */
    LEARNING_NATURE_ELEMENT_UP,
    /** 学习自然属性降低。 */
    LEARNING_NATURE_ELEMENT_DOWN
}
