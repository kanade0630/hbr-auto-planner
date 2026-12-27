package com.hbr.planner.solver;

import com.hbr.planner.core.damage.AttenuationConfig;
import com.hbr.planner.core.damage.DamageAttenuation;
import com.hbr.planner.core.prob.DamageRiskSummary;
import com.hbr.planner.core.prob.FloatDistribution;
import com.hbr.planner.core.prob.FloatProbCalculator;
import com.hbr.planner.core.score.ScoreCalculator;
import com.hbr.planner.core.score.ScoreInput;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnResult;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalDouble;
import java.util.function.DoubleUnaryOperator;

/**
 * 对搜索得到的候选轨迹进行完整回放、风险分析、评分与确定性排名。
 */
public final class TopKPostEvaluator {

    private static final int DISTRIBUTION_SAMPLES = 80;

    private TopKPostEvaluator() {
    }

    /**
     * 回放并评估候选轨迹。
     */
    public static List<SolveCandidate> evaluate(
            BattleSimulator simulator,
            BattleContext context,
            SolveOptions options,
            List<SearchTrajectory> trajectories,
            int topK
    ) {
        List<EvaluatedTrajectory> evaluated = new ArrayList<>();
        for (SearchTrajectory trajectory : trajectories) {
            EvaluatedTrajectory result = replayAndEvaluate(simulator, context, options, trajectory);
            if (result != null) {
                evaluated.add(result);
            }
        }
        evaluated.sort(Comparator.comparingDouble(EvaluatedTrajectory::objectiveValue)
                .thenComparingDouble(EvaluatedTrajectory::estimatedScore)
                .thenComparingLong(EvaluatedTrajectory::finalStateHash)
                .thenComparing(EvaluatedTrajectory::signature)
                .reversed());

        List<SolveCandidate> candidates = new ArrayList<>();
        int limit = Math.min(topK, evaluated.size());
        for (int index = 0; index < limit; index++) {
            EvaluatedTrajectory item = evaluated.get(index);
            candidates.add(new SolveCandidate(
                    index + 1,
                    item.objectiveValue(),
                    item.state().totalDamage(),
                    item.state().maxSingleDamage(),
                    item.estimatedScore(),
                    item.totalTurns(),
                    item.decisions(),
                    item.turnResults(),
                    item.burstRisk(),
                    item.burstDistribution()
            ));
        }
        return List.copyOf(candidates);
    }

    private static EvaluatedTrajectory replayAndEvaluate(
            BattleSimulator simulator,
            BattleContext context,
            SolveOptions options,
            SearchTrajectory trajectory
    ) {
        BattleRuntimeState state = simulator.initialState(context);
        List<TurnResult> results = new ArrayList<>(trajectory.decisions().size());
        ActionLog bestBurstLog = null;
        for (TurnDecision decision : trajectory.decisions()) {
            TurnResult result = simulator.stepTurn(context, state, decision);
            results.add(result);
            for (TurnLogEntry entry : result.log()) {
                if (entry instanceof ActionLog action && action.damage() > 0.0) {
                    if (bestBurstLog == null || action.damage() > bestBurstLog.damage()) {
                        bestBurstLog = action;
                    }
                }
            }
            state = result.state();
        }

        int totalTurns = Math.max(1, trajectory.decisions().size());
        // Free OD and EXTRA sub-turns increment decisions.size() without advancing battle turn.
        int scoringTurns = Math.max(1, state.turn());
        double estimatedScore = ScoreCalculator.calcScore(new ScoreInput(
                state.totalDamage(),
                1,
                0.0,
                OptionalDouble.empty(),
                options.scoreDifficulty(),
                scoringTurns,
                state.enemyDp() > 0,
                1.0,
                options.scoreModifier(),
                context.mode(),
                OptionalDouble.empty(),
                OptionalDouble.empty()
        )).totalScore();
        double objective = switch (options.objective()) {
            case MAX_SINGLE_BURST -> state.maxSingleDamage();
            case MAX_TOTAL_DAMAGE -> state.totalDamage();
            case MAX_SCORE -> estimatedScore;
        };

        DamageRiskSummary burstRisk = null;
        FloatDistribution burstDistribution = null;
        if (bestBurstLog != null && bestBurstLog.damage() > 0.0) {
            double[] weights = hitWeights(context, bestBurstLog);
            AttenuationConfig attenuationConfig = new AttenuationConfig(
                    context.config().normalAttenuationThreshold(),
                    context.config().normalAttenuationCap(),
                    context.config().normalAttenuationDecay(),
                    context.config().exAttenuationThreshold(),
                    context.config().exAttenuationA(),
                    context.config().exAttenuationB()
            );
            DoubleUnaryOperator attenuation = attenuationFunction(context.mode(), attenuationConfig);
            double preAttenuation = preAttenuationDamage(context.mode(), attenuationConfig, bestBurstLog.damage());
            burstRisk = FloatProbCalculator.evaluateDamageRisk(weights, preAttenuation, attenuation);
            burstDistribution = FloatProbCalculator.computeDistribution(weights, DISTRIBUTION_SAMPLES);
        }

        String signature = buildSignature(trajectory.decisions());
        return new EvaluatedTrajectory(
                state,
                objective,
                estimatedScore,
                totalTurns,
                List.copyOf(trajectory.decisions()),
                List.copyOf(results),
                burstRisk,
                burstDistribution,
                state.stateHash(),
                signature
        );
    }

