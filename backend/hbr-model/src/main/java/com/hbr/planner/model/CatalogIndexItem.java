package com.hbr.planner.model;

/**
 * Lightweight catalog index entry used by the frontend name/icon index.
 */
public record CatalogIndexItem(String id, String label, String nameJa, String nameZh, String category) {
}
