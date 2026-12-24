package com.hbr.planner.model.ir;

import java.util.Map;
import java.util.Optional;

/**
 * 技能消耗类型协议枚举。
 *
 * <p>常量与原始协议字符串一一对应，通过 {@link #rawValue()} 暴露原始值，
 * 通过 {@link #fromRaw(String)} 提供 O(1) 的反查能力。
 */
public enum ConsumeType {

    /** 消耗 SP。 */
    SP("Sp"),
    /** 消耗 Token。 */
    TOKEN("Token"),
    /** 消耗 EP。 */
    EP("Ep");

    private static final Map<String, ConsumeType> BY_RAW =
            IrCollections.indexByRaw(values(), ConsumeType::rawValue);

    private final String rawValue;

    ConsumeType(String rawValue) {
        this.rawValue = rawValue;
    }

    /**
     * 返回该常量的原始协议值。
     *
     * @return 原始协议值
     */
    public String rawValue() {
        return rawValue;
    }

    /**
     * 按原始协议值解析枚举常量。
     *
     * @param raw 原始协议值，允许为 {@code null}
     * @return 精确匹配的枚举常量；未匹配时返回 {@link Optional#empty()}
     */
    public static Optional<ConsumeType> fromRaw(String raw) {
        return IrCollections.findByRaw(BY_RAW, raw);
    }
}
