package com.hbr.planner.solver;

import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ForkJoinPool;

/**
 * Phase 0 solver stub: replays {@code targetTurns} simulation steps on the dedicated pool.
 *
 * <p>It establishes the executor isolation contract (CPU-bound search never runs on the caller or
 * virtual thread) that the real beam search will reuse.
 */
public final class StubRotationSolver implements RotationSolver, AutoCloseable {

    private final BattleSimulator simulator;

    private final ForkJoinPool pool;

    public StubRotationSolver() {
        this(new BattleSimulator(), SolverExecutorFactory.createDefault());
    }

    public StubRotationSolver(BattleSimulator simulator, ForkJoinPool pool) {
        this.simulator = Objects.requireNonNull(simulator, "simulator must not be null");
        this.pool = Objects.requireNonNull(pool, "pool must not be null");
    }

    @Override
    public SolveResult solve(SolveRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        try {
            return CompletableFuture.supplyAsync(() -> runSearch(request), pool).join();
        } catch (CompletionException exception) {
            if (exception.getCause() instanceof RuntimeException cause) {
                throw cause;
            }
            if (exception.getCause() instanceof Error error) {
                throw error;
            }
            throw exception;
        }
    }

    private SolveResult runSearch(SolveRequest request) {
        long startNanos = System.nanoTime();
        BattleRuntimeState state = simulator.initialState(request.context());
        int evaluatedTurns = 0;
        for (int turn = 0; turn < request.targetTurns(); turn++) {
            state = simulator.stepTurn(request.context(), state).state();
            evaluatedTurns++;
        }
        long elapsedMillis = (System.nanoTime() - startNanos) / 1_000_000L;
        return new SolveResult(
                request.objective(),
                evaluatedTurns,
                0L,
                elapsedMillis,
                false,
                state.stateHash(),
                Thread.currentThread().getName(),
                List.of());
    }

    @Override
    public void close() {
        pool.shutdown();
    }
}
