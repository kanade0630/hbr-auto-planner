package com.hbr.planner.server.web;

import com.hbr.planner.core.prob.DamageRiskSummary;
import com.hbr.planner.core.prob.FloatDistribution;

/** 浮动风险结果。 */
public record FloatRiskReport(
        DamageRiskSummary risk,
        FloatDistribution distribution) {
}
