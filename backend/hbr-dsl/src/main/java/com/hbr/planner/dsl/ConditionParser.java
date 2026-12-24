package com.hbr.planner.dsl;

import java.util.ArrayList;
import java.util.List;

/**
 * 手写递归下降语法分析器：把条件 DSL 源码解析为 {@link ConditionExpr} 语法树。
 *
 * <p>运算符优先级从低到高依次为：{@code ||}、{@code &&}、比较、加减、乘除、一元 {@code !} / {@code -}、
 * 基础表达式。比较运算符为非结合，避免误接受 {@code 1 < 2 < 3}。
 */
public final class ConditionParser {

    /** 默认注册表，用于判定是否为高阶谓词函数。 */
    private static final DslFunctionRegistry REGISTRY = DslFunctionRegistry.defaultRegistry();

    /** 当前解析任务的词法单元序列（每次 {@link #parseExpression(String)} 重新赋值）。 */
    private List<ConditionToken> tokens;

    private int cursor;

    /**
     * 便捷静态入口。
     *
     * @param source 条件 DSL 源码
     * @return 解析后的语法树
     */
    public static ConditionExpr parse(String source) {
        return new ConditionParser().parseExpression(source);
    }

    /**
     * 解析一条条件表达式。
     *
     * @param source 条件 DSL 源码
     * @return 解析后的语法树
     * @throws ConditionParseException 源码为 null 或存在词法 / 语法错误
     */
    public ConditionExpr parseExpression(String source) {
        if (source == null) {
            throw new ConditionParseException("表达式不能为 null", 0, 1, 1);
        }
        String trimmed = source.trim();
        if (trimmed.isEmpty() || "None".equals(trimmed)) {
            // 空条件与 None 条件一律视为恒真
            return new ConditionExpr.Literal(true);
        }
        this.tokens = ConditionLexer.tokenize(source);
        this.cursor = 0;
        ConditionExpr expr = parseOr();
        ConditionToken remaining = current();
        if (remaining.type() != ConditionTokenType.EOF) {
            throw error("多余的内容 '" + remaining.lexeme() + "'", remaining);
        }
        return expr;
    }

    /**
     * 解析逻辑或，左结合。
     */
    private ConditionExpr parseOr() {
        ConditionExpr left = parseAnd();
        while (match(ConditionTokenType.OR)) {
            ConditionExpr right = parseAnd();
            left = new ConditionExpr.Or(left, right);
        }
        return left;
    }

    /**
     * 解析逻辑与，左结合。
     */
    private ConditionExpr parseAnd() {
        ConditionExpr left = parseComparison();
        while (match(ConditionTokenType.AND)) {
            ConditionExpr right = parseComparison();
            left = new ConditionExpr.And(left, right);
        }
        return left;
    }

    /**
     * 解析比较表达式，非结合：最多允许一次比较运算符。
     */
    private ConditionExpr parseComparison() {
        ConditionExpr left = parseAdditive();
        ConditionExpr.ComparisonOperator operator = comparisonOperator(current().type());
        if (operator == null) {
            return left;
        }
        ConditionToken operatorToken = current();
        advance();
        ConditionExpr right = parseAdditive();
        if (comparisonOperator(current().type()) != null) {
            throw error("比较运算符不可结合", operatorToken);
        }
        return new ConditionExpr.Comparison(operator, left, right);
    }

    /**
     * 解析加减，左结合。
     */
    private ConditionExpr parseAdditive() {
        ConditionExpr left = parseMultiplicative();
        while (true) {
            if (match(ConditionTokenType.PLUS)) {
                left = new ConditionExpr.BinaryArithmetic(
                        ConditionExpr.ArithmeticOperator.ADD, left, parseMultiplicative());
            } else if (match(ConditionTokenType.MINUS)) {
                left = new ConditionExpr.BinaryArithmetic(
                        ConditionExpr.ArithmeticOperator.SUB, left, parseMultiplicative());
            } else {
                return left;
            }
        }
    }

    /**
     * 解析乘除，左结合。
     */
    private ConditionExpr parseMultiplicative() {
        ConditionExpr left = parseUnary();
        while (true) {
            if (match(ConditionTokenType.STAR)) {
                left = new ConditionExpr.BinaryArithmetic(
                        ConditionExpr.ArithmeticOperator.MUL, left, parseUnary());
            } else if (match(ConditionTokenType.SLASH)) {
                left = new ConditionExpr.BinaryArithmetic(
                        ConditionExpr.ArithmeticOperator.DIV, left, parseUnary());
            } else {
                return left;
            }
        }
    }

    /**
     * 解析一元 {@code !} 与 {@code -}，右结合。
     */
    private ConditionExpr parseUnary() {
        if (match(ConditionTokenType.NOT)) {
            return new ConditionExpr.Not(parseUnary());
        }
        if (match(ConditionTokenType.MINUS)) {
            return new ConditionExpr.UnaryMinus(parseUnary());
        }
        return parsePrimary();
    }

