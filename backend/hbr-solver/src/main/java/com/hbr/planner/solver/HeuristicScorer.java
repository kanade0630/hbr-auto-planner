package com.hbr.planner.solver;

import com.hbr.planner.core.score.ScoreCalculator;
import com.hbr.planner.core.score.ScoreInput;
import com.hbr.planner.core.score.ScoreResult;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;

import java.util.Locale;
import java.util.OptionalDouble;

/**
 * 对搜索中的中间状态进行启发式排序与终局目标计算。
 */
public final class HeuristicScorer {

    private static final double HIGH_BUFF_WEIGHT = 0.18;
    private static final double CRIT_BUFF_WEIGHT = 0.16;
    private static final double DEBUFF_WEIGHT = 0.22;
    private static final double ZONE_WEIGHT = 0.24;
    private static final double MINOR_STATUS_WEIGHT = 0.08;
    private static final double BASE_DAMAGE_SCALE = 10_000.0;
    private static final double BASE_EX_SCORE_SCALE = 25.0;
    private static final double BASE_NORMAL_SCORE_SCALE = 10_000.0;
    private static final int ETERNAL_ORDINAL = EffectExitCond.ETERNAL.ordinal();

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
            case MAX_SCORE -> calcScoreResult(context, options, state).totalScore();
        };
    }

    private static ScoreResult calcScoreResult(
            BattleContext context,
            SolveOptions options,
            BattleRuntimeState state
    ) {
        return ScoreCalculator.calcScore(new ScoreInput(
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
        ));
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
        double totalDamage = state.totalDamage();
        double maxDamage = state.maxSingleDamage();
        boolean isExScore = options.objective() == OptimizationObjective.MAX_SCORE
                && context.mode() == BattleMode.EX;

        double damageBase;
        double potentialScale;
        switch (options.objective()) {
            case MAX_SINGLE_BURST -> {
                damageBase = maxDamage * 0.85 + totalDamage * 0.08;
                potentialScale = Math.max(BASE_DAMAGE_SCALE, Math.max(maxDamage * 0.25, totalDamage * 0.12));
            }
            case MAX_TOTAL_DAMAGE -> {
                damageBase = totalDamage;
                potentialScale = Math.max(BASE_DAMAGE_SCALE, Math.max(maxDamage * 0.25, totalDamage * 0.15));
            }
            case MAX_SCORE -> {
                // Subtract constant base/shield score so EX's 200k baseline does not mask setup progress.
                ScoreResult scoreResult = calcScoreResult(context, options, state);
                double damageScoreTerm = scoreResult.damageScore() * scoreResult.turnCoeff() * scoreResult.modifier();
                damageBase = damageScoreTerm + totalDamage * (isExScore ? 0.0001 : 0.1);
                double baseScale = isExScore ? BASE_EX_SCORE_SCALE : BASE_NORMAL_SCORE_SCALE;
                potentialScale = Math.max(baseScale, Math.max(damageScoreTerm * 0.25,
                        totalDamage * (isExScore ? 0.00005 : 0.12)));
            }
            default -> throw new IllegalStateException("Unsupported objective: " + options.objective());
        }

        double breakProgress = 0.0;
        if (!state.broken() && context.enemy().maxBreakRate() > 0) {
            breakProgress = clamp(state.breakRate() / context.enemy().maxBreakRate(), 0.0, 1.0);
        } else if (state.broken()) {
            breakProgress = 1.0;
        }
        double breakValue = breakProgress * potentialScale * 0.20;

        double statusValue = activeStatusValue(context, state, potentialScale);

        double odRatio = clamp(state.odGauge() / 100.0, 0.0, context.mode() == BattleMode.EX ? 5.0 : 3.0);
        double odReadiness = odRatio * potentialScale * (state.activeOdLevel() > 0 ? 0.10 : 0.08);
        if (state.activeOdLevel() > 0) {
            odReadiness += (state.activeOdLevel() * 0.12 + state.odTurnsRemaining() * 0.04) * potentialScale;
        }
        int availableOdLevel = Math.min(
                context.mode() == BattleMode.EX ? 5 : 3,
                (int) Math.floor((state.odGauge() + 1e-9) / 100.0));
        if (state.activeOdLevel() == 0 && availableOdLevel > 0) {
            odReadiness += availableOdLevel * potentialScale * 0.06;
        }

        // Keep SP hoarding bonus small relative to active buffs/debuffs so spending SP on setup wins.
        double spUnit = potentialScale * 0.003;
        int mainDps = recipe.mainDpsMemberIndex();
        double spReserve = state.sp(mainDps) * spUnit * 2.0;
        double teamSpReserve = 0.0;
        for (int member = 0; member < state.partySize(); member++) {
            teamSpReserve += Math.max(0, state.sp(member) - 5) * spUnit * 0.4;
        }
        double burstReadyBonus = 0.0;
        Stage1RecipeAnalyzer.MemberProfile dpsProfile = recipe.member(mainDps);
        if (dpsProfile.hasBurst() && state.sp(mainDps) >= recipe.estimatedBurstSpCost()) {
            burstReadyBonus = potentialScale * 0.05;
        }

        double survivalPenalty = 0.0;
        if (options.survivalCheckEnabled()) {
            for (int member = 0; member < state.partySize(); member++) {
                if (state.dp(member) <= 0 && state.hp(member) <= 0) {
                    survivalPenalty += Math.max(potentialScale * 0.5, totalDamage * 0.25);
                } else if (state.dp(member) <= 0) {
                    survivalPenalty += Math.max(potentialScale * 0.05, maxDamage * 0.02);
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

    private static double activeStatusValue(
            BattleContext context,
            BattleRuntimeState state,
            double potentialScale
    ) {
        double weightSum = 0.0;
        int[] ids = state.statusIds();
        double[] values = state.statusValues();
        int[] remainings = state.statusRemainings();
        boolean[] passives = state.statusIsPassive();
        int[] exitConds = state.statusExitConds();
        for (int index = 0; index < ids.length; index++) {
            boolean eternal = exitConds[index] == ETERNAL_ORDINAL;
            if (passives[index] || (!eternal && remainings[index] <= 0)) {
                continue;
            }
            double durationFactor = eternal
                    ? 1.35
                    : 0.70 + 0.20 * Math.min(4, Math.max(1, remainings[index]));
            double absVal = Math.abs(values[index]);
            // Simulator stores fractions (e.g. 0.75) while tests may pass percentages (e.g. 75.0).
            double normalizedMag = absVal > 3.0 ? absVal / 100.0 : absVal;
            double magFactor = normalizedMag <= 0.0 ? 0.8 : clamp(normalizedMag / 0.50, 0.5, 2.0);
            double weight = classifyStatusWeight(context, ids[index]);
            weightSum += weight * durationFactor * magFactor;
        }
        return weightSum * potentialScale;
    }

    private static double classifyStatusWeight(BattleContext context, int statusId) {
        var status = context.statusCatalog().findById(statusId);
        if (status.isEmpty()) {
            return MINOR_STATUS_WEIGHT;
        }
        SpecialStatusIr ir = status.get();
        String type = ir.type() == null ? "" : ir.type();
        String typeLower = type.toLowerCase(Locale.ROOT);
        String categoryLower = ir.category() == null ? "" : ir.category().toLowerCase(Locale.ROOT);

        if (typeLower.contains("zone") || typeLower.contains("territory") || categoryLower.contains("zone")) {
            return ZONE_WEIGHT;
        }
        if (type.equals("DefenseDown")
                || type.equals("Fragile")
                || type.startsWith("ResistDown")
                || type.equals("DamageRateResistDown")
                || type.equals("BorderRefPDownByAdmiral")) {
            return DEBUFF_WEIGHT;
        }
        if (type.startsWith("AttackUp")
                || type.equals("MindEye")
                || type.equals("Funnel")
                || type.equals("BuffCharge")
                || type.equals("Charge")
                || type.equals("DamageUpByOverDrive")
                || type.equals("PrayingEelFormHornBuff")) {
            return HIGH_BUFF_WEIGHT;
        }
        if (type.equals("CriticalRateUp") || type.equals("CriticalDamageUp")) {
            return CRIT_BUFF_WEIGHT;
        }
        if (ir.removeDebuff() || ir.debuffGuard() || ir.removeBuff()) {
            return MINOR_STATUS_WEIGHT * 1.2;
        }
        return MINOR_STATUS_WEIGHT;
    }

    private static double clamp(double value, double low, double high) {
        return Math.max(low, Math.min(high, value));
    }
}
