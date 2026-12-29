package com.hbr.planner.server.web;

/** 通用被动选项（用于角色精通被动列表）。 */
public record CatalogPassiveOptionDto(
        int id,
        String label,
        String nameJa,
        String nameZh,
        String descriptionJa,
        String descriptionZh) {
}
