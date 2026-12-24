package com.hbr.planner.dsl;

import java.util.Objects;

/**
 * 条件 DSL 的不可变词法单元。
 *
 * @param type     词法单元类型
 * @param lexeme   原始词素（字符串字面量已去除引号并完成转义）
 * @param position 0 基字符偏移
 * @param line     1 基行号
 * @param column   1 基列号
 */
public record ConditionToken(ConditionTokenType type, String lexeme, int position, int line, int column) {

    public ConditionToken {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(lexeme, "lexeme must not be null");
        if (position < 0) {
            throw new IllegalArgumentException("position must not be negative");
        }
        if (line < 1) {
            throw new IllegalArgumentException("line must be positive");
        }
        if (column < 1) {
            throw new IllegalArgumentException("column must be positive");
        }
    }
}
