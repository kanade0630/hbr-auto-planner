package com.hbr.planner.solver;

/**
 * Port interface of the rotation search engine.
 */
public interface RotationSolver {

    SolveResult solve(SolveRequest request);
}
