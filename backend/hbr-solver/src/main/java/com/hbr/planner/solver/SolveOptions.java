package com.hbr.planner.solver;

import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.ProbabilisticMode;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 排轴搜索参数。
 */
public record SolveOptions(
        int targetTurns,
        boolean exactTurnCount,
        OptimizationObjective objective,
        Integer mainDpsMemberIndex,
        List<PinnedTurn> pinnedTurns,
        boolean survivalCheckEnabled,
        int beamWidth,
        long timeBudgetMillis,
        int topK,
        int scoreDifficulty,
        double scoreModifier,
        IncomingDamageMode incomingDamageMode,
        boolean noBreakCheckEnabled,
        ProbabilisticMode probabilisticMode
) {

    /**
     * 兼容旧版 11 参构造器，默认按均伤口径结算我方受击伤害、不启用零破盾校验并按悲观口径求值概率条件。
     */
    public SolveOptions(
            int targetTurns,
            boolean exactTurnCount,
            OptimizationObjective objective,
            Integer mainDpsMemberIndex,
            List<PinnedTurn> pinnedTurns,
            boolean survivalCheckEnabled,
            int beamWidth,
            long timeBudgetMillis,
            int topK,
            int scoreDifficulty,
            double scoreModifier
    ) {
        this(
                targetTurns,
                exactTurnCount,
                objective,
                mainDpsMemberIndex,
                pinnedTurns,
                survivalCheckEnabled,
                beamWidth,
                timeBudgetMillis,
                topK,
                scoreDifficulty,
                scoreModifier,
                IncomingDamageMode.AVERAGE,
                false,
                ProbabilisticMode.PESSIMISTIC
        );
    }

    /**
     * 兼容旧版 13 参构造器，概率条件默认按悲观口径求值。
     */
    public SolveOptions(
            int targetTurns,
            boolean exactTurnCount,
            OptimizationObjective objective,
            Integer mainDpsMemberIndex,
            List<PinnedTurn> pinnedTurns,
            boolean survivalCheckEnabled,
            int beamWidth,
            long timeBudgetMillis,
            int topK,
            int scoreDifficulty,
            double scoreModifier,
            IncomingDamageMode incomingDamageMode,
            boolean noBreakCheckEnabled
    ) {
        this(
                targetTurns,
                exactTurnCount,
                objective,
                mainDpsMemberIndex,
                pinnedTurns,
                survivalCheckEnabled,
                beamWidth,
                timeBudgetMillis,
                topK,
                scoreDifficulty,
                scoreModifier,
                incomingDamageMode,
                noBreakCheckEnabled,
                ProbabilisticMode.PESSIMISTIC
        );
    }

    public SolveOptions {
        if (targetTurns <= 0) {
            throw new IllegalArgumentException("目标回合数必须大于 0");
        }
        if (objective == null) {
            throw new IllegalArgumentException("优化目标不能为空");
        }
        if (pinnedTurns == null) {
            pinnedTurns = List.of();
        } else {
            Set<Long> seenPins = new HashSet<>();
            for (PinnedTurn pin : pinnedTurns) {
                if (pin == null) {
                    throw new IllegalArgumentException("固定回合约束不能为空");
                }
                long key = (((long) pin.turn()) << 32) | (pin.resolvedSubTurn() & 0xFFFFFFFFL);
                if (!seenPins.add(key)) {
                    throw new IllegalArgumentException("固定回合约束的回合与子回合序号不能重复");
                }
            }
            pinnedTurns = List.copyOf(pinnedTurns);
        }
        if (beamWidth <= 0) {
            throw new IllegalArgumentException("束宽必须大于 0");
        }
        if (timeBudgetMillis <= 0) {
            throw new IllegalArgumentException("时间预算必须大于 0");
        }
        if (topK <= 0) {
            throw new IllegalArgumentException("候选数量必须大于 0");
        }
        if (!Double.isFinite(scoreModifier) || scoreModifier <= 0) {
            throw new IllegalArgumentException("评分修正系数必须为有限正数");
        }
        incomingDamageMode = incomingDamageMode == null
                ? IncomingDamageMode.AVERAGE
                : incomingDamageMode;
        probabilisticMode = probabilisticMode == null
                ? ProbabilisticMode.PESSIMISTIC
                : probabilisticMode;
    }

    /**
     * 创建默认搜索参数。
     */
    public static SolveOptions defaults(OptimizationObjective objective, int targetTurns) {
        return new SolveOptions(
                targetTurns,
                true,
                objective,
                null,
                List.of(),
                true,
                48,
                3000L,
                5,
                40,
                1.0,
                IncomingDamageMode.AVERAGE,
                false,
                ProbabilisticMode.PESSIMISTIC
        );
    }
}
