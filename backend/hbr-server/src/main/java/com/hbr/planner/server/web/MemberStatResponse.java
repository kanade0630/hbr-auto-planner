package com.hbr.planner.server.web;

import com.hbr.planner.core.stat.BiasStats;
import com.hbr.planner.core.stat.SixStats;
import com.hbr.planner.server.battle.AvailableSkillDto;
import java.util.List;

/** 单个成员的面板属性与可用技能响应。 */
public record MemberStatResponse(
        int index,
        String characterLabel,
        int styleId,
        SixStats finalStats,
        Double finalDp,
        Double finalHp,
        BiasStats biases,
        List<AvailableSkillDto> availableSkills) {
}
