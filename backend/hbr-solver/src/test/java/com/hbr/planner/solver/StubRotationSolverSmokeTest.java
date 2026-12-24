package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.spi.TurnFlow;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class StubRotationSolverSmokeTest {

    private static BattleContext context() {
        return BattleContext.dummy(BattleMode.EX, 12, 10_000.0, 250_000.0);
    }

    private static BattleSimulator simulatorWithMinimalFlow(AtomicReference<Thread> observedThread) {
        DefaultStatusEngine status = new DefaultStatusEngine();
        DefaultEffectApplier effect = new DefaultEffectApplier(status);
        DefaultActionResolver action = new DefaultActionResolver(status, effect);
        TurnFlow flow = (ctx, state, decision) -> {
            observedThread.set(Thread.currentThread());
            MutableBattleState next = state.toMutable();
            next.setTurn(next.turn() + 1);
            for (int member = 0; member < next.partySize(); member++) {
                next.setSp(member, next.sp(member) + 2);
            }
            return new TurnResult(next.freeze(), List.of());
        };
        return new BattleSimulator(status, effect, action, flow);
    }

    @Test
    void solveRunsOnDedicatedWorkerThreadAndIsDeterministic() {
        AtomicReference<Thread> observedThread = new AtomicReference<>();
        BattleContext ctx = context();
        SolveRequest request = new SolveRequest(ctx, OptimizationObjective.MAX_SCORE, 5);
        try (StubRotationSolver solver = new StubRotationSolver(
                simulatorWithMinimalFlow(observedThread), SolverExecutorFactory.create(2))) {
            SolveResult first = solver.solve(request);
            SolveResult second = solver.solve(request);

            assertEquals(5, first.evaluatedTurns());
            assertEquals(first.finalStateHash(), second.finalStateHash());
            assertTrue(first.workerThreadName().startsWith(SolverExecutorFactory.WORKER_THREAD_PREFIX));
            assertTrue(observedThread.get().getName().startsWith(SolverExecutorFactory.WORKER_THREAD_PREFIX));
        }
    }

    @Test
    void defaultSolverCompletesDeterministically() {
        SolveRequest request = new SolveRequest(context(), OptimizationObjective.MAX_TOTAL_DAMAGE, 1);
        try (StubRotationSolver solver = new StubRotationSolver()) {
            SolveResult first = solver.solve(request);
            SolveResult second = solver.solve(request);
            assertEquals(first.finalStateHash(), second.finalStateHash());
            assertEquals(1, first.evaluatedTurns());
        }
    }

    @Test
    void solverClosesCleanly() {
        StubRotationSolver solver = new StubRotationSolver(
                simulatorWithMinimalFlow(new AtomicReference<>()), SolverExecutorFactory.create(1));
        solver.solve(new SolveRequest(context(), OptimizationObjective.MAX_SINGLE_BURST, 1));
        solver.close();
        solver.close();
    }
}
