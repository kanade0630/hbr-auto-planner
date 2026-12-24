package com.hbr.planner.model.ir;

/**
 * 追加回合类效果的具体模式。
 */
public enum ExtraTurnMode {

    /** 追加回合。 */
    ADDITIONAL_TURN,
    /** 二动并追加技能。 */
    DOUBLE_ACTION_EXTRA_SKILL,
    /** 在回合开始前执行技能。 */
    EXECUTE_SKILL_ON_PRE_TURN
}
