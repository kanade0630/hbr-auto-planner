package com.hbr.planner.server.web;

import java.util.List;
import java.util.Map;

/** 饰品目录项。 */
public record CatalogAccessoryDto(
        int id,
        String label,
        String nameJa,
        String nameZh,
        String descriptionJa,
        String descriptionZh,
        int rarity,
        String category,
        Map<String, Double> statBonuses,
        List<String> fixedPassiveNames,
        String highestRandomPassiveName,
        List<String> orbSkillNames,
        boolean hasForceOneDamage,
        boolean driveEarring) {
}
