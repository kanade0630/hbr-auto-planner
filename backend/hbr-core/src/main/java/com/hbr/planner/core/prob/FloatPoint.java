package com.hbr.planner.core.prob;

/**
 * Single sample of the float distribution curve.
 *
 * @param up           relative float deviation in {@code [-0.1, 0.1]}
 * @param survivalProb probability that the realized float exceeds {@code up}
 * @param pdf          probability density at {@code up}
 */
public record FloatPoint(double up, double survivalProb, double pdf) {
}
