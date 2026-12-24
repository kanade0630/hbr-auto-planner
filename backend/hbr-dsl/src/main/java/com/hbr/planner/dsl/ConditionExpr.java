package com.hbr.planner.dsl;

import java.util.List;

/**
 * Immutable AST of the native condition DSL.
 */
public sealed interface ConditionExpr {

    /** Constant boolean literal. */
    record Literal(boolean value) implements ConditionExpr {
    }

    /** Logical negation. */
    record Not(ConditionExpr operand) implements ConditionExpr {
        public Not {
            if (operand == null) {
                throw new IllegalArgumentException("operand must not be null");
            }
        }
    }

    /** Logical conjunction, evaluated with short-circuit semantics. */
    record And(ConditionExpr left, ConditionExpr right) implements ConditionExpr {
        public And {
            if (left == null || right == null) {
                throw new IllegalArgumentException("left and right must not be null");
            }
        }
    }

    /** Logical disjunction, evaluated with short-circuit semantics. */
    record Or(ConditionExpr left, ConditionExpr right) implements ConditionExpr {
        public Or {
            if (left == null || right == null) {
                throw new IllegalArgumentException("left and right must not be null");
            }
        }
    }

    /** Built-in / data-driven function call such as {@code IsFront("A")}. */
    record FunctionCall(String name, List<String> arguments) implements ConditionExpr {
        public FunctionCall {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name must not be null or blank");
            }
            arguments = arguments == null ? List.of() : List.copyOf(arguments);
        }
    }
}
