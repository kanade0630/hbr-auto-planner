package com.hbr.planner.solver;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 对指定回合的排轴约束。
 *
 * @param turn 回合序号，从 1 开始
 * @param preOdLevel 行动前必杀技等级，可为空
 * @param postOdLevel 行动后必杀技等级，可为空
 * @param frontMemberOrder 前排角色顺序，可为空
 * @param actions 本回合固定行动，可为空
 */
public record PinnedTurn(
        int turn,
        Integer preOdLevel,
        Integer postOdLevel,
        List<Integer> frontMemberOrder,
        List<PinnedAction> actions
) {

    public PinnedTurn {
        if (turn < 1) {
            throw new IllegalArgumentException("固定回合序号必须大于等于 1");
        }
        if (preOdLevel != null && preOdLevel < 0) {
            throw new IllegalArgumentException("行动前必杀技等级不能为负数");
        }
        if (postOdLevel != null && postOdLevel < 0) {
            throw new IllegalArgumentException("行动后必杀技等级不能为负数");
        }
        if (frontMemberOrder != null) {
            if (frontMemberOrder.size() < 1 || frontMemberOrder.size() > 3) {
                throw new IllegalArgumentException("前排角色数量必须在 1 到 3 之间");
            }
            Set<Integer> seen = new HashSet<>();
            for (Integer memberIndex : frontMemberOrder) {
                if (memberIndex == null || memberIndex < 0) {
                    throw new IllegalArgumentException("前排角色索引不能为空或负数");
                }
                if (!seen.add(memberIndex)) {
                    throw new IllegalArgumentException("前排角色索引不能重复");
                }
            }
            frontMemberOrder = List.copyOf(frontMemberOrder);
        }
        if (actions != null) {
            if (actions.size() > 3) {
                throw new IllegalArgumentException("固定行动数量不能超过 3 个");
            }
            Set<Integer> seen = new HashSet<>();
            for (PinnedAction action : actions) {
                if (action == null) {
                    throw new IllegalArgumentException("固定行动不能为空");
                }
                if (!seen.add(action.memberIndex())) {
                    throw new IllegalArgumentException("固定行动的角色索引不能重复");
                }
            }
            actions = List.copyOf(actions);
        }
    }
}
