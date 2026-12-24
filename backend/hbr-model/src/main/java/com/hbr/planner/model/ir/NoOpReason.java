package com.hbr.planner.model.ir;

/**
 * 显式空操作（No-Op）的原因分类。
 */
public enum NoOpReason {

    /** 原始标记为空。 */
    EMPTY_MARKER,
    /** 仅表现（视觉）效果。 */
    VISUAL_ONLY,
    /** 仅剧情或脚本使用。 */
    STORY_OR_SCRIPTED_ONLY,
    /** 仅地下城或脱离战斗使用。 */
    DUNGEON_OR_ESCAPE_ONLY
}
