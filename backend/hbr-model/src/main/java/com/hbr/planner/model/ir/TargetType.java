package com.hbr.planner.model.ir;

import java.util.Map;
import java.util.Optional;

/**
 * 效果目标类型协议枚举。
 *
 * <p>常量与原始协议字符串一一对应，通过 {@link #rawValue()} 暴露原始值，
 * 通过 {@link #fromRaw(String)} 提供 O(1) 的反查能力。
 */
public enum TargetType {

    /** 自身。 */
    SELF("Self"),
    /** 全体。 */
    ALL("All"),
    /** 单体。 */
    SINGLE("Single"),
    /** 我方全体。 */
    ALLY_ALL("AllyAll"),
    /** 我方前排。 */
    ALLY_FRONT("AllyFront"),
    /** 我方单体。 */
    ALLY_SINGLE("AllySingle"),
    /** 无目标。 */
    NONE("None"),
    /** DP 最低者。 */
    MINIMUM_DP("MinimumDp"),
    /** DP 最高者。 */
    MAXIMUM_DP("MaximumDp"),
    /** 场地。 */
    FIELD("Field"),
    /** 我方全体（不含自身）。 */
    ALLY_ALL_WITHOUT_SELF("AllyAllWithoutSelf"),
    /** 我方后排。 */
    ALLY_SUB("AllySub"),
    /** 我方单体（不含自身）。 */
    ALLY_SINGLE_WITHOUT_SELF("AllySingleWithoutSelf"),
    /** 我方前排（不含自身）。 */
    ALLY_FRONT_WITHOUT_SELF("AllyFrontWithoutSelf"),
    /** 前排与后排同时。 */
    BOTH_FRONT_AND_SUB("BothFrontAndSub");

    private static final Map<String, TargetType> BY_RAW =
            IrCollections.indexByRaw(values(), TargetType::rawValue);

    private final String rawValue;

    TargetType(String rawValue) {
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
    public static Optional<TargetType> fromRaw(String raw) {
        return IrCollections.findByRaw(BY_RAW, raw);
    }
}
