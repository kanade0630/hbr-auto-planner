package com.hbr.planner.server.web;

/** 共鸣（支援）技能目录项。 */
public record CatalogSupportSkillDto(
        int id,
        String label,
        String nameJa,
        String nameZh,
        String descriptionJa,
        String descriptionZh,
        String timing) {
}