    private static double[] hitWeights(BattleContext context, ActionLog log) {
        PartyMember member = context.party().get(log.memberIndex());
        CompiledSkill skill = log.skillId() == -1 ? null : findSkill(member, log.skillId());
        if (skill != null) {
            List<Double> positive = new ArrayList<>();
            for (var hit : skill.skillHits()) {
                if (hit.powerRatio() > 0.0) {
                    positive.add(hit.powerRatio());
                }
            }
            if (positive.isEmpty()) {
                for (CompiledSkillPart part : skill.attackParts()) {
                    for (var hit : part.hits()) {
                        if (hit.powerRatio() > 0.0) {
                            positive.add(hit.powerRatio());
                        }
                    }
                }
            }
            if (!positive.isEmpty()) {
                return positive.stream().mapToDouble(Double::doubleValue).toArray();
            }
            int hitCount = Math.max(1, skill.hitCount());
            double[] weights = new double[hitCount];
            java.util.Arrays.fill(weights, 1.0);
            return weights;
        }
        return new double[]{1.0};
    }

    private static CompiledSkill findSkill(PartyMember member, int skillId) {
        for (SkillLoadout loadout : member.skills()) {
            if (loadout.skill().id() == skillId) {
                return loadout.skill();
            }
        }
        return null;
    }

    private static DoubleUnaryOperator attenuationFunction(BattleMode mode, AttenuationConfig config) {
        if (mode == BattleMode.EX) {
            return damage -> DamageAttenuation.applyEx(damage, 1.0, config);
        }
        return damage -> DamageAttenuation.applyNormal(damage, 1.0, config);
    }

    private static double preAttenuationDamage(
            BattleMode mode,
            AttenuationConfig config,
            double damage
    ) {
        OptionalDouble reversed = mode == BattleMode.EX
                ? DamageAttenuation.reverseEx(damage, config)
                : DamageAttenuation.reverseNormal(damage, config);
        return reversed.orElse(damage);
    }

    private static String buildSignature(List<TurnDecision> decisions) {
        StringBuilder builder = new StringBuilder();
        for (TurnDecision decision : decisions) {
            builder.append(decision.preOdLevel()).append('|')
                    .append(decision.swaps()).append('|')
                    .append(decision.actions()).append('|')
                    .append(decision.postOdLevel()).append(';');
        }
        return builder.toString();
    }

    /**
     * 搜索层生成的候选轨迹。
     */
    public record SearchTrajectory(
            BattleRuntimeState state,
            double heuristicScore,
            List<TurnDecision> decisions,
            List<TurnResult> turnResults
    ) {

        public SearchTrajectory {
            decisions = decisions == null ? List.of() : List.copyOf(decisions);
            turnResults = turnResults == null ? List.of() : List.copyOf(turnResults);
        }
    }

    private record EvaluatedTrajectory(
            BattleRuntimeState state,
            double objectiveValue,
            double estimatedScore,
            int totalTurns,
            List<TurnDecision> decisions,
            List<TurnResult> turnResults,
            DamageRiskSummary burstRisk,
            FloatDistribution burstDistribution,
            long finalStateHash,
            String signature
    ) {
    }
}
