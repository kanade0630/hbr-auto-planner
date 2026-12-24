package com.hbr.planner.dsl;

import java.util.List;

/**
 * 单个 DSL 内置函数的签名描述。
 *
 * @param name       函数名
 * @param minArgs    最少实参个数
 * @param maxArgs    最多实参个数
 * @param paramTypes 形参类型列表（不可变）
 * @param returnType 返回类型
 */
public record DslFunctionSpec(
        String name,
        int minArgs,
        int maxArgs,
        List<DslParamType> paramTypes,
        DslReturnType returnType) {

    public DslFunctionSpec {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("name must not be null or blank");
        }
        if (minArgs < 0 || maxArgs < minArgs) {
            throw new IllegalArgumentException("invalid arity: " + minArgs + ".." + maxArgs);
        }
        if (paramTypes == null) {
            throw new IllegalArgumentException("paramTypes must not be null");
        }
        paramTypes = List.copyOf(paramTypes);
        if (returnType == null) {
            throw new IllegalArgumentException("returnType must not be null");
        }
    }

    /**
     * 是否接受高阶谓词实参。
     */
    public boolean acceptsPredicate() {
        return paramTypes.contains(DslParamType.PREDICATE);
    }
}
