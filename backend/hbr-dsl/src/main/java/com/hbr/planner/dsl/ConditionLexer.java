package com.hbr.planner.dsl;

import java.util.ArrayList;
import java.util.List;

/**
 * 手写词法分析器：把条件 DSL 源码切分为 {@link ConditionToken} 序列。
 *
 * <p>零第三方依赖，精确维护 0 基字符偏移与 1 基行列号；遇到非法符号立即抛
 * {@link ConditionParseException}。单个实例仅支持一次 {@link #tokenize()} 调用。
 */
public final class ConditionLexer {

    private final String source;

    private int index;

    private int line = 1;

    private int column = 1;

    public ConditionLexer(String source) {
        if (source == null) {
            throw new IllegalArgumentException("source must not be null");
        }
        this.source = source;
    }

    /**
     * 便捷静态入口：直接对源码做词法分析。
     */
    public static List<ConditionToken> tokenize(String source) {
        return new ConditionLexer(source).tokenize();
    }

    /**
     * 扫描全部词法单元，末尾追加 {@link ConditionTokenType#EOF}。
     */
    public List<ConditionToken> tokenize() {
        List<ConditionToken> tokens = new ArrayList<>();
        while (true) {
            skipWhitespace();
            if (index >= source.length()) {
                tokens.add(new ConditionToken(ConditionTokenType.EOF, "", index, line, column));
                return tokens;
            }
            tokens.add(readToken());
        }
    }

    /**
     * 读取一个词法单元。
     */
    private ConditionToken readToken() {
        int startPosition = index;
        int startLine = line;
        int startColumn = column;
        char current = peek(0);

        if (current == '(') {
            advance();
            return token(ConditionTokenType.LPAREN, "(", startPosition, startLine, startColumn);
        }
        if (current == ')') {
            advance();
            return token(ConditionTokenType.RPAREN, ")", startPosition, startLine, startColumn);
        }
        if (current == ',') {
            advance();
            return token(ConditionTokenType.COMMA, ",", startPosition, startLine, startColumn);
        }
        if (current == '|') {
            advance();
            if (peek(0) == '|') {
                advance();
                return token(ConditionTokenType.OR, "||", startPosition, startLine, startColumn);
            }
            throw error("非法的单竖线 '|'，逻辑或应写作 '||'", startPosition, startLine, startColumn);
        }
        if (current == '&') {
            advance();
            if (peek(0) == '&') {
                advance();
                return token(ConditionTokenType.AND, "&&", startPosition, startLine, startColumn);
            }
            throw error("非法的单与号 '&'，逻辑与应写作 '&&'", startPosition, startLine, startColumn);
        }
        if (current == '=') {
            advance();
            if (peek(0) == '=') {
                advance();
                return token(ConditionTokenType.EQ, "==", startPosition, startLine, startColumn);
            }
            throw error("非法的单等号 '='，等值比较应写作 '=='", startPosition, startLine, startColumn);
        }
        if (current == '!') {
            advance();
            if (peek(0) == '=') {
                advance();
                return token(ConditionTokenType.NE, "!=", startPosition, startLine, startColumn);
            }
            return token(ConditionTokenType.NOT, "!", startPosition, startLine, startColumn);
        }
        if (current == '<') {
            advance();
            if (peek(0) == '=') {
                advance();
                return token(ConditionTokenType.LE, "<=", startPosition, startLine, startColumn);
            }
            return token(ConditionTokenType.LT, "<", startPosition, startLine, startColumn);
        }
        if (current == '>') {
            advance();
            if (peek(0) == '=') {
                advance();
                return token(ConditionTokenType.GE, ">=", startPosition, startLine, startColumn);
            }
            return token(ConditionTokenType.GT, ">", startPosition, startLine, startColumn);
        }
        if (current == '+') {
            advance();
            return token(ConditionTokenType.PLUS, "+", startPosition, startLine, startColumn);
        }
        if (current == '-') {
            advance();
            return token(ConditionTokenType.MINUS, "-", startPosition, startLine, startColumn);
        }
        if (current == '*') {
            advance();
            return token(ConditionTokenType.STAR, "*", startPosition, startLine, startColumn);
        }
        if (current == '/') {
            advance();
            return token(ConditionTokenType.SLASH, "/", startPosition, startLine, startColumn);
        }
        if (isDigit(current)) {
            return readNumberOrDigitIdentifier(startPosition, startLine, startColumn);
        }
        if (isIdentifierStart(current)) {
            return readIdentifier(startPosition, startLine, startColumn);
        }
        if (current == '"' || current == '\'') {
            return readString(current, startPosition, startLine, startColumn);
        }
        throw error("非法字符 '" + current + "'", startPosition, startLine, startColumn);
    }

