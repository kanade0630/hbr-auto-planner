package com.hbr.planner.simulator.golden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/** 黄金 JSON 与独立推导结果逐项一致性测试。 */
class GoldenJsonMatchesDerivationTest {

    private static final double TOLERANCE = 1e-6;

    @Test
    void derivationDoesNotImportSimulatorImplementationPackages() throws IOException {
        Path moduleSource = Path.of(
                "src/test/java/com/hbr/planner/simulator/golden/GoldenExpectationDerivation.java");
        Path rootSource = Path.of(
                "backend/hbr-simulator/src/test/java/com/hbr/planner/simulator/golden/"
                        + "GoldenExpectationDerivation.java");
        Path sourcePath = Files.exists(moduleSource) ? moduleSource : rootSource;
        assertTrue(Files.isRegularFile(sourcePath), "找不到推导器源码: " + sourcePath);
        String source = Files.readString(sourcePath);
        assertFalse(source.contains("com.hbr.planner.simulator.status"), "禁止导入 simulator.status");
        assertFalse(source.contains("com.hbr.planner.simulator.action"), "禁止导入 simulator.action");
        assertFalse(source.contains("com.hbr.planner.simulator.enemy"), "禁止导入 simulator.enemy");
        assertFalse(source.contains("com.hbr.planner.simulator.turn"), "禁止导入 simulator.turn");
        assertFalse(source.contains("BattleSimulator"), "禁止调用 BattleSimulator");
    }

    @Test
    void allGoldenJsonFilesMatchIndependentDerivation() throws IOException {
        List<GoldenRotationSpec> specs = GoldenRotationLoader.loadAll();
        assertEquals(6, specs.size(), "黄金轴数量应为 6");
        CompiledMasterData data = CompiledDataFixtures.load();
        List<String> differences = new ArrayList<>();
        List<String> derivedSummaries = new ArrayList<>();
        for (GoldenRotationSpec spec : specs) {
            List<GoldenRotationSpec.StepExpectation> derived =
                    GoldenExpectationDerivation.derive(spec, data);
            derivedSummaries.add(spec.id() + ":\n" + GoldenExpectationDerivation.toJson(derived));
            compareExpectations(spec, derived, differences);
        }
        if (!differences.isEmpty()) {
            fail(buildFailureMessage(differences, derivedSummaries));
        }
    }

    /** 比较一个黄金轴的完整期望，并把差异累积到统一报告。 */
    private static void compareExpectations(
            GoldenRotationSpec spec,
            List<GoldenRotationSpec.StepExpectation> derived,
            List<String> differences) {
        List<GoldenRotationSpec.StepExpectation> expected = spec.expectations();
        if (expected.size() != derived.size()) {
            differences.add(spec.id() + " 期望步骤数不一致: expected=" + expected.size()
                    + ", derived=" + derived.size());
        }
        int count = Math.min(expected.size(), derived.size());
        for (int step = 0; step < count; step++) {
            GoldenRotationSpec.StepExpectation want = expected.get(step);
            GoldenRotationSpec.StepExpectation actual = derived.get(step);
            String prefix = spec.id() + "[" + step + "]";
            compareInt(prefix, "stepIndex", want.stepIndex(), actual.stepIndex(), differences);
            compareInt(prefix, "turn", want.turn(), actual.turn(), differences);
            compareInt(prefix, "subTurn", want.subTurn(), actual.subTurn(), differences);
            compareText(prefix, "nextTurnKind", want.nextTurnKind(), actual.nextTurnKind(), differences);
            compareSp(prefix, want.sp(), actual.sp(), differences);
            compareDouble(prefix, "odGauge", want.odGauge(), actual.odGauge(), differences);
            compareDouble(prefix, "breakRate", want.breakRate(), actual.breakRate(), differences);
            compareDouble(prefix, "turnDamage", want.turnDamage(), actual.turnDamage(), differences);
            compareDouble(prefix, "cumulativeDamage",
                    want.cumulativeDamage(), actual.cumulativeDamage(), differences);
            compareOptional(prefix, want.optionalAssertions(), actual.optionalAssertions(), differences);
        }
    }

