package com.hbr.planner.server.web;

import java.util.List;

/** 角色职能能力目录项与成员元数据。 */
public record CatalogRoleAbilityDto(
        String label,
        String icon,
        String nameJa,
        String nameZh,
        String descriptionJa,
        String descriptionZh,
        List<String> selectableElements,
        boolean activatable,
        boolean supportedInSimulator) {
}
