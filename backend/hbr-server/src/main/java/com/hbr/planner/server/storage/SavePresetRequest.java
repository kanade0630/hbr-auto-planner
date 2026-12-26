package com.hbr.planner.server.storage;

import tools.jackson.databind.JsonNode;

/** 保存预设请求。 */
public record SavePresetRequest(String id, String name, JsonNode payload) {
}
