package com.hbr.planner.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class ConditionEvaluatorSmokeTest {

    private static final ConditionEvaluationContext ALWAYS_TRUE =
            (name, arguments) -> "True".equals(name);

    @Test
    void literalsEvaluateToTheirValue() {
        ConditionEvaluator evaluator = new ConditionEvaluator(ALWAYS_TRUE);

        assertTrue(evaluator.evaluate(new ConditionExpr.Literal(true)));
        assertFalse(evaluator.evaluate(new ConditionExpr.Literal(false)));
    }

    @Test
    void notInvertsOperand() {
        ConditionEvaluator evaluator = new ConditionEvaluator(ALWAYS_TRUE);

        assertFalse(evaluator.evaluate(new ConditionExpr.Not(new ConditionExpr.Literal(true))));
        assertTrue(evaluator.evaluate(new ConditionExpr.Not(new ConditionExpr.Literal(false))));
    }

    @Test
    void andShortCircuitsWhenLeftIsFalse() {
        List<String> visited = new ArrayList<>();
        ConditionEvaluator evaluator = new ConditionEvaluator((name, arguments) -> {
            visited.add(name);
            return true;
        });

        ConditionExpr expr = new ConditionExpr.And(
                new ConditionExpr.Literal(false),
                new ConditionExpr.FunctionCall("Probe", List.of()));

        assertFalse(evaluator.evaluate(expr));
        assertTrue(visited.isEmpty(), "right operand must not be evaluated");
    }

    @Test
    void orShortCircuitsWhenLeftIsTrue() {
        List<String> visited = new ArrayList<>();
        ConditionEvaluator evaluator = new ConditionEvaluator((name, arguments) -> {
            visited.add(name);
            return true;
        });

        ConditionExpr expr = new ConditionExpr.Or(
                new ConditionExpr.Literal(true),
                new ConditionExpr.FunctionCall("Probe", List.of()));

        assertTrue(evaluator.evaluate(expr));
        assertTrue(visited.isEmpty(), "right operand must not be evaluated");
    }

    @Test
    void andEvaluatesBothOperandsWhenLeftIsTrue() {
        ConditionEvaluator evaluator = new ConditionEvaluator((name, arguments) -> "Right".equals(name));

        ConditionExpr expr = new ConditionExpr.And(
                new ConditionExpr.Literal(true),
                new ConditionExpr.FunctionCall("Right", List.of()));

        assertTrue(evaluator.evaluate(expr));
    }

    @Test
    void functionCallDelegatesToContextWithDefensiveArguments() {
        List<String> arguments = new ArrayList<>();
        arguments.add("A");
        ConditionExpr.FunctionCall call = new ConditionExpr.FunctionCall("IsFront", arguments);
        arguments.add("B");

        assertEquals(List.of("A"), call.arguments());
        assertThrows(UnsupportedOperationException.class, () -> call.arguments().add("C"));

        ConditionEvaluator evaluator = new ConditionEvaluator((name, args) ->
                "IsFront".equals(name) && List.of("A").equals(args));

        assertTrue(evaluator.evaluate(call));
    }

    @Test
    void functionCallRejectsBlankName() {
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpr.FunctionCall("  ", List.of()));
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpr.FunctionCall(null, List.of()));
    }

    @Test
    void functionCallNormalizesNullArguments() {
        ConditionExpr.FunctionCall call = new ConditionExpr.FunctionCall("Probe", null);

        assertEquals(List.of(), call.arguments());
    }

    @Test
    void nestedExpressionEvaluatesCorrectly() {
        ConditionEvaluator evaluator = new ConditionEvaluator((name, arguments) -> "A".equals(arguments.getFirst()));

        ConditionExpr expr = new ConditionExpr.Or(
                new ConditionExpr.And(
                        new ConditionExpr.Not(new ConditionExpr.Literal(false)),
                        new ConditionExpr.FunctionCall("IsFront", List.of("A"))),
                new ConditionExpr.Literal(false));

        assertTrue(evaluator.evaluate(expr));
    }
}
