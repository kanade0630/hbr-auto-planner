package com.hbr.planner.server.storage;

import tools.jackson.databind.JsonNode;

/** 轴存储对象。 */
public record RotationDto(
        String id,
        String presetId,
        String title,
        JsonNode payload,
        String createdAt,
        String updatedAt) {
}