    /**
     * 消歧数字与数字开头的标识符：{@code 146} 是数字，{@code 31A} 是标识符。
     */
    private ConditionToken readNumberOrDigitIdentifier(int startPosition, int startLine, int startColumn) {
        int start = index;
        while (isDigit(peek(0))) {
            advance();
        }
        if (peek(0) == '.' && isDigit(peek(1))) {
            // 小数：消费小数点与后续数字
            advance();
            while (isDigit(peek(0))) {
                advance();
            }
            char trailing = peek(0);
            if (trailing == '.' || isIdentifierStart(trailing)) {
                throw error("非法的数字字面量 '" + source.substring(start, index + 1) + "'", index, line, column);
            }
            return token(ConditionTokenType.NUMBER, source.substring(start, index),
                    startPosition, startLine, startColumn);
        }
        if (isIdentifierStart(peek(0))) {
            // 数字开头的标识符，例如部队编号 31A
            while (isIdentifierPart(peek(0))) {
                advance();
            }
            return token(ConditionTokenType.IDENTIFIER, source.substring(start, index),
                    startPosition, startLine, startColumn);
        }
        return token(ConditionTokenType.NUMBER, source.substring(start, index), startPosition, startLine, startColumn);
    }

    /**
     * 读取普通标识符；{@code true} / {@code false} 归类为布尔字面量。
     */
    private ConditionToken readIdentifier(int startPosition, int startLine, int startColumn) {
        int start = index;
        while (isIdentifierPart(peek(0))) {
            advance();
        }
        String lexeme = source.substring(start, index);
        ConditionTokenType type = ("true".equals(lexeme) || "false".equals(lexeme))
                ? ConditionTokenType.BOOLEAN
                : ConditionTokenType.IDENTIFIER;
        return token(type, lexeme, startPosition, startLine, startColumn);
    }

    /**
     * 读取字符串字面量，支持 {@code \"}、{@code \'}、{@code \\}、{@code \n}、{@code \t} 转义。
     */
    private ConditionToken readString(char quote, int startPosition, int startLine, int startColumn) {
        advance();
        StringBuilder value = new StringBuilder();
        while (true) {
            if (index >= source.length()) {
                throw error("字符串字面量未闭合", startPosition, startLine, startColumn);
            }
            char current = peek(0);
            if (current == quote) {
                advance();
                return token(ConditionTokenType.STRING, value.toString(), startPosition, startLine, startColumn);
            }
            if (current != '\\') {
                advance();
                value.append(current);
                continue;
            }
            advance();
            if (index >= source.length()) {
                throw error("字符串字面量未闭合", startPosition, startLine, startColumn);
            }
            char escaped = peek(0);
            switch (escaped) {
                case '"' -> {
                    advance();
                    value.append('"');
                }
                case '\'' -> {
                    advance();
                    value.append('\'');
                }
                case '\\' -> {
                    advance();
                    value.append('\\');
                }
                case 'n' -> {
                    advance();
                    value.append('\n');
                }
                case 't' -> {
                    advance();
                    value.append('\t');
                }
                default -> throw error("非法的转义序列 '\\" + escaped + "'", index, line, column);
            }
        }
    }

    /**
     * 跳过空白字符。
     */
    private void skipWhitespace() {
        while (index < source.length() && Character.isWhitespace(peek(0))) {
            advance();
        }
    }

    /**
     * 构造词法单元。
     */
    private static ConditionToken token(
            ConditionTokenType type, String lexeme, int position, int line, int column) {
        return new ConditionToken(type, lexeme, position, line, column);
    }

    /**
     * 构造带当前位置信息的词法异常。
     */
    private static ConditionParseException error(String message, int position, int line, int column) {
        return new ConditionParseException(message, position, line, column);
    }

    /**
     * 读取相对当前偏移的字符，越界时返回 {@code '\0'}。
     */
    private char peek(int offset) {
        int target = index + offset;
        return target < source.length() ? source.charAt(target) : '\0';
    }

    /**
     * 前进一个字符并维护行列号。
     */
    private void advance() {
        char current = source.charAt(index);
        index++;
        if (current == '\n') {
            line++;
            column = 1;
        } else {
            column++;
        }
    }

    private static boolean isDigit(char value) {
        return value >= '0' && value <= '9';
    }

    private static boolean isIdentifierStart(char value) {
        return (value >= 'a' && value <= 'z') || (value >= 'A' && value <= 'Z') || value == '_';
    }

    private static boolean isIdentifierPart(char value) {
        return isDigit(value) || isIdentifierStart(value) || value == '.';
    }
}
