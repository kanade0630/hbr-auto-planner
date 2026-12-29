package com.hbr.planner.simulator;

import java.util.List;
import java.util.Objects;

/** 一回合的完整决策。 */
public record TurnDecision(
        int preOdLevel,
        List<SwapOp> swaps,
        List<ActionChoice> actions,
        int postOdLevel,
        List<Integer> roleAbilityActivations) {

    private static final TurnDecision EMPTY = new TurnDecision(0, List.of(), List.of(), 0, List.of());

    public TurnDecision {
        if (preOdLevel < 0 || postOdLevel < 0) {
            throw new IllegalArgumentException("OD 等级不得为负数");
        }
        swaps = List.copyOf(Objects.requireNonNull(swaps, "swaps must not be null"));
        actions = List.copyOf(Objects.requireNonNull(actions, "actions must not be null"));
        if (actions.size() > BattleRuntimeState.PARTY_SLOTS) {
            throw new IllegalArgumentException("单回合行动数不得超过 6");
        }
        if (roleAbilityActivations == null) {
            roleAbilityActivations = List.of();
        } else {
            for (Integer activation : roleAbilityActivations) {
                if (activation == null || activation < 0) {
                    throw new IllegalArgumentException("角色能力激活项必须为非负整数");
                }
            }
            roleAbilityActivations = List.copyOf(roleAbilityActivations);
        }
    }

    /** 兼容既有 4 参数构造器，角色能力激活列表默认为空。 */
    public TurnDecision(
            int preOdLevel,
            List<SwapOp> swaps,
            List<ActionChoice> actions,
            int postOdLevel) {
        this(preOdLevel, swaps, actions, postOdLevel, List.of());
    }

    /** 返回空决策。 */
    public static TurnDecision empty() {
        return EMPTY;
    }
}
