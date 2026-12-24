package com.hbr.planner.core.prob;

import java.util.List;

/**
 * Sampled float distribution plus its analytical second-order moments.
 *
 * @param solverTier tier that produced every point of the curve
 * @param points     evenly spaced curve samples (defensively copied)
 * @param variance   analytical variance of {@code up}
 * @param stdDev     analytical standard deviation of {@code up}
 */
public record FloatDistribution(FloatSolverTier solverTier, List<FloatPoint> points, double variance,
        double stdDev) {

    public FloatDistribution {
        points = List.copyOf(points);
    }
}
