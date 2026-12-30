package com.hbr.planner.solver;

import com.hbr.planner.simulator.BattleRuntimeState;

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
 * @param roleAbilityActivations 本回合激活角色能力的成员索引列表，为空表示不激活
 * @param subTurn 子回合序号，可为空，缺省等价于 0
 */
public record PinnedTurn(
        int turn,
        Integer preOdLevel,
        Integer postOdLevel,
        List<Integer> frontMemberOrder,
        List<PinnedAction> actions,
        List<Integer> roleAbilityActivations,
        Integer subTurn
) {

    /**
     * 兼容既有 5 参数构造器，角色能力激活列表默认为空，子回合序号默认缺省。
     */
    public PinnedTurn(
            int turn,
            Integer preOdLevel,
            Integer postOdLevel,
            List<Integer> frontMemberOrder,
            List<PinnedAction> actions
    ) {
        this(turn, preOdLevel, postOdLevel, frontMemberOrder, actions, List.of(), null);
    }

    /**
     * 兼容既有 6 参数构造器，子回合序号默认缺省（等价于主回合子回合 0）。
     */
    public PinnedTurn(
            int turn,
            Integer preOdLevel,
            Integer postOdLevel,
            List<Integer> frontMemberOrder,
            List<PinnedAction> actions,
            List<Integer> roleAbilityActivations
    ) {
        this(turn, preOdLevel, postOdLevel, frontMemberOrder, actions, roleAbilityActivations, null);
    }

    public PinnedTurn {
        if (turn < 1) {
            throw new IllegalArgumentException("固定回合序号必须大于等于 1");
        }
        if (subTurn != null && subTurn < 0) {
            throw new IllegalArgumentException("固定子回合序号不能为负数");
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
            if (actions.size() > BattleRuntimeState.PARTY_SLOTS) {
                throw new IllegalArgumentException(
                        "固定行动数量不能超过 " + BattleRuntimeState.PARTY_SLOTS + " 个");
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
        if (roleAbilityActivations == null) {
            roleAbilityActivations = List.of();
        } else {
            Set<Integer> seen = new HashSet<>();
            for (Integer memberIndex : roleAbilityActivations) {
                if (memberIndex == null || memberIndex < 0) {
                    throw new IllegalArgumentException("角色能力激活索引不能为空或负数");
                }
                if (!seen.add(memberIndex)) {
                    throw new IllegalArgumentException("角色能力激活索引不能重复");
                }
            }
            roleAbilityActivations = List.copyOf(roleAbilityActivations);
        }
    }

    /** 返回解析后的子回合序号；缺省 null 时等价于主回合子回合 0。 */
    public int resolvedSubTurn() {
        return subTurn == null ? 0 : subTurn;
    }
}
