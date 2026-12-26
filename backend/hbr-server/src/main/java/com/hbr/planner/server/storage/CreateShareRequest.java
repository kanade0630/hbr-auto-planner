package com.hbr.planner.server.storage;

import tools.jackson.databind.JsonNode;

/** 创建分享请求。 */
public record CreateShareRequest(String rotationId, JsonNode payload, Long expiresInSeconds) {
}
