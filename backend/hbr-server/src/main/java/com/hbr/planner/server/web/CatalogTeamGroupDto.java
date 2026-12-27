package com.hbr.planner.server.web;

import java.util.List;

/** 按部队分组目录中的部队节点及其角色列表。 */
public record CatalogTeamGroupDto(
        String team,
        List<CatalogCharacterGroupDto> characters) {
}
