package com.hbr.planner.model.ir;

/**
 * 技能形态控制类效果的具体模式。
 */
public enum SkillFormMode {

    /** 技能随机化。 */
    SKILL_RANDOM,
    /** 技能条件化。 */
    SKILL_CONDITION,
    /** 技能切换。 */
    SKILL_SWITCH,
    /** 替换普通攻击技能。 */
    REPLACE_NORMAL_SKILL,
    /** 替换追击技能。 */
    REPLACE_PURSUIT
}
