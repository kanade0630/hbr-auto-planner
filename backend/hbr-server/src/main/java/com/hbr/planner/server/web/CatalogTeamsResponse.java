package com.hbr.planner.server.web;

import java.util.List;

/** 按部队、角色、风格三级分组的目录响应。 */
public record CatalogTeamsResponse(List<CatalogTeamGroupDto> teams) {
}
