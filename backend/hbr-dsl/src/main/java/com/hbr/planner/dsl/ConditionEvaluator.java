package com.hbr.planner.dsl;

import java.util.List;
import java.util.Objects;

/**
 * {@link ConditionExpr} 语法树的无副作用求值器。
 *
 * <p>布尔与数值语义双向互通：布尔转数值为 {@code 1.0} / {@code 0.0}，
 * 数值转布尔为 {@code value != 0.0}。
 */
public final class ConditionEvaluator {

    private final ConditionEvaluationContext context;

    public ConditionEvaluator(ConditionEvaluationContext context) {
        this.context = Objects.requireNonNull(context, "context must not be null");
    }

    /**
     * 使用穷尽式 switch 求值布尔语义。
     */
    public boolean evaluate(ConditionExpr expr) {
        return switch (expr) {
            case ConditionExpr.Literal literal -> literal.value();
            case ConditionExpr.Not not -> !evaluate(not.operand());
            case ConditionExpr.And and -> evaluate(and.left()) && evaluate(and.right());
            case ConditionExpr.Or or -> evaluate(or.left()) || evaluate(or.right());
            case ConditionExpr.FunctionCall call ->
                    context.evaluateNumericFunction(call.name(), call.arguments()) != 0.0;
            case ConditionExpr.NumberLiteral number -> number.value() != 0.0;
            case ConditionExpr.StringLiteral literal -> throw unsupportedText(literal.value());
            case ConditionExpr.Identifier identifier -> throw unsupportedText(identifier.name());
            case ConditionExpr.UnaryMinus minus -> evaluateNumber(minus) != 0.0;
            case ConditionExpr.BinaryArithmetic arithmetic -> evaluateNumber(arithmetic) != 0.0;
            case ConditionExpr.Comparison comparison -> evaluateComparison(comparison);
            case ConditionExpr.PredicateFunctionCall call ->
                    context.evaluatePredicateFunction(call.name(), call.arguments(), this) != 0.0;
        };
    }

    /**
     * 使用穷尽式 switch 求值数值语义。
     */
    public double evaluateNumber(ConditionExpr expr) {
        return switch (expr) {
            case ConditionExpr.Literal literal -> literal.value() ? 1.0 : 0.0;
            case ConditionExpr.Not not -> evaluate(not) ? 1.0 : 0.0;
            case ConditionExpr.And and -> (evaluate(and.left()) && evaluate(and.right())) ? 1.0 : 0.0;
            case ConditionExpr.Or or -> (evaluate(or.left()) || evaluate(or.right())) ? 1.0 : 0.0;
            case ConditionExpr.FunctionCall call -> context.evaluateNumericFunction(call.name(), call.arguments());
            case ConditionExpr.NumberLiteral number -> number.value();
            case ConditionExpr.StringLiteral literal -> throw unsupportedText(literal.value());
            case ConditionExpr.Identifier identifier -> throw unsupportedText(identifier.name());
            case ConditionExpr.UnaryMinus minus -> -evaluateNumber(minus.operand());
            case ConditionExpr.BinaryArithmetic arithmetic -> evaluateArithmetic(arithmetic);
            case ConditionExpr.Comparison comparison -> evaluateComparison(comparison) ? 1.0 : 0.0;
            case ConditionExpr.PredicateFunctionCall call ->
                    context.evaluatePredicateFunction(call.name(), call.arguments(), this);
        };
    }

    /**
     * 便捷重载：直接求值一次函数调用。
     */
    public boolean evaluateFunction(String name, List<String> arguments) {
        return evaluate(new ConditionExpr.FunctionCall(name, arguments));
    }

    /**
     * 求值二元算术表达式，除数为 {@code 0.0} 时抛 {@link ArithmeticException}。
     */
    private double evaluateArithmetic(ConditionExpr.BinaryArithmetic arithmetic) {
        double left = evaluateNumber(arithmetic.left());
        double right = evaluateNumber(arithmetic.right());
        return switch (arithmetic.operator()) {
            case ADD -> left + right;
            case SUB -> left - right;
            case MUL -> left * right;
            case DIV -> {
                if (right == 0.0) {
                    throw new ArithmeticException("division by zero");
                }
                yield left / right;
            }
        };
    }

    /**
     * 求值比较表达式；两侧均为标识符或字符串字面量时按字符串语义处理。
     */
    private boolean evaluateComparison(ConditionExpr.Comparison comparison) {
        ConditionExpr left = comparison.left();
        ConditionExpr right = comparison.right();
        if (isTextual(left) && isTextual(right)) {
            String leftText = textOf(left);
            String rightText = textOf(right);
            return switch (comparison.operator()) {
                case EQ -> leftText.equals(rightText);
                case NE -> !leftText.equals(rightText);
                case LT, LE, GT, GE -> throw new IllegalArgumentException(
                        "ordering comparison is not supported for text operands: "
                                + leftText + " " + comparison.operator() + " " + rightText);
            };
        }
        double leftValue = evaluateNumber(left);
        double rightValue = evaluateNumber(right);
        return switch (comparison.operator()) {
            case EQ -> leftValue == rightValue;
            case NE -> leftValue != rightValue;
            case LT -> leftValue < rightValue;
            case LE -> leftValue <= rightValue;
            case GT -> leftValue > rightValue;
            case GE -> leftValue >= rightValue;
        };
    }

    /**
     * 判断节点是否为文本语义（标识符或字符串字面量）。
     */
    private static boolean isTextual(ConditionExpr expr) {
        return expr instanceof ConditionExpr.Identifier || expr instanceof ConditionExpr.StringLiteral;
    }

    /**
     * 取出文本语义节点的字符串内容。
     */
    private static String textOf(ConditionExpr expr) {
        if (expr instanceof ConditionExpr.Identifier identifier) {
            return identifier.name();
        }
        if (expr instanceof ConditionExpr.StringLiteral literal) {
            return literal.value();
        }
        throw new IllegalStateException("not a textual operand: " + expr);
    }

    /**
     * 构造“裸文本节点无法直接求值”的异常。
     */
    private static IllegalArgumentException unsupportedText(String text) {
        return new IllegalArgumentException("text operand cannot be evaluated directly: " + text);
    }
}