    /** 逐项比较可选的敌方与状态断言。 */
    private static void compareOptional(
            String prefix,
            GoldenRotationSpec.OptionalAssertions want,
            GoldenRotationSpec.OptionalAssertions actual,
            List<String> differences) {
        if (want == null) {
            return;
        }
        assertNotNull(actual, prefix + " 缺少 optionalAssertions");
        compareOptionalDouble(prefix, "enemyDp", want.enemyDp(), actual.enemyDp(), differences);
        compareOptionalDouble(prefix, "enemyHp", want.enemyHp(), actual.enemyHp(), differences);
        compareOptionalInt(prefix, "barIndex", want.barIndex(), actual.barIndex(), differences);
        compareOptionalBoolean(prefix, "broken", want.broken(), actual.broken(), differences);
        compareOptionalInt(prefix, "activeOdLevel",
                want.activeOdLevel(), actual.activeOdLevel(), differences);
        compareOptionalBoolean(prefix, "defeated", want.defeated(), actual.defeated(), differences);
        compareOptionalInt(prefix, "activeBuffCount",
                want.activeBuffCount(), actual.activeBuffCount(), differences);
        compareOptionalText(prefix, "notes", want.notes(), actual.notes(), differences);
    }

    /** 比较 SP 六元组。 */
    private static void compareSp(
            String prefix,
            List<Integer> want,
            List<Integer> actual,
            List<String> differences) {
        if (want.size() != actual.size()) {
            differences.add(prefix + ".sp 长度不一致: expected=" + want + ", derived=" + actual);
            return;
        }
        for (int index = 0; index < want.size(); index++) {
            if (!want.get(index).equals(actual.get(index))) {
                differences.add(prefix + ".sp[" + index + "] 期望=" + want.get(index)
                        + ", 推导=" + actual.get(index));
            }
        }
    }

    /** 比较整数字段。 */
    private static void compareInt(
            String prefix,
            String field,
            int want,
            int actual,
            List<String> differences) {
        if (want != actual) {
            differences.add(prefix + "." + field + " 期望=" + want + ", 推导=" + actual);
        }
    }

    /** 比较文本字段。 */
    private static void compareText(
            String prefix,
            String field,
            String want,
            String actual,
            List<String> differences) {
        if (want == null ? actual != null : !want.equals(actual)) {
            differences.add(prefix + "." + field + " 期望=" + want + ", 推导=" + actual);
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
                    + ", 推导=" + format(actual) + ", 差=" + format(actual - want));
        }
    }

    /** 比较可空浮点字段。 */
    private static void compareOptionalDouble(
            String prefix,
            String field,
            Double want,
            Double actual,
            List<String> differences) {
        if (want == null) {
            return;
        }
        if (actual == null) {
            differences.add(prefix + "." + field + " 期望=" + format(want) + ", 推导=null");
            return;
        }
        compareDouble(prefix, field, want, actual, differences);
    }

    /** 比较可空整数字段。 */
    private static void compareOptionalInt(
            String prefix,
            String field,
            Integer want,
            Integer actual,
            List<String> differences) {
        if (want != null && !want.equals(actual)) {
            differences.add(prefix + "." + field + " 期望=" + want + ", 推导=" + actual);
        }
    }

    /** 比较可空布尔字段。 */
    private static void compareOptionalBoolean(
            String prefix,
            String field,
            Boolean want,
            Boolean actual,
            List<String> differences) {
        if (want != null && !want.equals(actual)) {
            differences.add(prefix + "." + field + " 期望=" + want + ", 推导=" + actual);
        }
    }

    /** 比较可空文本字段。 */
    private static void compareOptionalText(
            String prefix,
            String field,
            String want,
            String actual,
            List<String> differences) {
        if (want != null && !want.equals(actual)) {
            differences.add(prefix + "." + field + " 期望=" + want + ", 推导=" + actual);
        }
    }

    /** 构造包含全部差异与完整推导结果的失败消息。 */
    private static String buildFailureMessage(
            List<String> differences,
            List<String> derivedSummaries) {
        return "独立推导与黄金 JSON 不一致，共 " + differences.size() + " 项:\n"
                + String.join("\n", differences)
                + "\n\n完整推导结果:\n"
                + String.join("\n\n", derivedSummaries);
    }

    /** 按固定小数位格式化数值。 */
    private static String format(double value) {
        return String.format(Locale.ROOT, "%.12f", value);
    }
}
