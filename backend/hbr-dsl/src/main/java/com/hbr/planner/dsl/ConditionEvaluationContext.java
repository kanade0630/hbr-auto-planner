package com.hbr.planner.dsl;

import java.util.List;

/**
 * 把 DSL 函数调用解析到当前战斗 / 数据状态上。
 */
@FunctionalInterface
public interface ConditionEvaluationContext {

    /**
     * 求值布尔语义的函数调用。
     */
    boolean evaluateFunction(String name, List<String> arguments);

    /**
     * 求值数值语义的函数调用，默认把布尔结果映射为 {@code 1.0} / {@code 0.0}。
     */
    default double evaluateNumericFunction(String name, List<String> arguments) {
        return evaluateFunction(name, arguments) ? 1.0 : 0.0;
    }

    /**
     * 求值高阶谓词函数调用（例如 {@code CountBC}），默认不支持。
     */
    default double evaluatePredicateFunction(
            String name, List<ConditionExpr> arguments, ConditionEvaluator evaluator) {
        throw new UnsupportedOperationException("predicate function is not supported: " + name);
    }
}
