package com.hbr.planner.core.prob;

/**
 * Solver tier used to evaluate the float (damage variance) distribution.
 */
public enum FloatSolverTier {

    /**
     * Exact analytical B-spline / polynomial evaluation over rationalized integer weights.
     */
    EXACT_SPLINE,

    /**
     * Characteristic-function composite Simpson fallback.
     */
    CHARACTERISTIC_SIMPSON
}
