package com.hbr.planner.server.storage;

import tools.jackson.databind.JsonNode;

/** 预设存储对象。 */
public record PresetDto(
        String id,
        String name,
        JsonNode payload,
        String createdAt,
        String updatedAt) {
}
