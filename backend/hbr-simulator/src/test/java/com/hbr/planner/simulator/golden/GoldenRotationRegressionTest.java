package com.hbr.planner.simulator.golden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.SwapOp;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/** 黄金轮转通过 BattleSimulator 端到端回归的测试。 */
class GoldenRotationRegressionTest {

    private static final double TOLERANCE = 1e-6;

    @Test
    void allGoldenRotationsMatchSimulatorResults() throws IOException {
        List<GoldenRotationSpec> specs = GoldenRotationLoader.loadAll();
        assertEquals(6, specs.size(), "黄金轴数量应为 6");
        CompiledMasterData data = CompiledDataFixtures.load();
        List<String> differences = new ArrayList<>();
        List<String> actualSummaries = new ArrayList<>();
        for (GoldenRotationSpec spec : specs) {
            List<GoldenRotationSpec.StepExpectation> actual = run(spec, data);
            actualSummaries.add(spec.id() + ":\n" + GoldenExpectationDerivation.toJson(actual));
            compare(spec, actual, differences);
        }
        if (!differences.isEmpty()) {
            fail("模拟器实际结果与黄金 JSON 不一致，共 " + differences.size() + " 项:\n"
                    + String.join("\n", differences)
                    + "\n\n完整实际结果:\n"
                    + String.join("\n\n", actualSummaries));
        }
    }

    /** 端到端执行一个黄金轴并汇总每一步的模拟器状态与伤害。 */
    private static List<GoldenRotationSpec.StepExpectation> run(
            GoldenRotationSpec spec,
            CompiledMasterData data) {
        BattleSimulator simulator = new BattleSimulator();
        BattleContext context = GoldenRotationLoader.resolveContext(spec, data);
        BattleRuntimeState state = simulator.initialState(context);
        List<GoldenRotationSpec.StepExpectation> result = new ArrayList<>(spec.steps().size());
        double cumulativeDamage = 0.0;
        for (GoldenRotationSpec.StepSpec step : spec.steps()) {
            TurnDecision decision = new TurnDecision(
                    step.preOdLevel(),
                    step.swaps().stream()
                            .map(swap -> new SwapOp(swap.posA(), swap.posB()))
                            .toList(),
                    step.actions().stream()
                            .map(action -> new ActionChoice(
                                    action.memberIndex(),
                                    action.skillId(),
                                    action.targetIndex(),
                                    action.selectedElement(),
                                    action.damageLimiterOn()))
                            .toList(),
                    step.postOdLevel(),
                    step.roleAbilityActivations());
            TurnResult turn = simulator.stepTurn(context, state, decision);
            double turnDamage = 0.0;
            for (TurnLogEntry entry : turn.log()) {
                if (entry instanceof ActionLog actionLog) {
                    turnDamage += actionLog.damage();
                }
            }
            cumulativeDamage += turnDamage;
            state = turn.state();
            boolean defeated = state.enemyHp() <= 0.0
                    && state.barIndex() >= Math.max(0, context.enemy().totalHpBars() - 1);
            result.add(new GoldenRotationSpec.StepExpectation(
                    step.stepIndex(),
                    state.turn(),
                    state.subTurn(),
                    state.turnKind().name(),
                    List.of(
                            state.sp(0),
                            state.sp(1),
                            state.sp(2),
                            state.sp(3),
                            state.sp(4),
                            state.sp(5)),
                    state.odGauge(),
                    state.breakRate(),
                    turnDamage,
                    cumulativeDamage,
                    new GoldenRotationSpec.OptionalAssertions(
                            state.enemyDp(),
                            state.enemyHp(),
                            state.barIndex(),
                            state.broken(),
                            state.activeOdLevel(),
                            defeated,
                            state.statusCount(),
                            "")));
        }
        return List.copyOf(result);
    }

