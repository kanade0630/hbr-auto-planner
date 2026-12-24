package com.hbr.planner.dsl;

import java.util.ArrayList;
import java.util.List;

/**
 * 原生条件 DSL 的不可变抽象语法树（AST）。
 *
 * <p>全部节点都是不可变 record，新增节点通过紧凑构造器校验非空与有限值。
 */
public sealed interface ConditionExpr {

    /** 布尔字面量。 */
    record Literal(boolean value) implements ConditionExpr {
    }

    /** 逻辑非。 */
    record Not(ConditionExpr operand) implements ConditionExpr {
        public Not {
            if (operand == null) {
                throw new IllegalArgumentException("operand must not be null");
            }
        }
    }

    /** 逻辑与，严格短路求值。 */
    record And(ConditionExpr left, ConditionExpr right) implements ConditionExpr {
        public And {
            if (left == null || right == null) {
                throw new IllegalArgumentException("left and right must not be null");
            }
        }
    }

    /** 逻辑或，严格短路求值。 */
    record Or(ConditionExpr left, ConditionExpr right) implements ConditionExpr {
        public Or {
            if (left == null || right == null) {
                throw new IllegalArgumentException("left and right must not be null");
            }
        }
    }

    /** 内置或数据驱动的函数调用，例如 {@code IsFront()}。 */
    record FunctionCall(String name, List<String> arguments) implements ConditionExpr {
        public FunctionCall {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name must not be null or blank");
            }
            arguments = arguments == null ? List.of() : List.copyOf(arguments);
        }
    }

    /** 数值字面量，仅接受有限 double。 */
    record NumberLiteral(double value) implements ConditionExpr {
        public NumberLiteral {
            if (Double.isNaN(value) || Double.isInfinite(value)) {
                throw new IllegalArgumentException("value must be finite: " + value);
            }
        }
    }

    /** 字符串字面量。 */
    record StringLiteral(String value) implements ConditionExpr {
        public StringLiteral {
            if (value == null) {
                throw new IllegalArgumentException("value must not be null");
            }
        }
    }

    /** 裸标识符，例如 {@code Fire}、{@code 31A}。 */
    record Identifier(String name) implements ConditionExpr {
        public Identifier {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name must not be null or blank");
            }
        }
    }

    /** 一元取负。 */
    record UnaryMinus(ConditionExpr operand) implements ConditionExpr {
        public UnaryMinus {
            if (operand == null) {
                throw new IllegalArgumentException("operand must not be null");
            }
        }
    }

    /** 算术运算符。 */
    enum ArithmeticOperator {
        ADD,
        SUB,
        MUL,
        DIV
    }

    /** 比较运算符。 */
    enum ComparisonOperator {
        EQ,
        NE,
        LT,
        LE,
        GT,
        GE
    }

    /** 二元算术表达式。 */
    record BinaryArithmetic(ArithmeticOperator operator, ConditionExpr left, ConditionExpr right)
            implements ConditionExpr {
        public BinaryArithmetic {
            if (operator == null || left == null || right == null) {
                throw new IllegalArgumentException("operator, left and right must not be null");
            }
        }
    }

    /** 比较表达式。 */
    record Comparison(ComparisonOperator operator, ConditionExpr left, ConditionExpr right)
            implements ConditionExpr {
        public Comparison {
            if (operator == null || left == null || right == null) {
                throw new IllegalArgumentException("operator, left and right must not be null");
            }
        }
    }

    /** 高阶谓词函数调用或携带表达式实参的函数调用，例如 {@code CountBC(...)}。 */
    record PredicateFunctionCall(String name, List<ConditionExpr> arguments) implements ConditionExpr {
        public PredicateFunctionCall {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException("name must not be null or blank");
            }
            arguments = arguments == null ? List.of() : copyExpressions(arguments);
        }
    }

    /**
     * 复制表达式实参列表：null 归一化为空列表，并拒绝 null 元素。
     */
    private static List<ConditionExpr> copyExpressions(List<ConditionExpr> arguments) {
        List<ConditionExpr> copy = new ArrayList<>(arguments.size());
        for (ConditionExpr argument : arguments) {
            if (argument == null) {
                throw new IllegalArgumentException("arguments must not contain null");
            }
            copy.add(argument);
        }
        return List.copyOf(copy);
    }
}
