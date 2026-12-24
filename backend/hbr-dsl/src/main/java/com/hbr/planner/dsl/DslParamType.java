package com.hbr.planner.dsl;

import java.util.regex.Pattern;

/**
 * DSL 函数形参类型。
 */
public enum DslParamType {
    /** 高阶谓词实参，例如 {@code CountBC(...)} 内部条件。 */
    PREDICATE,
    /** 标识符实参，例如 {@code IsCharacter(CReaper)}。 */
    IDENTIFIER,
    /** 整数实参，例如 {@code SpecialStatusCountByType(24)}。 */
    INT,
    /** 数值实参。 */
    NUMBER,
    /** 字符串字面量实参。 */
    STRING;

    /** 纯整数标量字符串。 */
    private static final Pattern INT_PATTERN = Pattern.compile("^-?\\d+$");

    /** 标识符标量字符串：仅含字母、数字、下划线与点，且至少含一个字母或下划线。 */
    private static final Pattern IDENTIFIER_PATTERN =
            Pattern.compile("^[A-Za-z0-9_.]*[A-Za-z_][A-Za-z0-9_.]*$");

    /**
     * 判断标量字符串实参是否符合该形参类型。
     *
     * @param argument 标量实参
     * @return 符合返回 {@code true}
     */
    public boolean matchesScalar(String argument) {
        if (argument == null) {
            return false;
        }
        return switch (this) {
            case INT -> INT_PATTERN.matcher(argument).matches();
            case NUMBER -> isFiniteNumber(argument);
            case IDENTIFIER -> IDENTIFIER_PATTERN.matcher(argument).matches();
            case STRING -> true;
            case PREDICATE -> false;
        };
    }

    /**
     * 判断字符串是否可解析为有限 double。
     */
    private static boolean isFiniteNumber(String value) {
        try {
            double parsed = Double.parseDouble(value);
            return !Double.isNaN(parsed) && !Double.isInfinite(parsed);
        } catch (NumberFormatException ex) {
            return false;
        }
    }
}
