package com.hbr.planner.server.battle;

/** 成员可用技能视图。 */
public record AvailableSkillDto(
        int id,
        String label,
        String nameJa,
        String nameZh,
        int spCost,
        int maxLevel,
        int hitCount,
        String targetType,
        String source) {
}
