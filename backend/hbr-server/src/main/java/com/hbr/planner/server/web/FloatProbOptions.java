package com.hbr.planner.server.web;

/** 浮动概率选项。 */
public record FloatProbOptions(
        double[] bodyWeights,
        Integer hitCount,
        Integer superChain,
        Integer bigChain,
        Integer midChain,
        Integer smallChain,
        Double targetDamage,
        Integer samples) {
}
