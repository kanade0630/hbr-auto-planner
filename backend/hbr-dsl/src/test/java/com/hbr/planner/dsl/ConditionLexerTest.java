package com.hbr.planner.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class ConditionLexerTest {

    @Test
    void tokenizesOperatorsAndPunctuation() {
        List<ConditionToken> tokens = ConditionLexer.tokenize("() , || && ! == != < <= > >= + - * /");

        assertEquals(
                List.of(
                        ConditionTokenType.LPAREN,
                        ConditionTokenType.RPAREN,
                        ConditionTokenType.COMMA,
                        ConditionTokenType.OR,
                        ConditionTokenType.AND,
                        ConditionTokenType.NOT,
                        ConditionTokenType.EQ,
                        ConditionTokenType.NE,
                        ConditionTokenType.LT,
                        ConditionTokenType.LE,
                        ConditionTokenType.GT,
                        ConditionTokenType.GE,
                        ConditionTokenType.PLUS,
                        ConditionTokenType.MINUS,
                        ConditionTokenType.STAR,
                        ConditionTokenType.SLASH,
                        ConditionTokenType.EOF),
                tokens.stream().map(ConditionToken::type).toList());
    }

    @Test
    void tracksPositionLineAndColumn() {
        List<ConditionToken> tokens = ConditionLexer.tokenize("IsFront()\n  && Sp()>0");

        ConditionToken and = tokens.get(3);
        assertEquals(ConditionTokenType.AND, and.type());
        assertEquals("&&", and.lexeme());
        assertEquals(12, and.position());
        assertEquals(2, and.line());
        assertEquals(3, and.column());

        ConditionToken eof = tokens.getLast();
        assertEquals(ConditionTokenType.EOF, eof.type());
        assertEquals("", eof.lexeme());
        assertEquals(2, eof.line());
    }

    @Test
    void tokenizesIntegersAndDecimals() {
        List<ConditionToken> tokens = ConditionLexer.tokenize("146 0.5 200.0");

        assertEquals(ConditionTokenType.NUMBER, tokens.get(0).type());
        assertEquals("146", tokens.get(0).lexeme());
        assertEquals(ConditionTokenType.NUMBER, tokens.get(1).type());
        assertEquals("0.5", tokens.get(1).lexeme());
        assertEquals("200.0", tokens.get(2).lexeme());
    }

    @Test
    void tokenizesDigitPrefixedIdentifiers() {
        List<ConditionToken> tokens = ConditionLexer.tokenize("31A 31C 31D 31E 97_Evolve_1_a");

        assertEquals(ConditionTokenType.IDENTIFIER, tokens.get(0).type());
        assertEquals("31A", tokens.get(0).lexeme());
        assertEquals("31E", tokens.get(3).lexeme());
        assertEquals("97_Evolve_1_a", tokens.get(4).lexeme());
    }

    @Test
    void tokenizesDottedAndUnderscoredIdentifiers() {
        List<ConditionToken> tokens = ConditionLexer.tokenize(
                "Passive.SummersEndTerritory_AdditionalTurn01 KaleidoOuroboros_scoreattack97_Evolve_1_a None Fire");

        assertEquals("Passive.SummersEndTerritory_AdditionalTurn01", tokens.get(0).lexeme());
        assertEquals(ConditionTokenType.IDENTIFIER, tokens.get(1).type());
        assertEquals("KaleidoOuroboros_scoreattack97_Evolve_1_a", tokens.get(1).lexeme());
        // None 始终是标识符，确保 IsZone(None) 可解析
        assertEquals(ConditionTokenType.IDENTIFIER, tokens.get(2).type());
        assertEquals("None", tokens.get(2).lexeme());
        assertEquals("Fire", tokens.get(3).lexeme());
    }

    @Test
    void classifiesBooleanKeywords() {
        List<ConditionToken> tokens = ConditionLexer.tokenize("true false True");

        assertEquals(ConditionTokenType.BOOLEAN, tokens.get(0).type());
        assertEquals(ConditionTokenType.BOOLEAN, tokens.get(1).type());
        // 大写 True 不是布尔关键字
        assertEquals(ConditionTokenType.IDENTIFIER, tokens.get(2).type());
    }

    @Test
    void tokenizesStringLiteralsWithEscapes() {
        List<ConditionToken> tokens = ConditionLexer.tokenize("\"a\\\"b\\n\\t\\\\\" 'x\\'y'");

        assertEquals(ConditionTokenType.STRING, tokens.get(0).type());
        assertEquals("a\"b\n\t\\", tokens.get(0).lexeme());
        assertEquals(ConditionTokenType.STRING, tokens.get(1).type());
        assertEquals("x'y", tokens.get(1).lexeme());
    }

    @Test
    void rejectsSinglePipeWithPosition() {
        ConditionParseException ex =
                assertThrows(ConditionParseException.class, () -> ConditionLexer.tokenize("IsFront() | IsDead()"));

        assertEquals(10, ex.position());
        assertEquals(1, ex.line());
        assertEquals(11, ex.column());
        assertTrue(ex.getMessage().contains("||"));
    }

    @Test
    void rejectsSingleAmpersand() {
        ConditionParseException ex =
                assertThrows(ConditionParseException.class, () -> ConditionLexer.tokenize("A & B"));

        assertEquals(2, ex.position());
        assertTrue(ex.getMessage().contains("&&"));
    }

    @Test
    void rejectsSingleEquals() {
        ConditionParseException ex =
                assertThrows(ConditionParseException.class, () -> ConditionLexer.tokenize("Sp()=1"));

        assertEquals(4, ex.position());
        assertTrue(ex.getMessage().contains("=="));
    }

    @Test
    void rejectsJapaneseTextWithExactPosition() {
        String source = "メインストーリー 第一章をクリア";

        ConditionParseException ex =
                assertThrows(ConditionParseException.class, () -> ConditionLexer.tokenize(source));

        assertEquals(0, ex.position());
        assertEquals(1, ex.line());
        assertEquals(1, ex.column());
    }

    @Test
    void rejectsUnknownAsciiSymbol() {
        ConditionParseException ex =
                assertThrows(ConditionParseException.class, () -> ConditionLexer.tokenize("Sp() # 1"));

        assertEquals(5, ex.position());
        assertEquals(6, ex.column());
    }

    @Test
    void rejectsNumberFollowedByLetterAfterDecimalPoint() {
        assertThrows(ConditionParseException.class, () -> ConditionLexer.tokenize("1.5a"));
        assertThrows(ConditionParseException.class, () -> ConditionLexer.tokenize("1.5.2"));
    }

    @Test
    void rejectsUnterminatedString() {
        ConditionParseException ex =
                assertThrows(ConditionParseException.class, () -> ConditionLexer.tokenize("\"abc"));

        assertEquals(0, ex.position());
        assertTrue(ex.getMessage().contains("未闭合"));
    }

    @Test
    void rejectsUnterminatedStringAfterTrailingBackslash() {
        assertThrows(ConditionParseException.class, () -> ConditionLexer.tokenize("\"abc\\"));
    }

    @Test
    void rejectsIllegalEscapeSequence() {
        ConditionParseException ex =
                assertThrows(ConditionParseException.class, () -> ConditionLexer.tokenize("\"a\\qb\""));

        assertEquals(3, ex.position());
        assertTrue(ex.getMessage().contains("转义"));
    }

    @Test
    void rejectsNullSource() {
        assertThrows(IllegalArgumentException.class, () -> new ConditionLexer(null));
    }

    @Test
    void tokenRejectsInvalidCoordinates() {
        assertThrows(IllegalArgumentException.class,
                () -> new ConditionToken(ConditionTokenType.EOF, "", -1, 1, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new ConditionToken(ConditionTokenType.EOF, "", 0, 0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> new ConditionToken(ConditionTokenType.EOF, "", 0, 1, 0));
        assertThrows(NullPointerException.class,
                () -> new ConditionToken(null, "", 0, 1, 1));
        assertThrows(NullPointerException.class,
                () -> new ConditionToken(ConditionTokenType.EOF, null, 0, 1, 1));
    }
}
