package com.hbr.planner.server.storage;

import tools.jackson.databind.JsonNode;

/** 分享存储对象。 */
public record ShareDto(
        String code,
        String rotationId,
        JsonNode payload,
        String createdAt,
        String expiresAt) {
}
