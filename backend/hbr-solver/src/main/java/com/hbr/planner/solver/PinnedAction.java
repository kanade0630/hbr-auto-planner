package com.hbr.planner.solver;

/**
 * 固定在某一回合执行的单个角色行动。
 *
 * @param memberIndex 队伍中的角色索引
 * @param skillId 技能编号，-1 表示普通攻击
 * @param targetIndex 目标索引，-1 表示敌方目标
 */
public record PinnedAction(int memberIndex, int skillId, int targetIndex) {

    public PinnedAction {
        if (memberIndex < 0) {
            throw new IllegalArgumentException("固定行动的角色索引不能为负数");
        }
        if (skillId < -1) {
            throw new IllegalArgumentException("固定行动的技能编号不能小于 -1");
        }
        if (targetIndex < -1) {
            throw new IllegalArgumentException("固定行动的目标索引不能小于 -1");
        }
    }
}
