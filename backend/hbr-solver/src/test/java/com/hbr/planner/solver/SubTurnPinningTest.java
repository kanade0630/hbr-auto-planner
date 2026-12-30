package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.PartMultipliers;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.TurnResult;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 验证 PinnedTurn 子回合维度、SolveOptions 去重键、转置键以及子回合钉选端到端执行。
 */
class SubTurnPinningTest {

    @Test
    void pinnedTurnSubTurnValidationAndLegacyConstructors() {
        IllegalArgumentException negative = assertThrows(
                IllegalArgumentException.class,
                () -> new PinnedTurn(1, null, null, null, List.of(), List.of(), -1));
        assertEquals("固定子回合序号不能为负数", negative.getMessage());

        PinnedTurn nullSubTurn = new PinnedTurn(1, null, null, null, List.of(), List.of(), null);
        assertNull(nullSubTurn.subTurn());
        assertEquals(0, nullSubTurn.resolvedSubTurn());

        PinnedTurn fiveArgs = new PinnedTurn(1, 1, 0, List.of(0, 1, 2), List.of());
        assertNull(fiveArgs.subTurn());
        assertEquals(0, fiveArgs.resolvedSubTurn());
        assertEquals(List.of(), fiveArgs.roleAbilityActivations());

        PinnedTurn sixArgs = new PinnedTurn(1, 1, 0, List.of(0, 1, 2), List.of(), List.of(2));
        assertNull(sixArgs.subTurn());
        assertEquals(0, sixArgs.resolvedSubTurn());
        assertEquals(List.of(2), sixArgs.roleAbilityActivations());

        PinnedTurn explicit = new PinnedTurn(1, 0, 0, null, List.of(), List.of(), 2);
        assertEquals(2, explicit.subTurn());
        assertEquals(2, explicit.resolvedSubTurn());
    }

    @Test
    void solveOptionsDeduplicatesByTurnAndResolvedSubTurn() {
        PinnedTurn nullPin = pin(1, null, 1, 0, List.of(0, 1, 2));
        PinnedTurn zeroPin = pin(1, 0, 1, 0, List.of(0, 1, 2));
        PinnedTurn zeroPinAgain = pin(1, 0, 0, 0, List.of(1, 0, 2));
        PinnedTurn firstSubPin = pin(1, 1, 0, 0, List.of(1, 0, 2));

        IllegalArgumentException mixedNullZero = assertThrows(
                IllegalArgumentException.class,
                () -> options(2, List.of(nullPin, zeroPin)));
        assertEquals("固定回合约束的回合与子回合序号不能重复", mixedNullZero.getMessage());

        assertThrows(IllegalArgumentException.class,
                () -> options(2, List.of(zeroPin, zeroPinAgain)));

        SolveOptions allowed = assertDoesNotThrow(() -> options(2, List.of(zeroPin, firstSubPin)));
        assertEquals(2, allowed.pinnedTurns().size());
    }

    @Test
    void canonicalTranspositionKeyDistinguishesSuspendedNormalTurn() {
        BattleContext context = contextWithInitialOd(300.0);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState base = simulator.initialState(context);

        MutableBattleState activeMutable = base.toMutable();
        activeMutable.setSuspendedNormalTurn(true);
        BattleRuntimeState suspended = activeMutable.freeze();

        MutableBattleState inactiveMutable = base.toMutable();
        inactiveMutable.setSuspendedNormalTurn(false);
        BattleRuntimeState notSuspended = inactiveMutable.freeze();

        assertEquals(base.turn(), suspended.turn());
        assertEquals(base.subTurn(), suspended.subTurn());
        assertNotEquals(
                DecisionGenerator.canonicalTranspositionKey(notSuspended),
                DecisionGenerator.canonicalTranspositionKey(suspended));
    }

    @Test
    void decisionGeneratorMatchesExactSubTurnAndLegacySubTurnZero() {
        BattleContext context = contextWithInitialOd(300.0);
        BattleSimulator simulator = new BattleSimulator();
        // T1.0 使用 legacy 5 参构造（subTurn 为 null），T1.1 与 T1.2 使用显式子回合钉选。
        PinnedTurn pin10 = new PinnedTurn(1, 2, 0, List.of(0, 1, 2),
                List.of(new PinnedAction(0, -1, -1)), List.of());
        PinnedTurn pin11 = pin(1, 1, 0, 0, List.of(1, 0, 2));
        PinnedTurn pin12 = pin(1, 2, 0, 0, List.of(2, 1, 0));
        SolveOptions options = options(2, List.of(pin10, pin11, pin12));
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);

        BattleRuntimeState state = simulator.initialState(context);
        assertEquals(0, state.turn());
        assertEquals(0, state.subTurn());
        assertEquals(TurnKind.NORMAL, state.turnKind());
        assertTrue(state.odGauge() >= 200.0);

