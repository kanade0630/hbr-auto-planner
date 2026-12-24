package com.hbr.planner.dsl;

/**
 * 条件 DSL 的词法单元类型。
 */
public enum ConditionTokenType {
    /** 左括号 {@code (} */
    LPAREN,
    /** 右括号 {@code )} */
    RPAREN,
    /** 逗号 {@code ,} */
    COMMA,
    /** 逻辑或 {@code ||} */
    OR,
    /** 逻辑与 {@code &&} */
    AND,
    /** 逻辑非 {@code !} */
    NOT,
    /** 等于 {@code ==} */
    EQ,
    /** 不等于 {@code !=} */
    NE,
    /** 小于 {@code <} */
    LT,
    /** 小于等于 {@code <=} */
    LE,
    /** 大于 {@code >} */
    GT,
    /** 大于等于 {@code >=} */
    GE,
    /** 加号 {@code +} */
    PLUS,
    /** 减号 {@code -} */
    MINUS,
    /** 乘号 {@code *} */
    STAR,
    /** 除号 {@code /} */
    SLASH,
    /** 数字字面量 */
    NUMBER,
    /** 字符串字面量（词素为转义后的内容） */
    STRING,
    /** 布尔字面量 {@code true} / {@code false} */
    BOOLEAN,
    /** 标识符 */
    IDENTIFIER,
    /** 输入结束 */
    EOF
}
