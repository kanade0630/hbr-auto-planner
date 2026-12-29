package com.hbr.planner.server.web;

import com.hbr.planner.core.stat.BiasStats;
import com.hbr.planner.core.stat.SixStats;
import com.hbr.planner.server.battle.AvailableSkillDto;
import java.util.List;

/** 单个成员的面板属性、可用技能与养成元数据响应。 */
public record MemberStatResponse(
        int index,
        String characterLabel,
        int styleId,
        SixStats finalStats,
        Double finalDp,
        Double finalHp,
        BiasStats biases,
        List<AvailableSkillDto> availableSkills,
        String resonanceLabel,
        List<CatalogPassiveOptionDto> availableMasterPassives,
        List<CatalogLatentAbilityDto> availableLatentAbilities,
        CatalogRoleAbilityDto roleAbility,
        boolean hasDamageLimiterOrb) {

    /** 兼容旧版 8 参构造器，V2-P0 扩展元数据默认为空值。 */
    public MemberStatResponse(
            int index,
            String characterLabel,
            int styleId,
            SixStats finalStats,
            Double finalDp,
            Double finalHp,
            BiasStats biases,
            List<AvailableSkillDto> availableSkills) {
        this(index, characterLabel, styleId, finalStats, finalDp, finalHp, biases, availableSkills,
                "", List.of(), List.of(), null, false);
    }
}