    /**
     * 解析基础表达式：括号、字面量、函数调用与裸标识符。
     */
    private ConditionExpr parsePrimary() {
        ConditionToken token = current();
        switch (token.type()) {
            case LPAREN -> {
                advance();
                ConditionExpr inner = parseOr();
                expect(ConditionTokenType.RPAREN, "缺少右括号 ')'");
                return inner;
            }
            case BOOLEAN -> {
                advance();
                return new ConditionExpr.Literal(Boolean.parseBoolean(token.lexeme()));
            }
            case NUMBER -> {
                advance();
                return new ConditionExpr.NumberLiteral(parseNumber(token));
            }
            case STRING -> {
                advance();
                return new ConditionExpr.StringLiteral(token.lexeme());
            }
            case IDENTIFIER -> {
                advance();
                if (current().type() == ConditionTokenType.LPAREN) {
                    return parseFunctionCall(token);
                }
                return new ConditionExpr.Identifier(token.lexeme());
            }
            default -> throw error("意外的词法单元 '" + token.lexeme() + "'", token);
        }
    }

    /**
     * 解析函数调用实参列表并选择对应的 AST 节点。
     */
    private ConditionExpr parseFunctionCall(ConditionToken nameToken) {
        expect(ConditionTokenType.LPAREN, "缺少左括号 '('");
        List<ConditionExpr> arguments = new ArrayList<>();
        if (current().type() != ConditionTokenType.RPAREN) {
            arguments.add(parseOr());
            while (match(ConditionTokenType.COMMA)) {
                arguments.add(parseOr());
            }
        }
        expect(ConditionTokenType.RPAREN, "缺少右括号 ')'");

        String name = nameToken.lexeme();
        boolean predicate = REGISTRY.isPredicateFunction(name);
        if (arguments.isEmpty()) {
            // 谓词函数即使无实参也保留表达式节点，便于审计器报告参数缺失
            return predicate
                    ? new ConditionExpr.PredicateFunctionCall(name, arguments)
                    : new ConditionExpr.FunctionCall(name, List.of());
        }
        List<String> scalars = predicate ? null : toScalarStringsOrNull(arguments);
        if (scalars != null) {
            // 全部实参均为标识符或数值字面量时，退化为向后兼容的标量调用
            return new ConditionExpr.FunctionCall(name, scalars);
        }
        return new ConditionExpr.PredicateFunctionCall(name, arguments);
    }

    /**
     * 若全部实参均为标识符或数值字面量则转换为标量字符串列表，否则返回 {@code null}。
     */
    private static List<String> toScalarStringsOrNull(List<ConditionExpr> arguments) {
        List<String> scalars = new ArrayList<>(arguments.size());
        for (ConditionExpr argument : arguments) {
            if (argument instanceof ConditionExpr.Identifier identifier) {
                scalars.add(identifier.name());
            } else if (argument instanceof ConditionExpr.NumberLiteral number) {
                scalars.add(formatScalarNumber(number.value()));
            } else {
                return null;
            }
        }
        return scalars;
    }

    /**
     * 整数按不带小数点的形式输出，浮点数按 {@link Double#toString(double)} 输出。
     */
    static String formatScalarNumber(double value) {
        if (value == Math.rint(value) && Math.abs(value) < 1.0e18) {
            return Long.toString((long) value);
        }
        return Double.toString(value);
    }

    /**
     * 解析数字字面量；溢出为无穷大时给出带位置的诊断。
     */
    private static double parseNumber(ConditionToken token) {
        double value = Double.parseDouble(token.lexeme());
        if (Double.isInfinite(value)) {
            throw new ConditionParseException("数字字面量超出 double 取值范围 '" + token.lexeme() + "'",
                    token.position(), token.line(), token.column());
        }
        return value;
    }

    /**
     * 把词法单元类型映射为比较运算符，非比较运算符返回 {@code null}。
     */
    private static ConditionExpr.ComparisonOperator comparisonOperator(ConditionTokenType type) {
        return switch (type) {
            case EQ -> ConditionExpr.ComparisonOperator.EQ;
            case NE -> ConditionExpr.ComparisonOperator.NE;
            case LT -> ConditionExpr.ComparisonOperator.LT;
            case LE -> ConditionExpr.ComparisonOperator.LE;
            case GT -> ConditionExpr.ComparisonOperator.GT;
            case GE -> ConditionExpr.ComparisonOperator.GE;
            case LPAREN, RPAREN, COMMA, OR, AND, NOT, PLUS, MINUS, STAR, SLASH,
                    NUMBER, STRING, BOOLEAN, IDENTIFIER, EOF -> null;
        };
    }

    /**
     * 当前词法单元。
     */
    private ConditionToken current() {
        return tokens.get(cursor);
    }

    /**
     * 前进一个词法单元。
     */
    private void advance() {
        if (cursor < tokens.size() - 1) {
            cursor++;
        }
    }

    /**
     * 若当前词法单元类型匹配则消费并返回 {@code true}。
     */
    private boolean match(ConditionTokenType type) {
        if (current().type() != type) {
            return false;
        }
        advance();
        return true;
    }

    /**
     * 断言当前词法单元类型并消费，否则抛解析异常。
     */
    private void expect(ConditionTokenType type, String message) {
        ConditionToken token = current();
        if (token.type() != type) {
            throw error(message + "，实际为 '" + token.lexeme() + "'", token);
        }
        advance();
    }

    /**
     * 构造带位置信息的解析异常。
     */
    private static ConditionParseException error(String message, ConditionToken token) {
        return new ConditionParseException(message, token.position(), token.line(), token.column());
    }
}
