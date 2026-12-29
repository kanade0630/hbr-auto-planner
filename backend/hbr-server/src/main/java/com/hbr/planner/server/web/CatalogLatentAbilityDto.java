package com.hbr.planner.server.web;

/** 潜能能力目录项。 */
public record CatalogLatentAbilityDto(
        int id,
        String label,
        String styleLabel,
        String nameJa,
        String nameZh,
        String descriptionJa,
        String descriptionZh,
        String timing,
        int limit,
        boolean recommended) {
}
