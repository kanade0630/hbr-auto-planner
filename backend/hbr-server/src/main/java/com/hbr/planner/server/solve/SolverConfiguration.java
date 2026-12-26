package com.hbr.planner.server.solve;

import com.hbr.planner.solver.BeamSearchRotationSolver;
import com.hbr.planner.solver.RotationSolver;
import com.hbr.planner.solver.SolverExecutorFactory;
import com.hbr.planner.simulator.BattleSimulator;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** 求解器相关基础设施配置。 */
@Configuration
public class SolverConfiguration {

    private ForkJoinPool solverForkJoinPool;

    /** 提供无状态战斗模拟器。 */
    @Bean
    public BattleSimulator battleSimulator() {
        return new BattleSimulator();
    }

    /** 提供求解专用有界工作池，由本配置统一管理生命周期。 */
    @Bean
    public ForkJoinPool solverForkJoinPool() {
        this.solverForkJoinPool = SolverExecutorFactory.createDefault();
        return this.solverForkJoinPool;
    }

    /** 使用独立工作池构建束搜索求解器。 */
    @Bean
    public RotationSolver rotationSolver(BattleSimulator battleSimulator, ForkJoinPool solverForkJoinPool) {
        return new BeamSearchRotationSolver(battleSimulator, solverForkJoinPool);
    }

    /** 应用关闭时优雅停止求解工作池。 */
    @PreDestroy
    public void shutdownSolverForkJoinPool() {
        if (solverForkJoinPool == null) {
            return;
        }
        solverForkJoinPool.shutdown();
        try {
            if (!solverForkJoinPool.awaitTermination(5, TimeUnit.SECONDS)) {
                solverForkJoinPool.shutdownNow();
            }
        } catch (InterruptedException exception) {
            solverForkJoinPool.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
