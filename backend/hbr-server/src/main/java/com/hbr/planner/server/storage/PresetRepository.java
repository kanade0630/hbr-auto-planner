package com.hbr.planner.server.storage;

import java.time.Instant;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 预设 SQLite 仓库。 */
@Repository
public class PresetRepository {

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public PresetRepository(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /** 按更新时间倒序查询全部预设。 */
    public List<PresetDto> findAll() {
        return jdbcClient.sql("""
                        SELECT id, name, payload_json, created_at, updated_at
                        FROM presets
                        ORDER BY updated_at DESC
                        """)
                .query((rs, rowNum) -> new PresetDto(
                        rs.getString("id"),
                        rs.getString("name"),
                        readPayload(rs.getString("payload_json")),
                        rs.getString("created_at"),
                        rs.getString("updated_at")))
                .list();
    }

    /** 按编号查询预设。 */
    public Optional<PresetDto> findById(String id) {
        return jdbcClient.sql("""
                        SELECT id, name, payload_json, created_at, updated_at
                        FROM presets
                        WHERE id = :id
                        """)
                .param("id", id)
                .query((rs, rowNum) -> new PresetDto(
                        rs.getString("id"),
                        rs.getString("name"),
                        readPayload(rs.getString("payload_json")),
                        rs.getString("created_at"),
                        rs.getString("updated_at")))
                .optional();
    }

    /** 新增或更新预设，并在更新时保留原创建时间。 */
    public PresetDto save(SavePresetRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求不能为空");
        }
        if (request.name() == null || request.name().isBlank()) {
            throw new IllegalArgumentException("name 不能为空");
        }
        if (isEmptyPayload(request.payload())) {
            throw new IllegalArgumentException("payload 不能为空");
        }

        String id = request.id() == null || request.id().isBlank()
                ? UUID.randomUUID().toString() : request.id();
        String now = Instant.now().toString();
        String createdAt = findById(id).map(PresetDto::createdAt).orElse(now);
        String payloadJson = writePayload(request.payload());
        jdbcClient.sql("""
                        INSERT INTO presets (id, name, payload_json, created_at, updated_at)
                        VALUES (:id, :name, :payloadJson, :createdAt, :updatedAt)
                        ON CONFLICT(id) DO UPDATE SET
                            name = excluded.name,
                            payload_json = excluded.payload_json,
                            updated_at = excluded.updated_at
                        """)
                .param("id", id)
                .param("name", request.name())
                .param("payloadJson", payloadJson)
                .param("createdAt", createdAt)
                .param("updatedAt", now)
                .update();
        return findById(id).orElseThrow(() -> new NoSuchElementException("未找到预设: " + id));
    }

    /** 按编号删除预设并返回影响行数。 */
    public int deleteById(String id) {
        return jdbcClient.sql("DELETE FROM presets WHERE id = :id")
                .param("id", id)
                .update();
    }

    private JsonNode readPayload(String payloadJson) {
        return objectMapper.readTree(payloadJson);
    }

    private String writePayload(JsonNode payload) {
        return objectMapper.writeValueAsString(payload);
    }

    private static boolean isEmptyPayload(JsonNode payload) {
        return payload == null || payload.isNull() || payload.isMissingNode();
    }
}
