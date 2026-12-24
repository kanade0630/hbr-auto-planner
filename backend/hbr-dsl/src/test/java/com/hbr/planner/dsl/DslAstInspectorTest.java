package com.hbr.planner.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class DslAstInspectorTest {

    private final DslAstInspector inspector = new DslAstInspector();

    @Test
    void acceptsValidBattleCondition() {
        DslValidationReport report =
                inspector.inspectSource("CountBC(IsPlayer() && IsTeam(31A)==1)>=3 && IsFront()");

        assertTrue(report.isValid());
        assertFalse(report.hasUnknownFunction());
        assertTrue(report.unknownFunctions().isEmpty());
        assertEquals(Set.of("CountBC", "IsPlayer", "IsTeam", "IsFront"), report.referencedFunctions());
    }

    @Test
    void detectsUnknownFunction() {
        DslValidationReport report = inspector.inspectSource("Nope()");

        assertFalse(report.isValid());
        assertTrue(report.hasUnknownFunction());
        assertEquals(Set.of("Nope"), report.unknownFunctions());
        assertEquals(DslValidationIssueType.UNKNOWN_FUNCTION, report.issues().getFirst().type());
        assertEquals("Nope", report.issues().getFirst().functionName());
    }

    @Test
    void detectsUnknownFunctionInsidePredicateSubtree() {
        DslValidationReport report = inspector.inspectSource("CountBC(IsPlayer() && Nope())>0");

        assertFalse(report.isValid());
        assertEquals(Set.of("Nope"), report.unknownFunctions());
        assertTrue(report.referencedFunctions().contains("CountBC"));
    }

    @Test
    void detectsUnknownPredicateFunction() {
        DslValidationReport report = inspector.inspectSource("HigherOrder(IsPlayer())");

        assertFalse(report.isValid());
        assertEquals(Set.of("HigherOrder"), report.unknownFunctions());
    }

    @Test
    void detectsTooManyArguments() {
        DslValidationReport report = inspector.inspectSource("IsFront(1)");

        assertFalse(report.isValid());
        assertEquals(DslValidationIssueType.INVALID_ARITY, report.issues().getFirst().type());
    }

    @Test
    void detectsTooFewArgumentsForPredicateFunction() {
        DslValidationReport report = inspector.inspectSource("CountBC()");

        assertFalse(report.isValid());
        assertEquals(DslValidationIssueType.INVALID_ARITY, report.issues().getFirst().type());
        assertEquals("CountBC", report.issues().getFirst().functionName());
    }

    @Test
    void detectsInvalidIntArgument() {
        DslValidationReport report = inspector.inspectSource("SpecialStatusCountByType(Fire)");

        assertFalse(report.isValid());
        assertEquals(DslValidationIssueType.INVALID_ARGUMENT_TYPE, report.issues().getFirst().type());
    }

    @Test
    void detectsInvalidIdentifierArgument() {
        DslValidationReport report = inspector.inspectSource("IsCharacter(146)");

        assertFalse(report.isValid());
        assertEquals(DslValidationIssueType.INVALID_ARGUMENT_TYPE, report.issues().getFirst().type());
    }

    @Test
    void detectsPredicateArgumentGivenAsBareIdentifier() {
        DslValidationReport report = inspector.inspectSource("CountBC(IsPlayer)");

        assertFalse(report.isValid());
        assertEquals(DslValidationIssueType.INVALID_ARGUMENT_TYPE, report.issues().getFirst().type());
    }

    @Test
    void detectsPredicateArgumentGivenAsStringLiteral() {
        DslValidationReport report = inspector.inspectSource("CountBC(\"IsPlayer()\")");

        assertFalse(report.isValid());
        assertEquals(DslValidationIssueType.INVALID_ARGUMENT_TYPE, report.issues().getFirst().type());
    }

    @Test
    void rejectsBareIdentifierInValuePosition() {
        DslValidationReport report = inspector.inspectSource("Card");

        assertFalse(report.isValid());
        assertEquals(DslValidationIssueType.UNSUPPORTED_EXPRESSION, report.issues().getFirst().type());
    }

    @Test
    void rejectsBareIdentifierInArithmetic() {
        DslValidationReport report = inspector.inspectSource("Character + 1");

        assertFalse(report.isValid());
        assertEquals(DslValidationIssueType.UNSUPPORTED_EXPRESSION, report.issues().getFirst().type());
    }

    @Test
    void rejectsBareStringLiteralInValuePosition() {
        DslValidationReport report = inspector.inspectSource("\"Fire\"");

        assertFalse(report.isValid());
        assertEquals(DslValidationIssueType.UNSUPPORTED_EXPRESSION, report.issues().getFirst().type());
    }

    @Test
    void rejectsTextualOrderingComparison() {
        DslValidationReport report = inspector.inspectSource("Identifier(\"a\") < \"b\"");

        assertFalse(report.isValid());
        assertTrue(report.issues().stream()
                .anyMatch(issue -> issue.type() == DslValidationIssueType.UNSUPPORTED_EXPRESSION));
    }

    @Test
    void acceptsTextualEqualityComparison() {
        DslValidationReport report = inspector.inspectSource("Fire == \"Fire\"");

        assertTrue(report.isValid());
    }

    @Test
    void acceptsAllOperatorsAndLiterals() {
        DslValidationReport report =
                inspector.inspectSource("!IsFront() && -Sp() + 1 * 2 / 3 - 4 >= 0 || true");

        assertTrue(report.isValid());
        assertEquals(Set.of("IsFront", "Sp"), report.referencedFunctions());
    }

    @Test
    void inspectsManuallyBuiltTrees() {
        ConditionExpr expr = new ConditionExpr.And(
                new ConditionExpr.Or(
                        new ConditionExpr.Not(new ConditionExpr.FunctionCall("IsFront", List.of())),
                        new ConditionExpr.Literal(true)),
                new ConditionExpr.Comparison(
                        ConditionExpr.ComparisonOperator.GT,
                        new ConditionExpr.BinaryArithmetic(
                                ConditionExpr.ArithmeticOperator.ADD,
                                new ConditionExpr.UnaryMinus(new ConditionExpr.NumberLiteral(1)),
                                new ConditionExpr.NumberLiteral(2)),
                        new ConditionExpr.NumberLiteral(0)));

        DslValidationReport report = inspector.inspect(expr);

        assertTrue(report.isValid());
        assertEquals(Set.of("IsFront"), report.referencedFunctions());
    }

    @Test
    void inspectsCustomRegistryForAllParamTypes() {
        DslFunctionRegistry custom = DslFunctionRegistry.of(List.of(
                new DslFunctionSpec("IntFn", 1, 1, List.of(DslParamType.INT), DslReturnType.NUMBER),
                new DslFunctionSpec("NumFn", 1, 1, List.of(DslParamType.NUMBER), DslReturnType.NUMBER),
                new DslFunctionSpec("IdFn", 1, 1, List.of(DslParamType.IDENTIFIER), DslReturnType.BOOLEAN),
                new DslFunctionSpec("StrFn", 1, 1, List.of(DslParamType.STRING), DslReturnType.BOOLEAN)));
        DslAstInspector customInspector = new DslAstInspector(custom);

        assertTrue(customInspector.inspectSource("IntFn(-1) > 0").isValid());
        assertTrue(customInspector.inspectSource("NumFn(1 + 2) > 0").isValid());
        assertTrue(customInspector.inspectSource("IdFn(Fire)").isValid());
        assertTrue(customInspector.inspectSource("StrFn(\"Fire\")").isValid());

        assertFalse(customInspector.inspectSource("IntFn(1.5) > 0").isValid());
        assertFalse(customInspector.inspectSource("NumFn(Fire) > 0").isValid());
        assertFalse(customInspector.inspectSource("IdFn(\"Fire\")").isValid());
        assertFalse(customInspector.inspectSource("StrFn(Fire)").isValid());
    }

    @Test
    void rejectsNullArguments() {
        assertThrows(IllegalArgumentException.class, () -> new DslAstInspector(null));
        assertThrows(IllegalArgumentException.class, () -> inspector.inspect(null));
    }

    @Test
    void reportNormalizesNullCollections() {
        DslValidationReport report = new DslValidationReport(null, null, null);

        assertTrue(report.isValid());
        assertFalse(report.hasUnknownFunction());
        assertEquals(Set.of(), report.referencedFunctions());
        assertEquals(List.of(), report.issues());
        assertThrows(UnsupportedOperationException.class, () -> report.issues().clear());
    }

    @Test
    void reportKeepsInsertionOrder() {
        DslValidationReport report = inspector.inspectSource("Turn() && Sp() && IsFront()");

        assertEquals(List.of("Turn", "Sp", "IsFront"), List.copyOf(report.referencedFunctions()));
    }

    @Test
    void issueRequiresTypeAndMessage() {
        assertThrows(NullPointerException.class,
                () -> new DslValidationIssue(null, "f", "message"));
        assertThrows(NullPointerException.class,
                () -> new DslValidationIssue(DslValidationIssueType.UNKNOWN_FUNCTION, "f", null));
    }
}
