package com.hbr.planner.solver;

/**
 * 排轴求解器统一接口。
 */
public interface RotationSolver {

    SolveResult solve(SolveRequest request);
}
