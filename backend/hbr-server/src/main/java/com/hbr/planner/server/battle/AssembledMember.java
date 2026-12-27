package com.hbr.planner.server.battle;

import com.hbr.planner.core.stat.BiasStats;
import com.hbr.planner.core.stat.SixStats;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.simulator.PartyMember;
import java.util.List;

/** 完成面板属性、技能和装备装配的成员。 */
public record AssembledMember(
        PartyMember member,
        SixStats finalStats,
        Double finalDp,
        Double finalHp,
        BiasStats biases,
        List<AvailableSkillDto> availableSkills,
        List<CompiledSkill> resolvedSkills) {
}
