package com.hbr.planner.server.web;

/** 评分选项。 */
public record ScoreEstimateOptions(
        Integer difficulty,
        Integer targets,
        Double bonusDmg,
        Double damageCoeff,
        Double modifier,
        Boolean hasShield) {
}
