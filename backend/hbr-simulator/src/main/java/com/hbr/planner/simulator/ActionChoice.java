package com.hbr.planner.simulator;

/** 单个成员的行动选择；目标索引为 -1 时表示敌方目标。 */
public record ActionChoice(int memberIndex, int skillId, int targetIndex) {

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
    }
}
