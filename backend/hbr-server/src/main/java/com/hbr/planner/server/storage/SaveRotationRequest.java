package com.hbr.planner.server.storage;

import tools.jackson.databind.JsonNode;

/** 保存轴请求。 */
public record SaveRotationRequest(String id, String presetId, String title, JsonNode payload) {
}
