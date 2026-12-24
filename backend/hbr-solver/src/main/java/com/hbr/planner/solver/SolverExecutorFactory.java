package com.hbr.planner.solver;

import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinWorkerThread;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Creates the dedicated, bounded {@link ForkJoinPool} used by the CPU-bound rotation search.
 *
 * <p>Keeping the search off the virtual-thread carrier pool avoids starving request handling while
 * a long-running solve is in progress.
 */
public final class SolverExecutorFactory {

    public static final String WORKER_THREAD_PREFIX = "hbr-solver-worker-";

    private static final AtomicInteger POOL_COUNTER = new AtomicInteger();

    private SolverExecutorFactory() {
    }

    /**
     * Default parallelism: one core less than the available processors, never below 2.
     */
    public static int defaultParallelism() {
        return Math.max(2, Runtime.getRuntime().availableProcessors() - 1);
    }

    /**
     * Creates a new bounded pool with {@code hbr-solver-worker-*} worker threads.
     */
    public static ForkJoinPool createDefault() {
        return create(defaultParallelism());
    }

    /**
     * Creates a new bounded pool with the given parallelism.
     */
    public static ForkJoinPool create(int parallelism) {
        if (parallelism <= 0) {
            throw new IllegalArgumentException("parallelism must be positive: " + parallelism);
        }
        int poolIndex = POOL_COUNTER.incrementAndGet();
        AtomicInteger workerCounter = new AtomicInteger();
        return new ForkJoinPool(
                parallelism,
                pool -> {
                    ForkJoinWorkerThread thread = ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
                    thread.setName(WORKER_THREAD_PREFIX + poolIndex + "-" + workerCounter.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                null,
                false);
    }
}
