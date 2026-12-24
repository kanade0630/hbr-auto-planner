package com.hbr.planner.model.ir;

/**
 * 技能次数修正类效果的具体模式。
 */
public enum SkillCountMode {

    /** 技能使用上限提升。 */
    LIMIT_COUNT_UP,
    /** 回复已使用次数。 */
    HEAL_USED_COUNT,
    /** 消耗已使用次数。 */
    CONSUME_USED_COUNT,
    /** 特殊指令次数提升。 */
    SPECIAL_COMMAND_COUNT_UP,
    /** 追加技能使用次数提升。 */
    EXTRA_SKILL_USED_COUNT_UP
}
