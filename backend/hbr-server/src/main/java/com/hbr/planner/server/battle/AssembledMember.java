package com.hbr.planner.server.battle;

import com.hbr.planner.core.stat.BaseStatResult;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.simulator.PartyMember;
import java.util.List;

/** 完成白值、技能和装备装配的成员。 */
public record AssembledMember(
        PartyMember member,
        BaseStatResult statResult,
        List<AvailableSkillDto> availableSkills,
        List<CompiledSkill> resolvedSkills) {
}
