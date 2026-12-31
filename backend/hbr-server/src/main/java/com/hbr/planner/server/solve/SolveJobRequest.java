package com.hbr.planner.server.solve;

import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.ProbabilisticMode;
import com.hbr.planner.solver.PinnedTurn;
import com.hbr.planner.solver.SolveOptions;
import java.util.List;

/** 异步求解请求，缺省字段使用统一默认值。 */
public record SolveJobRequest(
        BattleSetupRequest setup,
        Integer targetTurns,
        Boolean exactTurnCount,
        OptimizationObjective objective,
        Integer mainDpsMemberIndex,
        List<PinnedTurn> pinnedTurns,
        Boolean survivalCheckEnabled,
        Integer beamWidth,
        Long timeBudgetMillis,
        Integer topK,
        Integer scoreDifficulty,
        Double scoreModifier,
        IncomingDamageMode incomingDamageMode,
        Boolean noBreakCheckEnabled,
        ProbabilisticMode probabilisticMode) {

    /** 兼容旧版 12 参构造器，默认受击伤害与概率求值口径继承 {@code setup}，且不启用零破盾校验。 */
    public SolveJobRequest(
            BattleSetupRequest setup,
            Integer targetTurns,
            Boolean exactTurnCount,
            OptimizationObjective objective,
            Integer mainDpsMemberIndex,
            List<PinnedTurn> pinnedTurns,
            Boolean survivalCheckEnabled,
            Integer beamWidth,
            Long timeBudgetMillis,
            Integer topK,
            Integer scoreDifficulty,
            Double scoreModifier) {
        this(
                setup,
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
                null,
                null,
                null);
    }

    /** 兼容旧版 14 参构造器，概率求值口径默认继承 {@code setup.probabilisticMode()} 或悲观口径。 */
    public SolveJobRequest(
            BattleSetupRequest setup,
            Integer targetTurns,
            Boolean exactTurnCount,
            OptimizationObjective objective,
            Integer mainDpsMemberIndex,
            List<PinnedTurn> pinnedTurns,
            Boolean survivalCheckEnabled,
            Integer beamWidth,
            Long timeBudgetMillis,
            Integer topK,
            Integer scoreDifficulty,
            Double scoreModifier,
            IncomingDamageMode incomingDamageMode,
            Boolean noBreakCheckEnabled) {
        this(
                setup,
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
                null);
    }

    private static final int DEFAULT_TURNS = 10;
    private static final int DEFAULT_BEAM_WIDTH = 48;
    private static final long DEFAULT_TIME_BUDGET_MILLIS = 3000L;
    private static final int DEFAULT_TOP_K = 5;
    private static final int DEFAULT_SCORE_DIFFICULTY = 40;
    private static final double DEFAULT_SCORE_MODIFIER = 1.0;

    /** 校验请求并转换为求解器选项。 */
    public SolveOptions toSolveOptions(int defaultTurns) {
        if (setup == null) {
            throw new IllegalArgumentException("setup 不能为空");
        }
        int resolvedTurns = targetTurns == null ? defaultTurns : targetTurns;
        if (resolvedTurns <= 0) {
            throw new IllegalArgumentException("目标回合数必须大于 0");
        }
        Integer setupMaxTurns = setup.maxTurns();
        if (setupMaxTurns != null) {
            if (setupMaxTurns <= 0) {
                throw new IllegalArgumentException("setup.maxTurns 必须大于 0");
            }
            if (targetTurns != null && targetTurns > setupMaxTurns) {
                throw new IllegalArgumentException("目标回合数不能超过 setup.maxTurns");
            }
        }
        OptimizationObjective resolvedObjective = objective == null
                ? OptimizationObjective.MAX_SCORE : objective;
        List<PinnedTurn> resolvedPins = pinnedTurns == null ? List.of() : pinnedTurns;
        boolean resolvedExactTurnCount = exactTurnCount == null || exactTurnCount;
        boolean resolvedSurvivalCheck = survivalCheckEnabled == null || survivalCheckEnabled;
        int resolvedBeamWidth = beamWidth == null ? DEFAULT_BEAM_WIDTH : beamWidth;
        long resolvedTimeBudget = timeBudgetMillis == null ? DEFAULT_TIME_BUDGET_MILLIS : timeBudgetMillis;
        int resolvedTopK = topK == null ? DEFAULT_TOP_K : topK;
        int resolvedScoreDifficulty = scoreDifficulty == null ? DEFAULT_SCORE_DIFFICULTY : scoreDifficulty;
        double resolvedScoreModifier = scoreModifier == null ? DEFAULT_SCORE_MODIFIER : scoreModifier;
        IncomingDamageMode resolvedIncomingDamageMode = incomingDamageMode != null
                ? incomingDamageMode
                : (setup.incomingDamageMode() != null
                        ? setup.incomingDamageMode()
                        : IncomingDamageMode.AVERAGE);
        boolean resolvedNoBreakCheck = Boolean.TRUE.equals(noBreakCheckEnabled);
        ProbabilisticMode resolvedProbabilisticMode = probabilisticMode != null
                ? probabilisticMode
                : (setup.probabilisticMode() != null
                        ? setup.probabilisticMode()
                        : ProbabilisticMode.PESSIMISTIC);
        return new SolveOptions(
                resolvedTurns,
                resolvedExactTurnCount,
                resolvedObjective,
                mainDpsMemberIndex,
                resolvedPins,
                resolvedSurvivalCheck,
                resolvedBeamWidth,
                resolvedTimeBudget,
                resolvedTopK,
                resolvedScoreDifficulty,
                resolvedScoreModifier,
                resolvedIncomingDamageMode,
                resolvedNoBreakCheck,
                resolvedProbabilisticMode);
    }

    /** 计算默认目标回合数。 */
    public static int defaultTurns(BattleSetupRequest setup) {
        if (setup != null && setup.maxTurns() != null) {
            return setup.maxTurns();
        }
        return DEFAULT_TURNS;
    }
}
