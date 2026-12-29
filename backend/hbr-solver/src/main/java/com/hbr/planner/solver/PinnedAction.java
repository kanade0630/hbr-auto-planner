package com.hbr.planner.solver;

import com.hbr.planner.simulator.BattleRuntimeState;

/**
 * 固定在某一回合执行的单个角色行动。
 *
 * @param memberIndex 队伍中的角色索引
 * @param skillId 技能编号，-1 表示普通攻击
 * @param targetIndex 目标索引，-1/-2/-3 表示敌方槽位
 * @param selectedElement 主动选择的属性（如沉浸模式选属性），空串表示未指定
 * @param damageLimiterOn 是否开启承伤上限
 */
public record PinnedAction(
        int memberIndex,
        int skillId,
        int targetIndex,
        String selectedElement,
        boolean damageLimiterOn
) {

    /**
     * 兼容既有 3 参数构造器，默认未指定属性且不开启承伤上限。
     */
    public PinnedAction(int memberIndex, int skillId, int targetIndex) {
        this(memberIndex, skillId, targetIndex, "", false);
    }

    public PinnedAction {
        if (memberIndex < 0) {
            throw new IllegalArgumentException("固定行动的角色索引不能为负数");
        }
        if (skillId < -1) {
            throw new IllegalArgumentException("固定行动的技能编号不能小于 -1");
        }
        if (targetIndex < -BattleRuntimeState.MAX_ENEMY_SLOTS) {
            throw new IllegalArgumentException(
                    "固定行动的目标索引不能小于 -" + BattleRuntimeState.MAX_ENEMY_SLOTS);
        }
        selectedElement = selectedElement == null ? "" : selectedElement.trim();
    }
}
