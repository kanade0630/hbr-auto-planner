package com.hbr.planner.server.web;

import java.util.List;

/** 按部队分组目录中的风格摘要项。 */
public record CatalogStyleItemDto(
        int id,
        String label,
        String characterLabel,
        String nameJa,
        String nameZh,
        String team,
        String tier,
        String role,
        String weaponType,
        List<String> elements) {
}
