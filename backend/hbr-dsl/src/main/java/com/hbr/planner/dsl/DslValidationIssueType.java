package com.hbr.planner.dsl;

/**
 * DSL 静态审计问题类型。
 */
public enum DslValidationIssueType {
    /** 调用了未登记的函数。 */
    UNKNOWN_FUNCTION,
    /** 实参个数不在允许范围内。 */
    INVALID_ARITY,
    /** 实参类型与形参类型不匹配。 */
    INVALID_ARGUMENT_TYPE,
    /** 出现了无法求值的裸标识符或字符串字面量。 */
    UNSUPPORTED_EXPRESSION
}
