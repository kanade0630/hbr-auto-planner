package com.hbr.planner.server.web;

import java.util.List;

/** 高分挑战词条目录项（EX 重复周次条目已按效果去重并保留 aliasIds）。 */
public record CatalogScoreAttackRuleDto(
        int id,
        String label,
        String nameJa,
        String nameZh,
        String descriptionJa,
        String descriptionZh,
        String ruleType,
        String target,
        int grade,
        int arg,
        boolean ex,
        List<Integer> aliasIds) {
}