    /** 比较模拟器逐步结果与黄金期望，并累积全部差异。 */
    private static void compare(
            GoldenRotationSpec spec,
            List<GoldenRotationSpec.StepExpectation> actual,
            List<String> differences) {
        List<GoldenRotationSpec.StepExpectation> expected = spec.expectations();
        if (expected.size() != actual.size()) {
            differences.add(spec.id() + " 期望步骤数不一致: expected=" + expected.size()
                    + ", actual=" + actual.size());
        }
        int count = Math.min(expected.size(), actual.size());
        for (int step = 0; step < count; step++) {
            GoldenRotationSpec.StepExpectation want = expected.get(step);
            GoldenRotationSpec.StepExpectation got = actual.get(step);
            String prefix = spec.id() + "[" + step + "]";
            if (want.turn() != got.turn()) {
                differences.add(prefix + ".turn 期望=" + want.turn() + ", 实际=" + got.turn());
            }
            if (want.subTurn() != got.subTurn()) {
                differences.add(prefix + ".subTurn 期望=" + want.subTurn() + ", 实际=" + got.subTurn());
            }
            if (!want.nextTurnKind().equals(got.nextTurnKind())) {
                differences.add(prefix + ".nextTurnKind 期望=" + want.nextTurnKind()
                        + ", 实际=" + got.nextTurnKind());
            }
            if (!want.sp().equals(got.sp())) {
                differences.add(prefix + ".sp 期望=" + want.sp() + ", 实际=" + got.sp());
            }
            compareDouble(prefix, "odGauge", want.odGauge(), got.odGauge(), differences);
            compareDouble(prefix, "breakRate", want.breakRate(), got.breakRate(), differences);
            compareDouble(prefix, "turnDamage", want.turnDamage(), got.turnDamage(), differences);
            compareDouble(prefix, "cumulativeDamage",
                    want.cumulativeDamage(), got.cumulativeDamage(), differences);
            compareOptional(prefix, want.optionalAssertions(), got.optionalAssertions(), differences);
        }
    }

    /** 比较非空可选断言。 */
    private static void compareOptional(
            String prefix,
            GoldenRotationSpec.OptionalAssertions want,
            GoldenRotationSpec.OptionalAssertions actual,
            List<String> differences) {
        if (want == null) {
            return;
        }
        if (want.enemyDp() != null) {
            compareDouble(prefix, "optional.enemyDp",
                    want.enemyDp(), actual.enemyDp(), differences);
        }
        if (want.enemyHp() != null) {
            compareDouble(prefix, "optional.enemyHp",
                    want.enemyHp(), actual.enemyHp(), differences);
        }
        if (want.barIndex() != null && !want.barIndex().equals(actual.barIndex())) {
            differences.add(prefix + ".optional.barIndex 期望=" + want.barIndex()
                    + ", 实际=" + actual.barIndex());
        }
        if (want.broken() != null && !want.broken().equals(actual.broken())) {
            differences.add(prefix + ".optional.broken 期望=" + want.broken()
                    + ", 实际=" + actual.broken());
        }
        if (want.activeOdLevel() != null && !want.activeOdLevel().equals(actual.activeOdLevel())) {
            differences.add(prefix + ".optional.activeOdLevel 期望=" + want.activeOdLevel()
                    + ", 实际=" + actual.activeOdLevel());
        }
        if (want.defeated() != null && !want.defeated().equals(actual.defeated())) {
            differences.add(prefix + ".optional.defeated 期望=" + want.defeated()
                    + ", 实际=" + actual.defeated());
        }
        if (want.activeBuffCount() != null
                && !want.activeBuffCount().equals(actual.activeBuffCount())) {
            differences.add(prefix + ".optional.activeBuffCount 期望=" + want.activeBuffCount()
                    + ", 实际=" + actual.activeBuffCount());
        }
        if (want.notes() != null && !want.notes().isEmpty()
                && !want.notes().equals(actual.notes())) {
            differences.add(prefix + ".optional.notes 期望=" + want.notes()
                    + ", 实际=" + actual.notes());
        }
    }

    /** 按统一误差阈值比较浮点字段。 */
    private static void compareDouble(
            String prefix,
            String field,
            double want,
            double actual,
            List<String> differences) {
        if (!(Math.abs(want - actual) < TOLERANCE)) {
            differences.add(prefix + "." + field + " 期望=" + format(want)
                    + ", 实际=" + format(actual) + ", 差=" + format(actual - want));
        }
    }

    /** 按固定小数位格式化数值。 */
    private static String format(double value) {
        return String.format(Locale.ROOT, "%.12f", value);
    }
}
