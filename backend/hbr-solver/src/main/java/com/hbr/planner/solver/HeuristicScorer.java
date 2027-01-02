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
import com.hbr.planner.simulator.ElementTranscendenceConfig;
import com.hbr.planner.simulator.SynchroConfig;

import java.util.IdentityHashMap;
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
        double maxBreak = Math.max(
                context.enemy().maxBreakRate(),
                Math.max(state.maxBreakRateOverride(), state.breakRate()));
        if (state.broken()) {
            // 破盾后继续区分破坏率堆高进度，避免 150% 与 900%+ 的中间态评分相同。
            double rateRatio = maxBreak > 1.0
                    ? clamp((state.breakRate() - 1.0) / (maxBreak - 1.0), 0.0, 1.0)
                    : 1.0;
            breakProgress = 0.5 + 0.5 * rateRatio;
        } else if (maxBreak > 0) {
            breakProgress = clamp(state.breakRate() / maxBreak, 0.0, 1.0) * 0.5;
        }
        double breakValue = breakProgress * potentialScale * 0.20;

        double statusValue = activeStatusValue(context, state, potentialScale);

        double gaugeBonus = 0.0;
        if (context.synchro().isActive()) {
            gaugeBonus += clamp(state.synchroGauge() / SynchroConfig.MAX_GAUGE, 0.0, 1.0)
                    * potentialScale * 0.08;
        }
        if (context.elementTranscendence().isActive()) {
            gaugeBonus += clamp(
                    state.elementTranscendenceGauge() / ElementTranscendenceConfig.MAX_GAUGE, 0.0, 1.0)
                    * potentialScale * 0.08;
        }
        int moraleSum = 0;
        for (int member = 0; member < state.partySize(); member++) {
            moraleSum += Math.min(10, Math.max(0, state.morale(member)));
        }
        double moraleBonus = (moraleSum / (10.0 * Math.max(1, state.partySize())))
                * potentialScale * 0.05;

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

        return damageBase + breakValue + statusValue + gaugeBonus + moraleBonus + odReadiness
                + spReserve + teamSpReserve + burstReadyBonus - survivalPenalty;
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
        int count = state.statusCount();
        for (int index = 0; index < count; index++) {
            int exitCond = state.statusExitCond(index);
            boolean eternal = exitCond == ETERNAL_ORDINAL;
            int remaining = state.statusRemaining(index);
            if (state.statusIsPassive(index) || (!eternal && remaining <= 0)) {
                continue;
            }
            double durationFactor = eternal
                    ? 1.35
                    : 0.70 + 0.20 * Math.min(4, Math.max(1, remaining));
            double absVal = Math.abs(state.statusValue(index));
            double magFactor = absVal <= 0.0 ? 0.8 : clamp(absVal / 0.50, 0.5, 2.0);
            double weight = classifyStatusWeight(context, state.statusId(index));
            weightSum += weight * durationFactor * magFactor;
        }
        return weightSum * potentialScale;
    }

    /** 按 SpecialStatusIr 实例身份缓存权重，避免每次状态评分重复 Optional、toLowerCase 与字符串检索。 */
    private static final ThreadLocal<IdentityHashMap<SpecialStatusIr, Double>> STATUS_WEIGHT_CACHE =
            ThreadLocal.withInitial(IdentityHashMap::new);

    private static double classifyStatusWeight(BattleContext context, int statusId) {
        SpecialStatusIr ir = context.statusCatalog().rawById(statusId);
        if (ir == null) {
            return MINOR_STATUS_WEIGHT;
        }
        IdentityHashMap<SpecialStatusIr, Double> cache = STATUS_WEIGHT_CACHE.get();
        Double cached = cache.get(ir);
        if (cached != null) {
            return cached;
        }
        double weight = computeStatusWeight(ir);
        cache.put(ir, weight);
        return weight;
    }

    private static double computeStatusWeight(SpecialStatusIr ir) {
        String type = ir.type() == null ? "" : ir.type();
        String category = ir.category() == null ? "" : ir.category();
        String typeLower = type.toLowerCase(java.util.Locale.ROOT);
        String categoryLower = category.toLowerCase(java.util.Locale.ROOT);

        if (typeLower.contains("zone") || typeLower.contains("territory") || categoryLower.contains("zone")) {
            return ZONE_WEIGHT;
        }
        if (type.equals("DefenseDown")
                || type.equals("Fragile")
                || type.startsWith("ResistDown")
                || type.equals("DamageRateResistDown")
                || type.equals("BorderRefPDownByAdmiral")
                || type.equals("Disaster")
                || type.equals("Misfortune")
                || type.equals("Hacking")
                || type.equals("GreatDisaster")) {
            return DEBUFF_WEIGHT;
        }
        if (type.startsWith("AttackUp")
                || type.equals("MindEye")
                || type.equals("Funnel")
                || type.equals("BuffCharge")
                || type.equals("Charge")
                || type.equals("DamageUpByOverDrive")
                || type.equals("PrayingEelFormHornBuff")
                || type.equals("GiveAttackBuffUp")
                || type.equals("GiveAttackBuffUpFront")
                || type.equals("GiveDebuffUp")
                || type.equals("GiveDefenseDebuffUp")
                || type.equals("GiveDebuffTurnUp")) {
            return HIGH_BUFF_WEIGHT;
        }
        if (type.equals("CriticalRateUp")
                || type.equals("CriticalDamageUp")
                || type.equals("HighBoost")
                || type.equals("Morale")
                || type.equals("FightingSpirit")
                || type.equals("Motivation")) {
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
