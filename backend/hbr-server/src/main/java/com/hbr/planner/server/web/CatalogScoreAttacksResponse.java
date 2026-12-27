package com.hbr.planner.server.web;

import java.util.List;

/** 高分挑战完整目录响应。 */
public record CatalogScoreAttacksResponse(List<CatalogScoreAttackDto> scoreAttacks) {
}
