package com.hbr.planner.simulator;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;

/** 单个成员的行动选择；目标索引为 -1 时表示敌方目标。 */
public record ActionChoice(
        int memberIndex,
        int skillId,
        int targetIndex,
        String selectedElement,
        // 缺省该字段的旧请求体在 Jackson 3 下会因原始类型空值而解析失败
        @JsonSetter(nulls = Nulls.AS_EMPTY) boolean damageLimiterOn) {

    public ActionChoice {
        if (memberIndex < 0) {
            throw new IllegalArgumentException("成员索引不得为负数");
        }
        if (skillId < -1) {
            throw new IllegalArgumentException("技能编号不得小于 -1");
        }
        if (targetIndex < BattleRuntimeState.ENEMY_TARGET_INDEX) {
            throw new IllegalArgumentException("目标索引不得小于 " + BattleRuntimeState.ENEMY_TARGET_INDEX);
        }
        selectedElement = selectedElement == null ? "" : selectedElement.trim();
    }

    /** 兼容既有 3 参数构造器，选取属性默认取空串且不开启承伤上限。 */
    public ActionChoice(int memberIndex, int skillId, int targetIndex) {
        this(memberIndex, skillId, targetIndex, "", false);
    }
}
