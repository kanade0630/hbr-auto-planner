package com.hbr.planner.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConditionEvaluatorNumericTest {

    private static final ConditionEvaluationContext NUMERIC_CONTEXT =
            (name, arguments) -> switch (name) {
                case "True" -> true;
                case "One" -> true;
                case "Zero" -> false;
                default -> throw new IllegalStateException("unexpected function: " + name);
            };

    private final ConditionEvaluator evaluator = new ConditionEvaluator(NUMERIC_CONTEXT);

    @Test
    void evaluatesNumbersAsBooleans() {
        assertTrue(evaluator.evaluate(new ConditionExpr.NumberLiteral(1.0)));
        assertFalse(evaluator.evaluate(new ConditionExpr.NumberLiteral(0.0)));
        assertTrue(evaluator.evaluate(new ConditionExpr.UnaryMinus(new ConditionExpr.NumberLiteral(1.0))));
    }

    @Test
    void evaluatesBooleansAsNumbers() {
        assertEquals(1.0, evaluator.evaluateNumber(new ConditionExpr.Literal(true)));
        assertEquals(0.0, evaluator.evaluateNumber(new ConditionExpr.Literal(false)));
        assertEquals(0.0, evaluator.evaluateNumber(new ConditionExpr.Not(new ConditionExpr.Literal(true))));
        assertEquals(1.0, evaluator.evaluateNumber(new ConditionExpr.Not(new ConditionExpr.Literal(false))));
        assertEquals(1.0, evaluator.evaluateNumber(
                new ConditionExpr.And(new ConditionExpr.Literal(true), new ConditionExpr.Literal(true))));
        assertEquals(0.0, evaluator.evaluateNumber(
                new ConditionExpr.And(new ConditionExpr.Literal(true), new ConditionExpr.Literal(false))));
        assertEquals(1.0, evaluator.evaluateNumber(
                new ConditionExpr.Or(new ConditionExpr.Literal(false), new ConditionExpr.Literal(true))));
        assertEquals(0.0, evaluator.evaluateNumber(
                new ConditionExpr.Or(new ConditionExpr.Literal(false), new ConditionExpr.Literal(false))));
        assertEquals(1.0, evaluator.evaluateNumber(
                new ConditionExpr.Comparison(ConditionExpr.ComparisonOperator.EQ,
                        new ConditionExpr.NumberLiteral(1), new ConditionExpr.NumberLiteral(1))));
    }

    @Test
    void evaluatesNumberLiteralsAndUnaryMinus() {
        assertEquals(2.5, evaluator.evaluateNumber(new ConditionExpr.NumberLiteral(2.5)));
        assertEquals(-2.5, evaluator.evaluateNumber(
                new ConditionExpr.UnaryMinus(new ConditionExpr.NumberLiteral(2.5))));
    }

    @Test
    void evaluatesAllArithmeticOperators() {
        assertEquals(3.0, arithmetic(ConditionExpr.ArithmeticOperator.ADD, 1, 2));
        assertEquals(-1.0, arithmetic(ConditionExpr.ArithmeticOperator.SUB, 1, 2));
        assertEquals(2.0, arithmetic(ConditionExpr.ArithmeticOperator.MUL, 1, 2));
        assertEquals(0.5, arithmetic(ConditionExpr.ArithmeticOperator.DIV, 1, 2));
    }

    @Test
    void arithmeticResultIsConvertedToBoolean() {
        ConditionExpr expr = new ConditionExpr.BinaryArithmetic(
                ConditionExpr.ArithmeticOperator.ADD,
                new ConditionExpr.NumberLiteral(1),
                new ConditionExpr.NumberLiteral(1));

        assertTrue(evaluator.evaluate(expr));
    }

    @Test
    void divisionByZeroThrows() {
        ConditionExpr expr = new ConditionExpr.BinaryArithmetic(
                ConditionExpr.ArithmeticOperator.DIV,
                new ConditionExpr.NumberLiteral(1),
                new ConditionExpr.NumberLiteral(0));

        assertThrows(ArithmeticException.class, () -> evaluator.evaluateNumber(expr));
        assertThrows(ArithmeticException.class, () -> evaluator.evaluate(expr));
    }

    @Test
    void evaluatesNumericComparisons() {
        assertTrue(compare(ConditionExpr.ComparisonOperator.EQ, 1, 1));
        assertFalse(compare(ConditionExpr.ComparisonOperator.EQ, 1, 2));
        assertTrue(compare(ConditionExpr.ComparisonOperator.NE, 1, 2));
        assertFalse(compare(ConditionExpr.ComparisonOperator.NE, 1, 1));
        assertTrue(compare(ConditionExpr.ComparisonOperator.LT, 1, 2));
        assertFalse(compare(ConditionExpr.ComparisonOperator.LT, 2, 1));
        assertTrue(compare(ConditionExpr.ComparisonOperator.LE, 1, 1));
        assertFalse(compare(ConditionExpr.ComparisonOperator.LE, 2, 1));
        assertTrue(compare(ConditionExpr.ComparisonOperator.GT, 2, 1));
        assertFalse(compare(ConditionExpr.ComparisonOperator.GT, 1, 2));
        assertTrue(compare(ConditionExpr.ComparisonOperator.GE, 1, 1));
        assertFalse(compare(ConditionExpr.ComparisonOperator.GE, 1, 2));
    }

    @Test
    void evaluatesTextualEqualityComparisons() {
        assertTrue(evaluator.evaluate(new ConditionExpr.Comparison(
                ConditionExpr.ComparisonOperator.EQ,
                new ConditionExpr.Identifier("Fire"),
                new ConditionExpr.Identifier("Fire"))));
        assertTrue(evaluator.evaluate(new ConditionExpr.Comparison(
                ConditionExpr.ComparisonOperator.NE,
                new ConditionExpr.Identifier("Fire"),
                new ConditionExpr.StringLiteral("Ice"))));
        assertTrue(evaluator.evaluate(new ConditionExpr.Comparison(
                ConditionExpr.ComparisonOperator.EQ,
                new ConditionExpr.StringLiteral("Fire"),
                new ConditionExpr.Identifier("Fire"))));
    }

    @Test
    void rejectsTextualOrderingComparisons() {
        for (ConditionExpr.ComparisonOperator operator : List.of(
                ConditionExpr.ComparisonOperator.LT,
                ConditionExpr.ComparisonOperator.LE,
                ConditionExpr.ComparisonOperator.GT,
                ConditionExpr.ComparisonOperator.GE)) {
            ConditionExpr expr = new ConditionExpr.Comparison(
                    operator, new ConditionExpr.Identifier("Fire"), new ConditionExpr.Identifier("Ice"));
            assertThrows(IllegalArgumentException.class, () -> evaluator.evaluate(expr));
        }
    }

    @Test
    void rejectsBareTextOperands() {
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.evaluate(new ConditionExpr.Identifier("Fire")));
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.evaluate(new ConditionExpr.StringLiteral("Fire")));
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.evaluateNumber(new ConditionExpr.Identifier("Fire")));
        assertThrows(IllegalArgumentException.class,
                () -> evaluator.evaluateNumber(new ConditionExpr.StringLiteral("Fire")));
    }

    @Test
    void delegatesNumericFunctionToContext() {
        ConditionEvaluator numeric = new ConditionEvaluator(new ConditionEvaluationContext() {
            @Override
            public boolean evaluateFunction(String name, List<String> arguments) {
                return false;
            }

            @Override
            public double evaluateNumericFunction(String name, List<String> arguments) {
                return 42.0;
            }
        });

        assertEquals(42.0, numeric.evaluateNumber(new ConditionExpr.FunctionCall("Sp", List.of())));
        assertTrue(numeric.evaluate(new ConditionExpr.FunctionCall("Sp", List.of())));
    }

    @Test
    void defaultNumericFunctionFallsBackToBoolean() {
        assertEquals(1.0, evaluator.evaluateNumber(new ConditionExpr.FunctionCall("True", List.of())));
        assertEquals(0.0, evaluator.evaluateNumber(new ConditionExpr.FunctionCall("Zero", List.of())));
    }

    @Test
    void defaultPredicateFunctionThrows() {
        ConditionExpr expr = new ConditionExpr.PredicateFunctionCall(
                "CountBC", List.of(new ConditionExpr.Literal(true)));

        assertThrows(UnsupportedOperationException.class, () -> evaluator.evaluate(expr));
        assertThrows(UnsupportedOperationException.class, () -> evaluator.evaluateNumber(expr));
    }

    @Test
    void delegatesPredicateFunctionToContext() {
        ConditionEvaluator predicate = new ConditionEvaluator(new ConditionEvaluationContext() {
            @Override
            public boolean evaluateFunction(String name, List<String> arguments) {
                return "True".equals(name);
            }

            @Override
            public double evaluatePredicateFunction(
                    String name, List<ConditionExpr> arguments, ConditionEvaluator evaluator) {
                assertEquals("CountBC", name);
                assertEquals(1, arguments.size());
                // 回调外部求值器，验证高阶谓词链路可用
                return evaluator.evaluate(arguments.getFirst()) ? 3.0 : 0.0;
            }
        });
        ConditionExpr expr = new ConditionExpr.PredicateFunctionCall(
                "CountBC", List.of(new ConditionExpr.FunctionCall("True", List.of())));

        assertEquals(3.0, predicate.evaluateNumber(expr));
        assertTrue(predicate.evaluate(expr));
    }

    @Test
    void rejectsNullContext() {
        assertThrows(NullPointerException.class, () -> new ConditionEvaluator(null));
    }

    @Test
    void shortCircuitsNumericEvaluationOfLogicalNodes() {
        ConditionExpr and = new ConditionExpr.And(
                new ConditionExpr.Literal(false),
                new ConditionExpr.FunctionCall("Boom", List.of()));
        ConditionExpr or = new ConditionExpr.Or(
                new ConditionExpr.Literal(true),
                new ConditionExpr.FunctionCall("Boom", List.of()));

        assertEquals(0.0, evaluator.evaluateNumber(and));
        assertEquals(1.0, evaluator.evaluateNumber(or));
    }

    private double arithmetic(ConditionExpr.ArithmeticOperator operator, double left, double right) {
        return evaluator.evaluateNumber(new ConditionExpr.BinaryArithmetic(
                operator,
                new ConditionExpr.NumberLiteral(left),
                new ConditionExpr.NumberLiteral(right)));
    }

    private boolean compare(ConditionExpr.ComparisonOperator operator, double left, double right) {
        return evaluator.evaluate(new ConditionExpr.Comparison(
                operator,
                new ConditionExpr.NumberLiteral(left),
                new ConditionExpr.NumberLiteral(right)));
    }
}
