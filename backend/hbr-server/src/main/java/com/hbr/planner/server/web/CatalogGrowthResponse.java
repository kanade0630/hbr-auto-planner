package com.hbr.planner.server.web;

import java.util.List;

/** 养成与角色能力目录响应，聚合饰品、共鸣技能、潜能能力与角色能力。 */
public record CatalogGrowthResponse(
        List<CatalogAccessoryDto> accessories,
        List<CatalogSupportSkillDto> supportSkills,
        List<CatalogLatentAbilityDto> latentAbilities,
        List<CatalogRoleAbilityDto> roleAbilities) {
}
