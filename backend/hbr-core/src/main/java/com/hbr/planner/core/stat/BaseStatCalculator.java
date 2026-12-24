package com.hbr.planner.core.stat;

import java.util.Objects;

/**
 * Pure white-value (白值) and derived bias calculator.
 *
 * <p>Implements the additive composition of {@code 伤害计算逻辑.md} Section 4 and
 * {@code 受击伤害计算逻辑.md} Section 4.1.
 */
public final class BaseStatCalculator {

    private BaseStatCalculator() {
    }

    /**
     * Computes the additive totals, applies the front-end overrides and derives the biases.
     *
     * @throws IllegalArgumentException if {@code input} is {@code null}
     */
    public static BaseStatResult calculate(BaseStatInput input) {
        if (input == null) {
            throw new IllegalArgumentException("input must not be null");
        }
        SixStats computedStats = SixStats.sum(input.characterBase(), input.styleGrowth(), input.limitBreakBonus(),
                input.abilityTreeBonus(), input.reinforcementBonus(), input.reincarnationBonus(),
                input.equipmentBonuses().totalSixStats());
        ResourceStats computedResources = input.baseResources().plus(input.equipmentBonuses().totalResources());
        SixStats finalStats = applyOverrides(computedStats, input.overrides());
        ResourceStats finalResources = applyResourceOverrides(computedResources, input.overrides());
        return new BaseStatResult(computedStats, finalStats, computedResources, finalResources,
                calculateBiases(finalStats));
    }

    /**
     * Derives the six weighted biases of a stat block.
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

    /**
     * Replaces every non-null overridden six-stat component.
     */
    public static SixStats applyOverrides(SixStats base, StatOverrides overrides) {
        Objects.requireNonNull(base, "base");
        StatOverrides effective = overrides == null ? StatOverrides.NONE : overrides;
        return new SixStats(
                effective.str() != null ? effective.str() : base.str(),
                effective.dex() != null ? effective.dex() : base.dex(),
                effective.vit() != null ? effective.vit() : base.vit(),
                effective.spr() != null ? effective.spr() : base.spr(),
                effective.intel() != null ? effective.intel() : base.intel(),
                effective.luck() != null ? effective.luck() : base.luck());
    }

    /**
     * Replaces every non-null overridden DP / HP component.
     */
    public static ResourceStats applyResourceOverrides(ResourceStats base, StatOverrides overrides) {
        Objects.requireNonNull(base, "base");
        StatOverrides effective = overrides == null ? StatOverrides.NONE : overrides;
        return new ResourceStats(
                effective.dp() != null ? effective.dp() : base.dp(),
                effective.hp() != null ? effective.hp() : base.hp());
    }
}
