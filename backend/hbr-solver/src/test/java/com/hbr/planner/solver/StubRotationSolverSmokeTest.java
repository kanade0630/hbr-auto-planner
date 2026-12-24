package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import org.junit.jupiter.api.Test;

class StubRotationSolverSmokeTest {

    private static BattleContext context() {
        return new BattleContext(BattleMode.EX, 6, 12, 0.0, 10_000.0, 250_000.0);
    }

    @Test
    void solveRunsOnDedicatedWorkerThreadAndReturnsExpectedResult() {
        BattleContext ctx = context();
        SolveRequest request = new SolveRequest(ctx, OptimizationObjective.MAX_SCORE, 5);

        try (StubRotationSolver solver = new StubRotationSolver()) {
            SolveResult result = solver.solve(request);

            assertNotNull(result);
            assertEquals(OptimizationObjective.MAX_SCORE, result.objective());
            assertEquals(5, result.evaluatedTurns());
            assertNotNull(result.workerThreadName());
            assertTrue(result.workerThreadName().startsWith(SolverExecutorFactory.WORKER_THREAD_PREFIX),
                    "unexpected worker thread: " + result.workerThreadName());

            BattleSimulator simulator = new BattleSimulator();
            BattleRuntimeState expected = simulator.initialState(ctx);
            for (int turn = 0; turn < 5; turn++) {
                expected = simulator.stepTurn(ctx, expected);
            }
            assertEquals(expected.stateHash(), result.finalStateHash());
        }
    }

    @Test
    void solveIsDeterministicAcrossRuns() {
        SolveRequest request = new SolveRequest(context(), OptimizationObjective.MAX_TOTAL_DAMAGE, 3);

        try (StubRotationSolver solver = new StubRotationSolver()) {
            SolveResult first = solver.solve(request);
            SolveResult second = solver.solve(request);

            assertEquals(first.finalStateHash(), second.finalStateHash());
            assertEquals(first.evaluatedTurns(), second.evaluatedTurns());
        }
    }

    @Test
    void solverClosesCleanly() {
        StubRotationSolver solver = new StubRotationSolver();
        solver.solve(new SolveRequest(context(), OptimizationObjective.MAX_SINGLE_BURST, 1));
        solver.close();
        solver.close();
    }
}
