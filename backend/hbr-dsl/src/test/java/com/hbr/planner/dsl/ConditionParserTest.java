package com.hbr.planner.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConditionParserTest {

    @Test
    void blankAndNoneSourcesParseToTrueLiteral() {
        assertEquals(new ConditionExpr.Literal(true), ConditionParser.parse(""));
        assertEquals(new ConditionExpr.Literal(true), ConditionParser.parse("   "));
        assertEquals(new ConditionExpr.Literal(true), ConditionParser.parse("\t\n"));
        assertEquals(new ConditionExpr.Literal(true), ConditionParser.parse("None"));
        assertEquals(new ConditionExpr.Literal(true), ConditionParser.parse("  None  "));
    }

    @Test
    void nullSourceIsRejected() {
        ConditionParseException ex =
                assertThrows(ConditionParseException.class, () -> ConditionParser.parse(null));

        assertEquals(0, ex.position());
        assertEquals(1, ex.line());
        assertEquals(1, ex.column());
    }

    @Test
    void parsesBooleanLiterals() {
        assertEquals(new ConditionExpr.Literal(true), ConditionParser.parse("true"));
        assertEquals(new ConditionExpr.Literal(false), ConditionParser.parse("false"));
    }

    @Test
    void parsesNumberAndStringLiterals() {
        assertEquals(new ConditionExpr.NumberLiteral(146), ConditionParser.parse("146"));
        assertEquals(new ConditionExpr.NumberLiteral(0.5), ConditionParser.parse("0.5"));
        assertEquals(new ConditionExpr.StringLiteral("Fire"), ConditionParser.parse("\"Fire\""));
    }

    @Test
    void parsesBareIdentifier() {
        assertEquals(new ConditionExpr.Identifier("31A"), ConditionParser.parse("31A"));
    }

    @Test
    void parsesZeroArgumentFunctionCall() {
        assertEquals(new ConditionExpr.FunctionCall("IsFront", List.of()), ConditionParser.parse("IsFront()"));
    }

    @Test
    void parsesScalarArgumentsIntoLegacyFunctionCall() {
        ConditionExpr expr = ConditionParser.parse("SpecialStatusCountByType(146)");

        assertEquals(new ConditionExpr.FunctionCall("SpecialStatusCountByType", List.of("146")), expr);
    }

    @Test
    void parsesIdentifierArgumentIntoLegacyFunctionCall() {
        ConditionExpr expr = ConditionParser.parse("IsCharacter(CReaper)");

        assertEquals(new ConditionExpr.FunctionCall("IsCharacter", List.of("CReaper")), expr);
    }

    @Test
    void parsesDigitPrefixedIdentifierArgument() {
        ConditionExpr expr = ConditionParser.parse("IsTeam(31A)");

        assertEquals(new ConditionExpr.FunctionCall("IsTeam", List.of("31A")), expr);
    }

    @Test
    void parsesMultipleScalarArguments() {
        ConditionExpr expr = ConditionParser.parse("Probe(1, 2.5, Fire)");

        assertEquals(new ConditionExpr.FunctionCall("Probe", List.of("1", "2.5", "Fire")), expr);
    }

    @Test
    void parsesStringLiteralArgumentAsPredicateCall() {
        ConditionExpr expr = ConditionParser.parse("IsZone(\"Fire\")");

        ConditionExpr.PredicateFunctionCall call =
                assertInstanceOf(ConditionExpr.PredicateFunctionCall.class, expr);
        assertEquals("IsZone", call.name());
        assertEquals(List.of(new ConditionExpr.StringLiteral("Fire")), call.arguments());
    }

    @Test
    void parsesPredicateFunctionAsPredicateCall() {
        ConditionExpr expr = ConditionParser.parse("CountBC(IsPlayer())");

        ConditionExpr.PredicateFunctionCall call =
                assertInstanceOf(ConditionExpr.PredicateFunctionCall.class, expr);
        assertEquals("CountBC", call.name());
        assertEquals(1, call.arguments().size());
        assertEquals(new ConditionExpr.FunctionCall("IsPlayer", List.of()), call.arguments().get(0));
    }

    @Test
    void parsesEmptyPredicateFunctionAsPredicateCall() {
        ConditionExpr expr = ConditionParser.parse("CountBC()");

        assertInstanceOf(ConditionExpr.PredicateFunctionCall.class, expr);
    }

    @Test
    void orHasLowerPrecedenceThanAnd() {
        ConditionExpr expr = ConditionParser.parse("a() || b() && c()");

        ConditionExpr.Or or = assertInstanceOf(ConditionExpr.Or.class, expr);
        assertEquals(new ConditionExpr.FunctionCall("a", List.of()), or.left());
        assertInstanceOf(ConditionExpr.And.class, or.right());
    }

    @Test
    void andIsLeftAssociative() {
        ConditionExpr expr = ConditionParser.parse("a() && b() && c()");

        ConditionExpr.And outer = assertInstanceOf(ConditionExpr.And.class, expr);
        assertInstanceOf(ConditionExpr.And.class, outer.left());
        assertEquals(new ConditionExpr.FunctionCall("c", List.of()), outer.right());
    }

    @Test
    void orIsLeftAssociative() {
        ConditionExpr expr = ConditionParser.parse("a() || b() || c()");

        ConditionExpr.Or outer = assertInstanceOf(ConditionExpr.Or.class, expr);
        assertInstanceOf(ConditionExpr.Or.class, outer.left());
        assertEquals(new ConditionExpr.FunctionCall("c", List.of()), outer.right());
    }

    @Test
    void parenthesesOverridePrecedence() {
        ConditionExpr expr = ConditionParser.parse("(a() || b()) && c()");

        ConditionExpr.And and = assertInstanceOf(ConditionExpr.And.class, expr);
        assertInstanceOf(ConditionExpr.Or.class, and.left());
        assertEquals(new ConditionExpr.FunctionCall("c", List.of()), and.right());
    }

    @Test
    void parsesAllComparisonOperators() {
        assertComparison("==", ConditionExpr.ComparisonOperator.EQ);
        assertComparison("!=", ConditionExpr.ComparisonOperator.NE);
        assertComparison("<", ConditionExpr.ComparisonOperator.LT);
        assertComparison("<=", ConditionExpr.ComparisonOperator.LE);
        assertComparison(">", ConditionExpr.ComparisonOperator.GT);
        assertComparison(">=", ConditionExpr.ComparisonOperator.GE);
    }

    @Test
    void comparisonHasLowerPrecedenceThanArithmetic() {
        ConditionExpr expr = ConditionParser.parse("Sp() + 1 > 3");

        ConditionExpr.Comparison comparison = assertInstanceOf(ConditionExpr.Comparison.class, expr);
        assertInstanceOf(ConditionExpr.BinaryArithmetic.class, comparison.left());
        assertEquals(new ConditionExpr.NumberLiteral(3), comparison.right());
    }

    @Test
    void additiveIsLeftAssociative() {
        ConditionExpr expr = ConditionParser.parse("1 - 2 - 3");

        ConditionExpr.BinaryArithmetic outer =
                assertInstanceOf(ConditionExpr.BinaryArithmetic.class, expr);
        assertEquals(ConditionExpr.ArithmeticOperator.SUB, outer.operator());
        assertInstanceOf(ConditionExpr.BinaryArithmetic.class, outer.left());
        assertEquals(new ConditionExpr.NumberLiteral(3), outer.right());
    }

    @Test
    void multiplicativeBindsTighterThanAdditive() {
        ConditionExpr expr = ConditionParser.parse("1 + 2 * 3");

        ConditionExpr.BinaryArithmetic outer =
                assertInstanceOf(ConditionExpr.BinaryArithmetic.class, expr);
        assertEquals(ConditionExpr.ArithmeticOperator.ADD, outer.operator());
        ConditionExpr.BinaryArithmetic inner =
                assertInstanceOf(ConditionExpr.BinaryArithmetic.class, outer.right());
        assertEquals(ConditionExpr.ArithmeticOperator.MUL, inner.operator());
    }

    @Test
    void parsesAllArithmeticOperators() {
        assertEquals(ConditionExpr.ArithmeticOperator.ADD, arithmeticOperator("1 + 2"));
        assertEquals(ConditionExpr.ArithmeticOperator.SUB, arithmeticOperator("1 - 2"));
        assertEquals(ConditionExpr.ArithmeticOperator.MUL, arithmeticOperator("1 * 2"));
        assertEquals(ConditionExpr.ArithmeticOperator.DIV, arithmeticOperator("1 / 2"));
    }

    @Test
    void parsesUnaryMinusAndNot() {
        ConditionExpr minus = ConditionParser.parse("-1");
        assertEquals(
                new ConditionExpr.UnaryMinus(new ConditionExpr.NumberLiteral(1)),
                minus);

        ConditionExpr not = ConditionParser.parse("!IsFront()");
        assertEquals(
                new ConditionExpr.Not(new ConditionExpr.FunctionCall("IsFront", List.of())),
                not);
    }

    @Test
    void unaryOperatorsAreRightAssociative() {
        ConditionExpr expr = ConditionParser.parse("--1");

        ConditionExpr.UnaryMinus outer = assertInstanceOf(ConditionExpr.UnaryMinus.class, expr);
        assertInstanceOf(ConditionExpr.UnaryMinus.class, outer.operand());
    }

    @Test
    void unaryMinusBindsTighterThanMultiplication() {
        ConditionExpr expr = ConditionParser.parse("2 * -3");

        ConditionExpr.BinaryArithmetic arithmetic =
                assertInstanceOf(ConditionExpr.BinaryArithmetic.class, expr);
        assertInstanceOf(ConditionExpr.UnaryMinus.class, arithmetic.right());
    }

    @Test
    void rejectsNonAssociativeComparison() {
        ConditionParseException ex = assertThrows(
                ConditionParseException.class, () -> ConditionParser.parse("1 < 2 < 3"));

        assertTrue(ex.getMessage().contains("不可结合"));
    }

    @Test
    void rejectsMissingClosingParenthesis() {
        assertThrows(ConditionParseException.class, () -> ConditionParser.parse("(IsFront()"));
        assertThrows(ConditionParseException.class, () -> ConditionParser.parse("IsFront("));
    }

    @Test
    void rejectsTrailingTokens() {
        ConditionParseException ex = assertThrows(
                ConditionParseException.class, () -> ConditionParser.parse("IsFront() IsDead()"));

        assertTrue(ex.getMessage().contains("多余"));
    }

    @Test
    void rejectsUnexpectedToken() {
        ConditionParseException ex =
                assertThrows(ConditionParseException.class, () -> ConditionParser.parse(")"));

        assertEquals(0, ex.position());
        assertEquals(1, ex.column());
    }

    @Test
    void rejectsTrailingCommaInArguments() {
        assertThrows(ConditionParseException.class, () -> ConditionParser.parse("Probe(1,)"));
    }

    @Test
    void rejectsOverflowingNumberLiteral() {
        ConditionParseException ex = assertThrows(ConditionParseException.class,
                () -> ConditionParser.parse("1" + "0".repeat(400)));

        assertTrue(ex.getMessage().contains("取值范围"));
    }

    @Test
    void parserInstanceIsReusable() {
        ConditionParser parser = new ConditionParser();

        assertEquals(new ConditionExpr.FunctionCall("IsFront", List.of()), parser.parseExpression("IsFront()"));
        assertEquals(new ConditionExpr.FunctionCall("IsDead", List.of()), parser.parseExpression("IsDead()"));
        assertEquals(new ConditionExpr.Literal(true), parser.parseExpression("None"));
    }

    @Test
    void formatsScalarNumbers() {
        assertEquals("146", ConditionParser.formatScalarNumber(146.0));
        assertEquals("0.5", ConditionParser.formatScalarNumber(0.5));
        assertEquals("1.0E19", ConditionParser.formatScalarNumber(1.0e19));
    }

    @Test
    void astNodesValidateConstructorArguments() {
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpr.NumberLiteral(Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new ConditionExpr.NumberLiteral(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpr.StringLiteral(null));
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpr.Identifier("  "));
        assertThrows(IllegalArgumentException.class, () -> new ConditionExpr.UnaryMinus(null));
        assertThrows(IllegalArgumentException.class,
                () -> new ConditionExpr.BinaryArithmetic(null, new ConditionExpr.Literal(true),
                        new ConditionExpr.Literal(true)));
        assertThrows(IllegalArgumentException.class,
                () -> new ConditionExpr.Comparison(null, new ConditionExpr.Literal(true),
                        new ConditionExpr.Literal(true)));
        assertThrows(IllegalArgumentException.class,
                () -> new ConditionExpr.PredicateFunctionCall(" ", List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> new ConditionExpr.PredicateFunctionCall("CountBC",
                        java.util.Arrays.asList((ConditionExpr) null)));
        assertEquals(List.of(),
                new ConditionExpr.PredicateFunctionCall("CountBC", null).arguments());
    }

    private static void assertComparison(String operator, ConditionExpr.ComparisonOperator expected) {
        ConditionExpr expr = ConditionParser.parse("Sp() " + operator + " 1");
        ConditionExpr.Comparison comparison = assertInstanceOf(ConditionExpr.Comparison.class, expr);
        assertEquals(expected, comparison.operator());
    }

    private static ConditionExpr.ArithmeticOperator arithmeticOperator(String source) {
        ConditionExpr.BinaryArithmetic arithmetic =
                assertInstanceOf(ConditionExpr.BinaryArithmetic.class, ConditionParser.parse(source));
        return arithmetic.operator();
    }
}
