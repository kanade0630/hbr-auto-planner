package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.simulator.BattleContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;

/**
 * 6 个黄金轮转的 4 秒预算基准测试与合法回放验证。
 */
class GoldenRotationBenchmarkTest {

    private static final double TOLERANCE = 1e-6;
    private static final long BUDGET_MILLIS = 4000L;
    private static final long MAX_ALLOWED_ELAPSED_MILLIS = 5000L;

    @Test
    void allSixGoldenRotationsMeetBaselineBudgetAndReplayLegally() {
        List<SolverGoldenTestSupport.GoldenRotationSpec> specs =
                SolverGoldenTestSupport.loadGoldenSpecs();
        assertEquals(6, specs.size(), "应加载 6 个黄金轮转");
        assertEquals(SolverGoldenTestSupport.goldenIds(),
                specs.stream().map(SolverGoldenTestSupport.GoldenRotationSpec::id).toList());

        List<BenchmarkRow> rows = new ArrayList<>(specs.size());
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            for (SolverGoldenTestSupport.GoldenRotationSpec spec : specs) {
                BattleContext context = SolverGoldenTestSupport.resolveContext(spec);
                SolveOptions options = new SolveOptions(
                        spec.maxTurns(),
                        true,
                        OptimizationObjective.MAX_TOTAL_DAMAGE,
                        null,
                        List.of(),
                        true,
                        48,
                        BUDGET_MILLIS,
                        5,
                        40,
                        1.0);
                SolveResult result = solver.solve(
                        new SolveRequest(context, options, null, null));

                assertFalse(result.cancelled(), spec.id() + " 不应被取消");
                assertTrue(result.elapsedMillis() <= MAX_ALLOWED_ELAPSED_MILLIS,
                        spec.id() + " 超出时间预算: " + result.elapsedMillis() + "ms");
                assertFalse(result.candidates().isEmpty(), spec.id() + " 应返回候选");

                double baselineDamage = SolverGoldenTestSupport.baselineTotalDamage(spec);
                SolveCandidate top = result.candidates().getFirst();
                assertTrue(top.totalDamage() + TOLERANCE >= baselineDamage,
                        spec.id() + " 未达到基线: solver=" + top.totalDamage()
                                + ", baseline=" + baselineDamage);

                for (SolveCandidate candidate : result.candidates()) {
                    SolverGoldenTestSupport.ReplayOutcome replay =
                            SolverGoldenTestSupport.replay(context, candidate);
                    assertEquals(candidate.totalDamage(), replay.finalState().totalDamage(), TOLERANCE,
                            spec.id() + " 回放累计伤害不一致");
                    assertEquals(candidate.totalDamage(), replay.loggedDamage(), TOLERANCE,
                            spec.id() + " 回放日志伤害不一致");
                }

                rows.add(new BenchmarkRow(
                        spec.id(),
                        result.elapsedMillis(),
                        result.nodesExpanded(),
                        baselineDamage,
                        top.totalDamage(),
                        top.totalTurns(),
                        result.candidates().size(),
                        top.burstRisk() == null ? "NONE" : top.burstRisk().solverTier().name()));
            }
        }

        printSummary(rows);
    }

    private static void printSummary(List<BenchmarkRow> rows) {
        String header = String.format(
                Locale.ROOT,
                "%-32s %9s %10s %16s %18s %8s %10s %14s",
                "id", "elapsedMs", "nodes", "baselineDmg", "solverDmg",
                "topTurns", "candidates", "burstRiskTier");
        System.out.println();
        System.out.println("=== Golden Rotation Benchmark Summary ===");
        System.out.println(header);
        System.out.println("-".repeat(header.length()));
        for (BenchmarkRow row : rows) {
            System.out.printf(
                    Locale.ROOT,
                    "%-32s %9d %10d %16.6f %18.6f %8d %10d %14s%n",
                    row.id(),
                    row.elapsedMs(),
                    row.nodes(),
                    row.baselineDamage(),
                    row.solverDamage(),
                    row.topTurns(),
                    row.candidates(),
                    row.burstRiskTier());
        }
    }

    private record BenchmarkRow(
            String id,
            long elapsedMs,
            long nodes,
            double baselineDamage,
            double solverDamage,
            int topTurns,
            int candidates,
            String burstRiskTier) {
    }
}
