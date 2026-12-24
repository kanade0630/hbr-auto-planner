package com.hbr.planner.dsl;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * DSL 静态审计报告。
 *
 * @param referencedFunctions 语法树中引用到的全部函数名（不可变有序集合）
 * @param unknownFunctions    未登记的函数名（不可变有序集合）
 * @param issues              全部审计问题（不可变）
 */
public record DslValidationReport(
        Set<String> referencedFunctions, Set<String> unknownFunctions, List<DslValidationIssue> issues) {

    public DslValidationReport {
        referencedFunctions = immutableOrdered(referencedFunctions);
        unknownFunctions = immutableOrdered(unknownFunctions);
        issues = issues == null ? List.of() : List.copyOf(issues);
    }

    /**
     * 当且仅当不存在任何审计问题时返回 {@code true}。
     */
    public boolean isValid() {
        return issues.isEmpty();
    }

    /**
     * 是否存在未知函数（即门禁关注的 unknown DSL symbol）。
     */
    public boolean hasUnknownFunction() {
        return !unknownFunctions.isEmpty();
    }

    /**
     * 复制为不可变且保持插入顺序的集合。
     */
    private static Set<String> immutableOrdered(Set<String> source) {
        if (source == null || source.isEmpty()) {
            return Set.of();
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(source));
    }
}
