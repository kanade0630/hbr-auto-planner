package com.hbr.planner.server.web;

import com.hbr.planner.core.prob.DamageRiskSummary;
import com.hbr.planner.core.prob.FloatDistribution;
import com.hbr.planner.core.prob.FloatProbCalculator;
import com.hbr.planner.core.score.ScoreCalculator;
import com.hbr.planner.core.score.ScoreInput;
import com.hbr.planner.core.score.ScoreResult;
import com.hbr.planner.server.battle.BattleContextAssembler;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.ProbabilisticMode;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnResult;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalDouble;
import java.util.function.DoubleUnaryOperator;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 手动复演模拟接口。 */
@RestController
@RequestMapping("/api/v1")
public class SimulateController {

    private final BattleContextAssembler assembler;

    public SimulateController(BattleContextAssembler assembler) {
        this.assembler = assembler;
    }

    @PostMapping("/simulate")
    public SimulateResponse simulate(@RequestBody SimulateRequest request) {
        if (request == null || request.setup() == null) {
            throw new IllegalArgumentException("setup 不能为空");
        }
        BattleContext ctx = assembler.assemble(request.setup());
        boolean incomingOverride = request.incomingDamageMode() != null
                && request.incomingDamageMode() != ctx.incomingDamageMode();
        boolean probabilisticOverride = request.probabilisticMode() != null
                && request.probabilisticMode() != ctx.probabilisticMode();
        if (incomingOverride || probabilisticOverride) {
            ctx = withBattleModes(
                    ctx,
                    incomingOverride ? request.incomingDamageMode() : ctx.incomingDamageMode(),
                    probabilisticOverride ? request.probabilisticMode() : ctx.probabilisticMode());
        }
        List<TurnDecisionDto> turns = request.turns() == null ? List.of() : request.turns();
        if (turns.size() > ctx.maxTurns()) {
            throw new IllegalArgumentException("turns 数量不能超过 maxTurns");
        }
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState state = simulator.initialState(ctx);
        List<TurnSimulationRecord> records = new ArrayList<>();
        for (int index = 0; index < turns.size(); index++) {
            TurnDecisionDto dto = turns.get(index);
            if (dto == null) {
                throw new IllegalArgumentException("回合决策不能为空");
            }
            TurnDecision decision = new TurnDecision(
                    dto.preOdLevel() == null ? 0 : dto.preOdLevel(),
                    dto.swaps() == null ? List.of() : dto.swaps(),
                    dto.actions() == null ? List.of() : dto.actions(),
                    dto.postOdLevel() == null ? 0 : dto.postOdLevel(),
                    dto.roleAbilityActivations() == null ? List.of() : dto.roleAbilityActivations());
            TurnResult result = simulator.stepTurn(ctx, state, decision);
            state = result.state();
            records.add(new TurnSimulationRecord(index, BattleStateSnapshot.from(ctx, state), result.log()));
        }
        int executedTurns = records.size();
        BattleStateSnapshot finalState = BattleStateSnapshot.from(ctx, state);
        ScoreResult score = estimateScore(ctx, finalState, executedTurns, request.scoreOptions());
        FloatRiskReport floatRisk = estimateFloatRisk(finalState, request.floatProbOptions());
        return new SimulateResponse(records, finalState, score, floatRisk);
    }

    /** 返回替换我方受击伤害结算口径与概率求值口径后的战斗上下文副本。 */
    private static BattleContext withBattleModes(
            BattleContext context,
            IncomingDamageMode incomingDamageMode,
            ProbabilisticMode probabilisticMode) {
        return new BattleContext(
                context.mode(),
                context.config(),
                context.party(),
                context.enemy(),
                context.activeRules(),
                context.statusCatalog(),
                context.maxTurns(),
                context.summonCatalog(),
                context.synchro(),
                incomingDamageMode,
                probabilisticMode,
                context.initialExtraEnemies(),
                context.elementTranscendence(),
                context.exOdOverride());
    }

    private static ScoreResult estimateScore(BattleContext ctx, BattleStateSnapshot finalState,
            int executedTurns, ScoreEstimateOptions options) {
        ScoreEstimateOptions opts = options == null
                ? new ScoreEstimateOptions(null, null, null, null, null, null) : options;
        int difficulty = opts.difficulty() == null ? 40 : opts.difficulty();
        int targets = opts.targets() == null ? 1 : opts.targets();
        double bonusDmg = opts.bonusDmg() == null ? 0.0 : opts.bonusDmg();
        double damageCoeff = opts.damageCoeff() == null ? 1.0 : opts.damageCoeff();
        double modifier = opts.modifier() == null ? 1.0 : opts.modifier();
        boolean hasShield = Boolean.TRUE.equals(opts.hasShield());
        int turn = Math.max(1, Math.max(finalState.turn(), executedTurns));
        return ScoreCalculator.calcScore(new ScoreInput(finalState.totalDamage(), targets, bonusDmg,
                OptionalDouble.empty(), difficulty, turn, hasShield, damageCoeff, modifier, ctx.mode(),
                OptionalDouble.empty(), OptionalDouble.empty()));
    }

    private static FloatRiskReport estimateFloatRisk(BattleStateSnapshot state, FloatProbOptions options) {
        FloatProbOptions opts = options == null
                ? new FloatProbOptions(null, null, null, null, null, null, null, null) : options;
        int hitCount = opts.hitCount() == null ? 1 : opts.hitCount();
        double[] weights = FloatProbCalculator.buildHitWeights(
                hitCount,
                opts.bodyWeights(),
                opts.superChain() == null ? 0 : opts.superChain(),
                opts.bigChain() == null ? 0 : opts.bigChain(),
                opts.midChain() == null ? 0 : opts.midChain(),
                opts.smallChain() == null ? 0 : opts.smallChain());
        double baseDamage = state.maxSingleDamage() > 0
                ? state.maxSingleDamage() : state.totalDamage();
        DoubleUnaryOperator attenuation = value -> value;
        DamageRiskSummary risk = FloatProbCalculator.evaluateDamageRisk(
                weights, baseDamage, attenuation, opts.targetDamage());
        FloatDistribution distribution = null;
        if (opts.samples() != null && opts.samples() >= 2) {
            distribution = FloatProbCalculator.computeDistribution(weights, opts.samples());
        }
        return new FloatRiskReport(risk, distribution);
    }

}
