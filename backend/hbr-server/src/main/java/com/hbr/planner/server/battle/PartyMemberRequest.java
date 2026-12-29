package com.hbr.planner.server.battle;

import java.util.List;

/** 队伍成员装配请求，直接接收最终六维与 DP/HP。 */
public record PartyMemberRequest(
        Integer index,
        Integer styleId,
        String characterLabel,
        Integer limitBreak,
        Integer skillLevel,
        List<Integer> skillIds,
        Boolean ring,
        Boolean silverNecklace,
        Boolean hpEarring,
        Integer hitCount,
        Double str,
        Double dex,
        Double vit,
        Double spr,
        Double intel,
        Double luck,
        Double dp,
        Double hp,
        Integer initialSpBonus,
        List<Integer> accessoryIds,
        Integer supportSkillId,
        List<Integer> latentAbilityIds,
        List<Integer> masterPassiveIds) {

    /** 兼容旧版 18 参构造器，默认不附加 P3 扩展字段。 */
    public PartyMemberRequest(
            Integer index,
            Integer styleId,
            String characterLabel,
            Integer limitBreak,
            Integer skillLevel,
            List<Integer> skillIds,
            Boolean ring,
            Boolean silverNecklace,
            Boolean hpEarring,
            Integer hitCount,
            Double str,
            Double dex,
            Double vit,
            Double spr,
            Double intel,
            Double luck,
            Double dp,
            Double hp) {
        this(
                index,
                styleId,
                characterLabel,
                limitBreak,
                skillLevel,
                skillIds,
                ring,
                silverNecklace,
                hpEarring,
                hitCount,
                str,
                dex,
                vit,
                spr,
                intel,
                luck,
                dp,
                hp,
                null,
                null,
                null,
                null,
                null);
    }
}
