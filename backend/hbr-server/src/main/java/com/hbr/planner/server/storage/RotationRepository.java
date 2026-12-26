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

/** 轴 SQLite 仓库。 */
@Repository
public class RotationRepository {

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;

    public RotationRepository(JdbcClient jdbcClient, ObjectMapper objectMapper) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
    }

    /** 按更新时间倒序查询轴，可按预设编号过滤。 */
    public List<RotationDto> findAll(String presetId) {
        if (presetId == null || presetId.isBlank()) {
            return jdbcClient.sql("""
                            SELECT id, preset_id, title, payload_json, created_at, updated_at
                            FROM rotations
                            ORDER BY updated_at DESC
                            """)
                    .query(this::mapRow)
                    .list();
        }
        return jdbcClient.sql("""
                        SELECT id, preset_id, title, payload_json, created_at, updated_at
                        FROM rotations
                        WHERE preset_id = :presetId
                        ORDER BY updated_at DESC
                        """)
                .param("presetId", presetId)
                .query(this::mapRow)
                .list();
    }

    /** 按编号查询轴。 */
    public Optional<RotationDto> findById(String id) {
        return jdbcClient.sql("""
                        SELECT id, preset_id, title, payload_json, created_at, updated_at
                        FROM rotations
                        WHERE id = :id
                        """)
                .param("id", id)
                .query(this::mapRow)
                .optional();
    }

    /** 新增或更新轴，并在更新时保留原创建时间。 */
    public RotationDto save(SaveRotationRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求不能为空");
        }
        if (request.title() == null || request.title().isBlank()) {
            throw new IllegalArgumentException("title 不能为空");
        }
        if (isEmptyPayload(request.payload())) {
            throw new IllegalArgumentException("payload 不能为空");
        }

        String id = request.id() == null || request.id().isBlank()
                ? UUID.randomUUID().toString() : request.id();
        String now = Instant.now().toString();
        String createdAt = findById(id).map(RotationDto::createdAt).orElse(now);
        String payloadJson = writePayload(request.payload());
        jdbcClient.sql("""
                        INSERT INTO rotations (id, preset_id, title, payload_json, created_at, updated_at)
                        VALUES (:id, :presetId, :title, :payloadJson, :createdAt, :updatedAt)
                        ON CONFLICT(id) DO UPDATE SET
                            preset_id = excluded.preset_id,
                            title = excluded.title,
                            payload_json = excluded.payload_json,
                            updated_at = excluded.updated_at
                        """)
                .param("id", id)
                .param("presetId", request.presetId())
                .param("title", request.title())
                .param("payloadJson", payloadJson)
                .param("createdAt", createdAt)
                .param("updatedAt", now)
                .update();
        return findById(id).orElseThrow(() -> new NoSuchElementException("未找到轴: " + id));
    }

    /** 按编号删除轴并返回影响行数。 */
    public int deleteById(String id) {
        return jdbcClient.sql("DELETE FROM rotations WHERE id = :id")
                .param("id", id)
                .update();
    }

    private RotationDto mapRow(java.sql.ResultSet rs, int rowNum) throws java.sql.SQLException {
        return new RotationDto(
                rs.getString("id"),
                rs.getString("preset_id"),
                rs.getString("title"),
                readPayload(rs.getString("payload_json")),
                rs.getString("created_at"),
                rs.getString("updated_at"));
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
