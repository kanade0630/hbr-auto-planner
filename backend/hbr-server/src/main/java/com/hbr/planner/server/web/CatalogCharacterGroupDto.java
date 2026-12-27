package com.hbr.planner.server.web;

import java.util.List;

/** 按部队分组目录中的角色节点及其风格列表。 */
public record CatalogCharacterGroupDto(
        int id,
        String characterLabel,
        String nameJa,
        String nameZh,
        String team,
        List<CatalogStyleItemDto> styles) {
}
