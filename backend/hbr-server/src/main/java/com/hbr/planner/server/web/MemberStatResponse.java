package com.hbr.planner.server.web;

import com.hbr.planner.core.stat.BiasStats;
import com.hbr.planner.core.stat.SixStats;
import com.hbr.planner.server.battle.AvailableSkillDto;
import java.util.List;

/** 单个成员的白值计算响应。 */
public record MemberStatResponse(
        int index,
        String characterLabel,
        int styleId,
        SixStats computedStats,
        SixStats finalStats,
        double computedDp,
        double computedHp,
        double finalDp,
        double finalHp,
        BiasStats biases,
        List<AvailableSkillDto> availableSkills) {
}
