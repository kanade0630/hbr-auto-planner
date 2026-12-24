package com.hbr.planner.model.ir;

import java.util.Map;
import java.util.Optional;

/**
 * 命中阶段协议枚举。
 *
 * <p>常量与原始协议字符串一一对应，通过 {@link #rawValue()} 暴露原始值，
 * 通过 {@link #fromRaw(String)} 提供 O(1) 的反查能力。
 */
public enum HitPhase {

    /** 技能本体之前结算。 */
    BEFORE("Before"),
    /** 技能本体阶段结算。 */
    MAIN("Main"),
    /** 技能本体之后结算。 */
    AFTER("After");

    private static final Map<String, HitPhase> BY_RAW =
            IrCollections.indexByRaw(values(), HitPhase::rawValue);

    private final String rawValue;

    HitPhase(String rawValue) {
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
    public static Optional<HitPhase> fromRaw(String raw) {
        return IrCollections.findByRaw(BY_RAW, raw);
    }
}
