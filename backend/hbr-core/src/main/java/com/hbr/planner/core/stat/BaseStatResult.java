package com.hbr.planner.core.stat;

/**
 * Result of the white-value calculator.
 *
 * @param computedStats     pre-override additive totals
 * @param finalStats        post-override six stats
 * @param computedResources pre-override DP / HP totals
 * @param finalResources    post-override DP / HP
 * @param biasStats         biases derived from {@code finalStats}
 */
public record BaseStatResult(SixStats computedStats, SixStats finalStats, ResourceStats computedResources,
        ResourceStats finalResources, BiasStats biasStats) {
}