        List<TurnDecision> turn10Decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, state, 20);
        assertFalse(turn10Decisions.isEmpty());
        assertTrue(turn10Decisions.stream().allMatch(d ->
                d.preOdLevel() == 2 && d.postOdLevel() == 0));
        TurnResult result10 = simulator.stepTurn(context, state, turn10Decisions.getFirst());
        state = result10.state();
        // 档位 2 OD 持续 2 个子回合，T1.0 进入 OD 并挂起主回合，下一子回合为 T1.1 (OD)。
        assertEquals(0, state.turn());
        assertEquals(1, state.subTurn());
        assertEquals(TurnKind.OD, state.turnKind());
        assertTrue(state.suspendedNormalTurn());

        List<TurnDecision> turn11Decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, state, 20);
        assertFalse(turn11Decisions.isEmpty());
        assertTrue(turn11Decisions.stream().allMatch(d ->
                d.preOdLevel() == 0 && d.postOdLevel() == 0
                        && d.actions().stream().map(ActionChoice::memberIndex).toList()
                        .equals(List.of(1, 0, 2))));
        TurnResult result11 = simulator.stepTurn(context, state, turn11Decisions.getFirst());
        assertEquals(TurnKind.OD, spRecoveryLog(result11).turnKind());
        assertEquals(1, spRecoveryLog(result11).subTurn());
        state = result11.state();
        // OD 结束后恢复被挂起的主回合：仍处于主回合 1 内，subTurn 递增到 2，turnKind 恢复为 NORMAL。
        assertEquals(0, state.turn());
        assertEquals(2, state.subTurn());
        assertEquals(TurnKind.NORMAL, state.turnKind());
        assertFalse(state.suspendedNormalTurn());

        List<TurnDecision> turn12Decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, state, 20);
        assertFalse(turn12Decisions.isEmpty());
        // 若 legacy 钉选（subTurn=null）错误泄漏到子回合 2，这里会出现 preOdLevel=2。
        assertTrue(turn12Decisions.stream().allMatch(d ->
                d.preOdLevel() == 0 && d.postOdLevel() == 0
                        && d.actions().stream().map(ActionChoice::memberIndex).toList()
                        .equals(List.of(2, 1, 0))));

        // 不可满足的子回合钉选与主回合钉选异常文案分别带 1.1 与 1 标识。
        PinnedTurn impossibleSub = new PinnedTurn(
                1, 0, 0, null, List.of(new PinnedAction(0, 99999999, -1)), List.of(), 2);
        SolveOptions impossibleSubOptions = options(2, List.of(impossibleSub));
        BattleRuntimeState resumedState = state;
        IllegalArgumentException subError = assertThrows(IllegalArgumentException.class,
                () -> DecisionGenerator.generate(
                        simulator, context, impossibleSubOptions, recipe, resumedState, 10));
        assertTrue(subError.getMessage().contains("第 1.2 回合"), subError.getMessage());

        PinnedTurn impossibleMain = new PinnedTurn(
                1, 0, 0, null, List.of(new PinnedAction(0, 99999999, -1)), List.of(), null);
        SolveOptions impossibleMainOptions = options(2, List.of(impossibleMain));
        BattleRuntimeState fresh = simulator.initialState(context);
        IllegalArgumentException mainError = assertThrows(IllegalArgumentException.class,
                () -> DecisionGenerator.generate(
                        simulator, context, impossibleMainOptions, recipe, fresh, 10));
        assertTrue(mainError.getMessage().contains("第 1 回合"), mainError.getMessage());
        assertFalse(mainError.getMessage().contains("第 1.0 回合"), mainError.getMessage());
    }

    @Test
    void beamSearchHonorsSubTurnPinsAcrossOdAndResumedNormal() {
        BattleContext context = contextWithInitialOd(300.0);
        PinnedTurn pin10 = new PinnedTurn(1, 2, 0, List.of(0, 1, 2),
                List.of(new PinnedAction(0, -1, -1)), List.of(), 0);
        PinnedTurn pin11 = pin(1, 1, 0, 0, List.of(1, 0, 2));
        PinnedTurn pin12 = pin(1, 2, 0, 0, List.of(2, 1, 0));
        SolveOptions options = new SolveOptions(
                2, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(pin10, pin11, pin12), true, 16, 10000L, 3, 40, 1.0);

        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            SolveResult result = solver.solve(new SolveRequest(context, options, null, null));

            assertFalse(result.cancelled());
            assertFalse(result.candidates().isEmpty());
            for (SolveCandidate candidate : result.candidates()) {
                List<TurnDecision> decisions = candidate.decisions();
                List<TurnResult> results = candidate.turnResults();
                assertTrue(decisions.size() >= 4, "预期至少包含 T1.0/T1.1/T1.2 及下一主回合决策");

                // 第 0 步：T1.0 主回合开启 2 档前置 OD，本步类型切为 OD 并挂起主回合，进入 T1.1。
                assertEquals(2, decisions.get(0).preOdLevel());
                assertEquals(TurnKind.NORMAL, spRecoveryLog(results.get(0)).turnKind());
                assertEquals(0, spRecoveryLog(results.get(0)).subTurn());
                assertEquals(0, results.get(0).state().turn());
                assertEquals(1, results.get(0).state().subTurn());
                assertEquals(TurnKind.OD, results.get(0).state().turnKind());
                assertTrue(results.get(0).state().suspendedNormalTurn());

                // 第 1 步：T1.1 精确命中 subTurn=1 的 OD 子回合钉选（前排放到 1,0,2 且不开新 OD）。
                TurnDecision step11 = decisions.get(1);
                assertEquals(0, step11.preOdLevel());
                assertEquals(0, step11.postOdLevel());
                assertEquals(List.of(1, 0, 2), step11.actions().stream()
                        .map(ActionChoice::memberIndex).toList());
                assertEquals(TurnKind.OD, spRecoveryLog(results.get(1)).turnKind());
                assertEquals(1, spRecoveryLog(results.get(1)).subTurn());
                assertEquals(0, results.get(1).state().turn());
                assertEquals(2, results.get(1).state().subTurn());
                assertEquals(TurnKind.NORMAL, results.get(1).state().turnKind());
                assertFalse(results.get(1).state().suspendedNormalTurn());

                // 第 2 步：T1.2 精确命中 subTurn=2 的恢复主回合钉选，执行完毕后经敌方回合推进到 T2.0。
                TurnDecision step12 = decisions.get(2);
                assertEquals(0, step12.preOdLevel());
                assertEquals(0, step12.postOdLevel());
                assertEquals(List.of(2, 1, 0), step12.actions().stream()
                        .map(ActionChoice::memberIndex).toList());
                assertEquals(TurnKind.NORMAL, spRecoveryLog(results.get(2)).turnKind());
                assertEquals(2, spRecoveryLog(results.get(2)).subTurn());
                assertEquals(1, results.get(2).state().turn());
                assertEquals(0, results.get(2).state().subTurn());
                assertEquals(TurnKind.NORMAL, results.get(2).state().turnKind());
            }
        }
    }

    private static PinnedTurn pin(
            int turn,
            Integer subTurn,
            int preOd,
            int postOd,
            List<Integer> orderAndMembers
    ) {
        List<PinnedAction> actions = new ArrayList<>();
        for (int memberIndex : orderAndMembers) {
            actions.add(new PinnedAction(memberIndex, -1, -1));
        }
        List<Integer> frontOrder = orderAndMembers.size() == 3 ? orderAndMembers : null;
        return new PinnedTurn(turn, preOd, postOd, frontOrder, actions, List.of(), subTurn);
    }

    private static SolveOptions options(int targetTurns, List<PinnedTurn> pins) {
        return new SolveOptions(
                targetTurns, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                pins, true, 16, 5000L, 3, 40, 1.0);
    }

    private static TurnEventLog spRecoveryLog(TurnResult result) {
        return result.log().stream()
                .filter(entry -> entry instanceof TurnEventLog event
                        && "SP_RECOVERY".equals(event.phase()))
                .map(entry -> (TurnEventLog) entry)
                .findFirst()
                .orElseThrow(() -> new AssertionError("缺少 SP_RECOVERY 事件日志"));
    }

    /**
     * 基于黄金轴 01 上下文附加开局 OD 回复被动，使初始 OD 槽达到指定百分点以上。
     */
    private static BattleContext contextWithInitialOd(double odPercent) {
        BattleContext base = SolverGoldenTestSupport.resolveContext(
                SolverGoldenTestSupport.requireGoldenSpec("01-normal-od3"));
        double powerValue = odPercent / 100.0;
        CompiledSkillPart part = new CompiledSkillPart(
                "test-initial-od",
                new EffectPrimitive.ModifyOverDrive("OverDrivePointUp", OdModifyMode.POINT_UP, false),
                TargetType.SELF,
                "",
                List.of(),
                List.of(powerValue, powerValue),
                List.of(),
                List.of(),
                0,
                0,
                new PartMultipliers(1.0, 1.0, 1.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                null);
        LocalizedText text = new LocalizedText("测试开局OD", "测试开局OD", "测试开局OD");
        CompiledPassive passive = new CompiledPassive(
                99000001,
                "Test.Start.InitialOD",
                text,
                text,
                EffectTiming.ON_BATTLE_START,
                "",
                100,
                0,
                0,
                "",
                List.of(part));

        List<PartyMember> party = new ArrayList<>(base.party().size());
        for (PartyMember member : base.party()) {
            List<CompiledPassive> passives = new ArrayList<>(member.passives());
            if (member.index() == 0) {
                passives.add(passive);
            }
            party.add(new PartyMember(
                    member.index(),
                    member.characterLabel(),
                    member.styleId(),
                    member.role(),
                    member.element(),
                    member.weaponType(),
                    member.stats(),
                    member.skills(),
                    passives,
                    member.equipment(),
                    member.limitBreak(),
                    member.initialSpBonus(),
                    member.team(),
                    member.elements()));
        }
        return new BattleContext(
                base.mode(),
                base.config(),
                party,
                base.enemy(),
                base.activeRules(),
                base.statusCatalog(),
                base.maxTurns());
    }
}
