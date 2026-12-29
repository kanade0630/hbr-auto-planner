package com.hbr.planner.server.battle;

import com.hbr.planner.core.stat.BiasStats;
import com.hbr.planner.core.stat.SixStats;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.server.web.CatalogLatentAbilityDto;
import com.hbr.planner.server.web.CatalogPassiveOptionDto;
import com.hbr.planner.server.web.CatalogRoleAbilityDto;
import com.hbr.planner.simulator.PartyMember;
import java.util.List;

/** 完成面板属性、技能、装备与 V2-P0 元数据装配的成员。 */
public record AssembledMember(
        PartyMember member,
        SixStats finalStats,
        Double finalDp,
        Double finalHp,
        BiasStats biases,
        List<AvailableSkillDto> availableSkills,
        List<CompiledSkill> resolvedSkills,
        String resonanceLabel,
        List<CatalogPassiveOptionDto> availableMasterPassives,
        List<CatalogLatentAbilityDto> availableLatentAbilities,
        CatalogRoleAbilityDto roleAbility,
        boolean hasDamageLimiterOrb) {

    /** 兼容旧版 7 参构造器，V2-P0 元数据默认为空值。 */
    public AssembledMember(
            PartyMember member,
            SixStats finalStats,
            Double finalDp,
            Double finalHp,
            BiasStats biases,
            List<AvailableSkillDto> availableSkills,
            List<CompiledSkill> resolvedSkills) {
        this(member, finalStats, finalDp, finalHp, biases, availableSkills, resolvedSkills,
                "", List.of(), List.of(), null, false);
    }
}
