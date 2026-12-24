package com.hbr.planner.dsl;

import java.util.List;

/**
 * Resolves DSL function calls against the current battle / data state.
 */
@FunctionalInterface
public interface ConditionEvaluationContext {

    boolean evaluateFunction(String name, List<String> arguments);
}
