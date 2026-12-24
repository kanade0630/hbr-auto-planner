package com.hbr.planner.dsl;

import java.util.Objects;

/**
 * 单条 DSL 静态审计问题。
 *
 * @param type         问题类型
 * @param functionName 相关函数名（与函数无关时为 {@code null}）
 * @param message      中文诊断消息
 */
public record DslValidationIssue(DslValidationIssueType type, String functionName, String message) {

    public DslValidationIssue {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(message, "message must not be null");
    }
}
