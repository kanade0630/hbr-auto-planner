package com.hbr.planner.solver;

import com.hbr.planner.core.score.ScoreCalculator;
import com.hbr.planner.core.score.ScoreInput;
import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;

import java.util.OptionalDouble;

/**
 * 对搜索中的中间状态进行启发式排序与终局目标计算。
 */
public final class HeuristicScorer {

    private static final double BUFF_UNIT = 0.015;
    private static final double DEBUFF_UNIT = 0.018;
    private static final double ZONE_UNIT = 0.020;

    private HeuristicScorer() {
    }

    /**
     * 返回当前优化目标对应的终局数值。
     */
    public static double terminalObjective(
            BattleContext context,
            SolveOptions options,
            BattleRuntimeState state
    ) {
        return switch (options.objective()) {
            case MAX_SINGLE_BURST -> state.maxSingleDamage();
            case MAX_TOTAL_DAMAGE -> state.totalDamage();
            case MAX_SCORE -> ScoreCalculator.calcScore(new ScoreInput(
                    state.totalDamage(),
                    1,
                    0.0,
                    OptionalDouble.empty(),
                    options.scoreDifficulty(),
                    Math.max(1, state.turn()),
                    state.enemyDp() > 0,
                    1.0,
                    options.scoreModifier(),
                    context.mode(),
                    OptionalDouble.empty(),
                    OptionalDouble.empty()
            )).totalScore();
        };
    }

    /**
     * 计算中间状态的启发式评分，包含终局目标、资源与增益价值。
     */
    public static double scoreIntermediate(
            BattleContext context,
            SolveOptions options,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            BattleRuntimeState state
    ) {
        double terminal = terminalObjective(context, options, state);
        double totalDamage = state.totalDamage();
        double maxDamage = state.maxSingleDamage();
        double damageBase = switch (options.objective()) {
            case MAX_SINGLE_BURST -> maxDamage * 0.85 + totalDamage * 0.08;
            case MAX_TOTAL_DAMAGE -> totalDamage;
            case MAX_SCORE -> terminal + totalDamage * 0.15;
        };

        double breakProgress = 0.0;
        if (!state.broken() && context.enemy().maxBreakRate() > 0) {
            breakProgress = clamp(state.breakRate() / context.enemy().maxBreakRate(), 0.0, 1.0);
        } else if (state.broken()) {
            breakProgress = 1.0;
        }
        double breakValue = breakProgress * Math.max(1.0, context.enemy().maxBreakRate()) * 0.25;

        double statusValue = activeStatusValue(context, state);
        double odReadiness = state.odGauge() * (state.activeOdLevel() > 0 ? 0.6 : 0.45);
        if (state.activeOdLevel() > 0) {
            odReadiness += state.activeOdLevel() * 12.0 + state.odTurnsRemaining() * 3.0;
        }
        int availableOdLevel = Math.min(
                context.mode() == com.hbr.planner.model.BattleMode.EX ? 5 : 3,
                (int) Math.floor((state.odGauge() + 1e-9) / 100.0));
        if (state.activeOdLevel() == 0 && availableOdLevel > 0) {
            odReadiness += availableOdLevel * 16.0;
        }

        int mainDps = recipe.mainDpsMemberIndex();
        double spReserve = state.sp(mainDps) * 0.6;
        double teamSpReserve = 0.0;
        for (int member = 0; member < state.partySize(); member++) {
            teamSpReserve += Math.max(0, state.sp(member) - 5) * 0.12;
        }
        double burstReadyBonus = 0.0;
        Stage1RecipeAnalyzer.MemberProfile dpsProfile = recipe.member(mainDps);
        if (dpsProfile.hasBurst() && state.sp(mainDps) >= recipe.estimatedBurstSpCost()) {
            burstReadyBonus = recipe.estimatedBurstSpCost() * 0.8;
        }
        if (availableOdLevel > 0) {
            for (int member = 0; member < state.partySize(); member++) {
                if (recipe.member(member).hasBurst()
                        && state.sp(member) >= recipe.member(member).skills().stream()
                        .filter(Stage1RecipeAnalyzer.SkillProfile::burst)
                        .mapToInt(Stage1RecipeAnalyzer.SkillProfile::spCost)
                        .min().orElse(Integer.MAX_VALUE)) {
                    burstReadyBonus += availableOdLevel * 2.0;
                }
            }
        }

        double survivalPenalty = 0.0;
        if (options.survivalCheckEnabled()) {
            for (int member = 0; member < state.partySize(); member++) {
                if (state.dp(member) <= 0 && state.hp(member) <= 0) {
                    survivalPenalty += Math.max(1_000.0, totalDamage * 0.25);
                } else if (state.dp(member) <= 0) {
                    survivalPenalty += Math.max(50.0, maxDamage * 0.05);
                }
            }
        }

        return damageBase + breakValue + statusValue + odReadiness + spReserve + teamSpReserve
                + burstReadyBonus - survivalPenalty;
    }

    /**
     * 生成用于多样性剪枝的分桶键。
     */
    public static String diversityBucketKey(
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            BattleRuntimeState state
    ) {
        int odTier = Math.min(5, Math.max(0, state.activeOdLevel()));
        boolean odActive = state.activeOdLevel() > 0;
        boolean dpsFront = false;
        for (int position = 0; position < BattleRuntimeState.FRONT_SLOTS; position++) {
            if (state.order(position) == recipe.mainDpsMemberIndex()) {
                dpsFront = true;
                break;
            }
        }
        int statusTier = Math.min(3, state.statusCount() / 4);
        return odTier + "|" + odActive + "|" + state.broken() + "|" + dpsFront + "|" + statusTier;
    }

    private static double activeStatusValue(BattleContext context, BattleRuntimeState state) {
        double value = 0.0;
        int[] ids = state.statusIds();
        int[] remainings = state.statusRemainings();
        boolean[] passives = state.statusIsPassive();
        for (int index = 0; index < ids.length; index++) {
            if (passives[index] || remainings[index] <= 0) {
                continue;
            }
            double turns = Math.min(6, Math.max(1, remainings[index]));
            double unit = BUFF_UNIT;
            var status = context.statusCatalog().findById(ids[index]);
            if (status.isPresent()) {
                SpecialStatusIr ir = status.get();
                if (ir.removeDebuff() || ir.debuffGuard()) {
                    unit = DEBUFF_UNIT;
                } else if (ir.removeBuff()) {
                    unit = DEBUFF_UNIT;
                }
                if (ir.category() != null && ir.category().toLowerCase().contains("zone")) {
                    unit = ZONE_UNIT;
                }
            }
            value += turns * unit;
        }
        return value;
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }
}
