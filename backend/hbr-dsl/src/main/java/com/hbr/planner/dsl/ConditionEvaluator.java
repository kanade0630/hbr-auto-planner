package com.hbr.planner.dsl;

import java.util.List;
import java.util.Objects;

/**
 * Side-effect free evaluator for {@link ConditionExpr} trees.
 */
public final class ConditionEvaluator {

    private final ConditionEvaluationContext context;

    public ConditionEvaluator(ConditionEvaluationContext context) {
        this.context = Objects.requireNonNull(context, "context must not be null");
    }

    /**
     * Evaluates the expression using an exhaustive pattern-matching switch.
     */
    public boolean evaluate(ConditionExpr expr) {
        return switch (expr) {
            case ConditionExpr.Literal literal -> literal.value();
            case ConditionExpr.Not not -> !evaluate(not.operand());
            case ConditionExpr.And and -> evaluate(and.left()) && evaluate(and.right());
            case ConditionExpr.Or or -> evaluate(or.left()) || evaluate(or.right());
            case ConditionExpr.FunctionCall call -> context.evaluateFunction(call.name(), call.arguments());
        };
    }

    /**
     * Convenience overload evaluating a function call directly.
     */
    public boolean evaluateFunction(String name, List<String> arguments) {
        return evaluate(new ConditionExpr.FunctionCall(name, arguments));
    }
}
