package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.TurnDecision;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 束搜索求解器的核心行为测试，覆盖分析、剪枝、对称性、固定约束、取消与目标回放。
 */
class BeamSearchRotationSolverTest {

    private static final double TOLERANCE = 1e-6;

    @Test
    void stage1AnalysisWarmCallFinishesWithinTwentyMilliseconds() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 3);

        Stage1RecipeAnalyzer.RecipeProfile warm = Stage1RecipeAnalyzer.analyze(context, options);
        long start = System.nanoTime();
        Stage1RecipeAnalyzer.RecipeProfile profile = Stage1RecipeAnalyzer.analyze(context, options);
        long elapsedNanos = System.nanoTime() - start;

        assertTrue(elapsedNanos < 20_000_000L, "Stage 1 分析耗时超过 20ms: " + elapsedNanos + "ns");
        assertEquals(warm.mainDpsMemberIndex(), profile.mainDpsMemberIndex());
        assertEquals(0, profile.mainDpsMemberIndex());
        assertTrue(profile.member(0).hasBurst());
    }

    @Test
    void stage1AnalysisRespectsExplicitMainDpsMemberIndex() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        SolveOptions options = new SolveOptions(
                3, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 4,
                List.of(), true, 16, 1000L, 3, 40, 1.0);

        Stage1RecipeAnalyzer.RecipeProfile profile = Stage1RecipeAnalyzer.analyze(context, options);

        assertEquals(4, profile.mainDpsMemberIndex());
    }

    @Test
    void stage1AnalysisFlagsBuffDebuffZoneAndEternalSkills() {
        CompiledMasterData data = SolverGoldenTestSupport.loadMasterData();
        BattleContext base = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"), data);
        Stage1RecipeAnalyzer.RecipeProfile profile = Stage1RecipeAnalyzer.analyze(
                base, SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 2));

        Stage1RecipeAnalyzer.SkillProfile buff = profile.member(1).findSkill(46001407);
        assertTrue(buff.buff(), "应标记纯增益技能");
        assertFalse(buff.attack());

        Stage1RecipeAnalyzer.SkillProfile debuff = profile.member(1).findSkill(46001405);
        assertTrue(debuff.buff());
        assertTrue(debuff.attack());

        BattleContext zoneContext = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("05a-mid-hit-dp-break"), data);
        Stage1RecipeAnalyzer.RecipeProfile zoneProfile = Stage1RecipeAnalyzer.analyze(
                zoneContext, SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 2));
        Stage1RecipeAnalyzer.SkillProfile zone = zoneProfile.member(2).findSkill(46001461);
        assertTrue(zone.zone(), "应标记领域技能");
        assertTrue(zone.attack());

        BattleContext eternalContext = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("03-double-atk-eternal-def"), data);
        Stage1RecipeAnalyzer.RecipeProfile eternalProfile = Stage1RecipeAnalyzer.analyze(
                eternalContext, SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 2));
        Stage1RecipeAnalyzer.SkillProfile eternal = eternalProfile.member(4).findSkill(46001411);
        assertTrue(eternal.debuff(), "应标记永久减益技能");
        assertTrue(eternal.eternalDebuff(), "应标记永久减益");
        assertTrue(eternal.buff(), "弱点与耐性修正同时属于增益分类");
    }

    @Test
    void redundantEternalDebuffsAndActiveZoneArePruned() {
        CompiledMasterData data = SolverGoldenTestSupport.loadMasterData();
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("03-double-atk-eternal-def"), data);
        CompiledSkill eternal = findSkill(context, 4, 46001411);
        BattleRuntimeState initial = new BattleSimulator().initialState(context);
        var resistDown = context.statusCatalog().findByLabel("SpecialStatus.ResistDown").orElseThrow();
        MutableBattleState mutable = initial.toMutable();
        mutable.addStatus(resistDown.id(), 45.0, -1, 0, 0, false, EffectExitCond.ETERNAL);
        BattleRuntimeState stateWithStatus = mutable.freeze();

        assertTrue(DecisionGenerator.isRedundantEternalOrZone(context, stateWithStatus, eternal),
                "已生效的永久减益应判定为冗余");

        BattleContext zoneContext = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("05a-mid-hit-dp-break"), data);
        CompiledSkill zoneSkill = findSkillInMasterData(data, 46005222);
        BattleRuntimeState zoneState = new BattleSimulator().initialState(zoneContext).toMutable().freeze();
        assertFalse(DecisionGenerator.isRedundantEternalOrZone(zoneContext, zoneState, zoneSkill));

        BattleRuntimeState zoneActive = new BattleSimulator().initialState(zoneContext).toMutable().freeze();
        MutableBattleState zoneMutable = zoneActive.toMutable();
        var zoneStatus = zoneContext.statusCatalog().findByType("Zone").getFirst();
        zoneMutable.addStatus(zoneStatus.id(), 1.0, -1, 2, -1, false, EffectExitCond.ETERNAL);
        assertTrue(DecisionGenerator.isRedundantEternalOrZone(
                zoneContext, zoneMutable.freeze(), zoneSkill));
    }

    @Test
    void redundantDefenseAndWeaknessEternalDebuffsAreDetectedWithoutAttackParts() {
        CompiledMasterData data = SolverGoldenTestSupport.loadMasterData();
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("03-double-atk-eternal-def"), data);
        CompiledSkill skill = findSkill(context, 4, 46001411);
        BattleRuntimeState initial = new BattleSimulator().initialState(context);

        assertTrue(DecisionGenerator.isRedundantEternalOrZone(initial, skill),
                "永久防御/耐性减益应被识别为永久减益类技能");

        CompiledSkill defenseSkill = findSkill(context, 0, 46001311);
        assertFalse(DecisionGenerator.isRedundantEternalOrZone(initial, defenseSkill),
                "带攻击部位的技能不属于纯永久减益");
    }

    @Test
    void wastedOneCountBuffIsPrunedOnFinalTurn() {
        CompiledMasterData data = SolverGoldenTestSupport.loadMasterData();
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"), data);
        CompiledSkill buffSkill = findSkill(context, 1, 46001407);
        BattleRuntimeState initial = new BattleSimulator().initialState(context);

        assertFalse(DecisionGenerator.isWastedOneCountBuff(initial, buffSkill, 12));
        assertTrue(DecisionGenerator.isWastedOneCountBuff(initial, buffSkill, 1));

        MutableBattleState finalTurn = initial.toMutable();
        finalTurn.setTurn(11);
        assertTrue(DecisionGenerator.isWastedOneCountBuff(finalTurn.freeze(), buffSkill, 12));
    }

    @Test
    void spInfeasibleBranchIsFlaggedWhileNormalAttackFallbackRemainsLegal() {
        CompiledMasterData data = SolverGoldenTestSupport.loadMasterData();
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("03-double-atk-eternal-def"), data);
        SolveOptions options = new SolveOptions(
                2, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 3,
                List.of(), true, 8, 2000L, 2, 40, 1.0);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        BattleRuntimeState initial = new BattleSimulator().initialState(context);
        MutableBattleState lowSp = initial.toMutable();
        lowSp.setSp(3, 1);
        BattleRuntimeState lowSpState = lowSp.freeze();
        CompiledSkill nonBurst = findSkill(context, 3, 46005120);

        assertTrue(recipe.estimatedBurstSpCost() >= 10, "主输出爆发技能消耗应被识别");
        BattleRuntimeState turnStartState = lowSpState;
        assertTrue(DecisionGenerator.isSpInfeasibleForBurst(
                context, recipe, options, turnStartState, 3, nonBurst),
                "剩余回合不足以攒够爆发 SP 时，非爆发技能分支应被剪枝");

        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState normalState = lowSpState.toMutable();
        normalState.swapOrder(0, 3);
        ActionChoice normal = new ActionChoice(3, -1, BattleRuntimeState.ENEMY_TARGET_INDEX);
        assertTrue(simulator.actionResolver().validate(context, normalState, normal).isEmpty());
    }

    @Test
    void survivalCheckRejectsDpAndHpBothZero() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        BattleRuntimeState initial = new BattleSimulator().initialState(context);
        MutableBattleState damaged = initial.toMutable();
        damaged.setDp(0, 0.0);
        damaged.setHp(0, 0.0);
        assertTrue(DecisionGenerator.isSurvivalViolated(damaged.freeze()));

        MutableBattleState alive = initial.toMutable();
        alive.setDp(0, 1.0);
        alive.setHp(0, 0.0);
        assertFalse(DecisionGenerator.isSurvivalViolated(alive.freeze()));
    }

    @Test
    void symmetryBreakingNormalizesBacklinePermutationAndSupportOrder() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        BattleRuntimeState initial = new BattleSimulator().initialState(context);
        MutableBattleState swapped = initial.toMutable();
        swapped.swapOrder(3, 5);
        BattleRuntimeState permuted = swapped.freeze();

        assertEquals(
                DecisionGenerator.canonicalTranspositionKey(initial),
                DecisionGenerator.canonicalTranspositionKey(permuted));

        List<ActionChoice> actions = List.of(
                new ActionChoice(2, 46002408, 2),
                new ActionChoice(0, 46040203, -1),
                new ActionChoice(1, 46001407, 1));
        List<ActionChoice> canonical = DecisionGenerator.canonicalizeSupportOrder(actions, context);
        List<ActionChoice> supports = canonical.stream()
                .filter(action -> DecisionGenerator.isPureSupportAction(context, action))
                .toList();
        for (int index = 1; index < supports.size(); index++) {
            assertTrue(supports.get(index - 1).memberIndex() <= supports.get(index).memberIndex());
        }
    }

    @Test
    void pinnedTurnFieldsAreStrictlyAdheredTo() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        PinnedTurn pin = new PinnedTurn(
                1,
                0,
                0,
                List.of(0, 1, 3),
                List.of(
                        new PinnedAction(0, -1, -1),
                        new PinnedAction(1, -1, -1),
                        new PinnedAction(3, -1, -1)));
        SolveOptions options = new SolveOptions(
                2, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(pin), true, 8, 5000L, 3, 40, 1.0);
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            SolveResult result = solver.solve(new SolveRequest(context, options, null, null));

            assertFalse(result.cancelled());
            assertFalse(result.candidates().isEmpty());
            for (SolveCandidate candidate : result.candidates()) {
                TurnDecision first = candidate.decisions().getFirst();
                assertEquals(0, first.preOdLevel());
                assertEquals(0, first.postOdLevel());
                assertEquals(List.of(0, 1, 3), first.actions().stream()
                        .map(ActionChoice::memberIndex).toList());
                for (PinnedAction action : pin.actions()) {
                    assertTrue(first.actions().stream().anyMatch(choice ->
                            choice.memberIndex() == action.memberIndex()
                                    && choice.skillId() == action.skillId()
                                    && choice.targetIndex() == action.targetIndex()),
                            "固定行动未被严格执行: " + action);
                }
            }
        }
    }

    @Test
    void pinnedBacklineActionSwapsMemberToFrontWithoutExplicitFrontOrder() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        PinnedTurn pin = new PinnedTurn(
                1,
                null,
                null,
                null,
                List.of(new PinnedAction(4, -1, -1)));
        SolveOptions options = new SolveOptions(
                1, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(pin), true, 8, 5000L, 2, 40, 1.0);
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            SolveResult result = solver.solve(new SolveRequest(context, options, null, null));

            assertFalse(result.candidates().isEmpty());
            for (SolveCandidate candidate : result.candidates()) {
                TurnDecision decision = candidate.decisions().getFirst();
                assertFalse(decision.swaps().isEmpty(), "后排角色必须通过换位进入前排");
                assertTrue(decision.actions().stream().anyMatch(action ->
                        action.memberIndex() == 4 && action.skillId() == -1));
                assertTrue(candidate.turnResults().getFirst().log().stream()
                        .filter(entry -> entry instanceof com.hbr.planner.simulator.ActionLog)
                        .map(entry -> (com.hbr.planner.simulator.ActionLog) entry)
                        .anyMatch(log -> log.memberIndex() == 4 && log.skillId() == -1));
            }
        }
    }

    @Test
    void impossiblePinsThrowIllegalArgumentException() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        PinnedTurn unaffordableOd = new PinnedTurn(
                1, 3, null, null, List.of(new PinnedAction(0, -1, -1)));
        SolveOptions odOptions = new SolveOptions(
                1, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(unaffordableOd), true, 4, 2000L, 1, 40, 1.0);
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            assertThrows(IllegalArgumentException.class,
                    () -> solver.solve(new SolveRequest(context, odOptions, null, null)));
        }

        PinnedTurn unequippedSkill = new PinnedTurn(
                1, null, null, null, List.of(new PinnedAction(0, 46001407, 1)));
        SolveOptions skillOptions = new SolveOptions(
                1, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(unequippedSkill), true, 4, 2000L, 1, 40, 1.0);
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            assertThrows(IllegalArgumentException.class,
                    () -> solver.solve(new SolveRequest(context, skillOptions, null, null)));
        }
    }

    @Test
    void preSetCancelFlagReturnsCancelledResult() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 2);
        AtomicBoolean cancelFlag = new AtomicBoolean(true);
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            SolveResult result = solver.solve(new SolveRequest(context, options, cancelFlag, null));

            assertTrue(result.cancelled());
        }
    }

    @Test
    void cancelFlagTriggeredByProgressListenerReturnsCancelledResult() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 4);
        AtomicBoolean cancelFlag = new AtomicBoolean(false);
        AtomicInteger callbacks = new AtomicInteger();
        SolveProgressListener listener = progress -> {
            callbacks.incrementAndGet();
            cancelFlag.set(true);
        };
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            SolveResult result = solver.solve(new SolveRequest(context, options, cancelFlag, listener));

            assertTrue(result.cancelled());
            assertTrue(callbacks.get() >= 1);
        }
    }

    @Test
    void allObjectivesRunOnWorkerThreadReplayLegallyAndPopulateRisk() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        for (OptimizationObjective objective : OptimizationObjective.values()) {
            SolveOptions options = new SolveOptions(
                    3, true, objective, 0, List.of(), true, 12, 4000L, 3, 40, 1.0);
            try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
                SolveResult result = solver.solve(new SolveRequest(context, options, null, null));

                assertFalse(result.cancelled());
                assertTrue(result.workerThreadName().startsWith(SolverExecutorFactory.WORKER_THREAD_PREFIX));
                assertFalse(result.candidates().isEmpty());
                for (SolveCandidate candidate : result.candidates()) {
                    SolverGoldenTestSupport.ReplayOutcome replay =
                            SolverGoldenTestSupport.replay(context, candidate);
                    assertEquals(candidate.totalDamage(), replay.finalState().totalDamage(), TOLERANCE);
                    assertEquals(candidate.totalDamage(), replay.loggedDamage(), TOLERANCE);
                    if (candidate.totalDamage() > 0.0) {
                        assertNotNull(candidate.burstRisk(), "有伤害候选必须包含 burstRisk");
                        assertNotNull(candidate.burstDistribution(), "有伤害候选必须包含 burstDistribution");
                    }
                    if (objective == OptimizationObjective.MAX_SCORE) {
                        assertTrue(candidate.estimatedScore() > 0.0);
                        assertEquals(candidate.estimatedScore(), candidate.objectiveValue(), TOLERANCE);
                    }
                }
            }
        }
    }

    @Test
    void repeatedRunsProduceIdenticalStateHashRankingsAndDamages() {
        BattleContext context = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        SolveOptions options = new SolveOptions(
                3, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(), true, 12, 5000L, 3, 40, 1.0);
        SolveRequest request = new SolveRequest(context, options, null, null);
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            SolveResult first = solver.solve(request);
            SolveResult second = solver.solve(request);

            assertEquals(first.finalStateHash(), second.finalStateHash());
            assertEquals(first.candidates().size(), second.candidates().size());
            for (int index = 0; index < first.candidates().size(); index++) {
                SolveCandidate left = first.candidates().get(index);
                SolveCandidate right = second.candidates().get(index);
                assertEquals(left.rank(), right.rank());
                assertEquals(left.objectiveValue(), right.objectiveValue(), TOLERANCE);
                assertEquals(left.totalDamage(), right.totalDamage(), TOLERANCE);
                assertEquals(left.maxSingleDamage(), right.maxSingleDamage(), TOLERANCE);
            }
        }
    }

    private static CompiledSkill findSkill(BattleContext context, int memberIndex, int skillId) {
        return context.party().get(memberIndex).skills().stream()
                .map(loadout -> loadout.skill())
                .filter(skill -> skill.id() == skillId)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("找不到技能: " + skillId));
    }

    private static CompiledSkill findSkillInMasterData(CompiledMasterData data, int skillId) {
        return data.skills().stream()
                .filter(skill -> skill.id() == skillId)
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("找不到技能: " + skillId));
    }
}


