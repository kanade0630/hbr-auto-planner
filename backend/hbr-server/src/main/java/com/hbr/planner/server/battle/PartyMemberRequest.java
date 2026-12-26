package com.hbr.planner.server.battle;

import java.util.List;

/** 队伍成员装配请求。 */
public record PartyMemberRequest(
        Integer index,
        Integer styleId,
        String characterLabel,
        Integer level,
        Integer limitBreak,
        Integer skillLevel,
        List<Integer> skillIds,
        List<Integer> accessoryIds,
        Integer boosterId,
        List<Integer> chipIds,
        Boolean ring,
        Boolean silverNecklace,
        Boolean hpEarring,
        Integer hitCount,
        Boolean useFullAbilityTree,
        StatVectorDto abilityTreeBonusOverride,
        StatVectorDto limitBreakBonusOverride,
        StatVectorDto reinforcementBonus,
        StatVectorDto reincarnationBonus,
        StatOverridesDto overrides) {
}
