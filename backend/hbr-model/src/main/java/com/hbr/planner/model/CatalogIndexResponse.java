package com.hbr.planner.model;

import java.util.List;

/**
 * Lightweight catalog index payload: styles, skills and enemies.
 *
 * <p>The compact constructor normalizes {@code null} lists to empty immutable lists and
 * defensively copies every provided list so the response stays immutable.
 */
public record CatalogIndexResponse(
        List<CatalogIndexItem> styles,
        List<CatalogIndexItem> skills,
        List<CatalogIndexItem> enemies) {

    public CatalogIndexResponse {
        styles = styles == null ? List.of() : List.copyOf(styles);
        skills = skills == null ? List.of() : List.copyOf(skills);
        enemies = enemies == null ? List.of() : List.copyOf(enemies);
    }

    /**
     * Returns an index response with all three collections empty.
     */
    public static CatalogIndexResponse empty() {
        return new CatalogIndexResponse(List.of(), List.of(), List.of());
    }
}
