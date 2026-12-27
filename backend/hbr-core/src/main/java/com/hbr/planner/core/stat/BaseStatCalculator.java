package com.hbr.planner.core.stat;

import java.util.Objects;

/**
 * 六维白值派生偏向值计算器。
 */
public final class BaseStatCalculator {

    private BaseStatCalculator() {
    }

    /**
     * 根据六维白值计算六个加权偏向值。
     *
     * @param stats 六维白值，不能为空
     * @return 六个加权偏向值
     * @throws NullPointerException 当 {@code stats} 为 {@code null} 时抛出
     */
    public static BiasStats calculateBiases(SixStats stats) {
        Objects.requireNonNull(stats, "stats");
        return new BiasStats(
                (2.0 * stats.str() + stats.dex()) / 3.0,
                (2.0 * stats.dex() + stats.str()) / 3.0,
                (2.0 * stats.intel() + stats.luck()) / 3.0,
                (2.0 * stats.luck() + stats.intel()) / 3.0,
                (2.0 * stats.vit() + stats.spr()) / 3.0,
                (2.0 * stats.spr() + stats.vit()) / 3.0);
    }
}
