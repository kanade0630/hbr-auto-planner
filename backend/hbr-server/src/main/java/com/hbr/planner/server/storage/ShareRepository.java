package com.hbr.planner.server.storage;

import java.security.SecureRandom;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.NoSuchElementException;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 分享 SQLite 仓库。 */
@Repository
public class ShareRepository {

    private static final String ALPHABET =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
    private static final int CODE_LENGTH = 8;
    private static final int MAX_CODE_ATTEMPTS = 5;

    private final JdbcClient jdbcClient;
    private final ObjectMapper objectMapper;
    private final RotationRepository rotationRepository;
    private final SecureRandom secureRandom = new SecureRandom();

    public ShareRepository(JdbcClient jdbcClient, ObjectMapper objectMapper,
            RotationRepository rotationRepository) {
        this.jdbcClient = jdbcClient;
        this.objectMapper = objectMapper;
        this.rotationRepository = rotationRepository;
    }

    /** 创建分享，支持直接载荷或引用轴载荷。 */
    public ShareDto create(CreateShareRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求不能为空");
        }
        String rotationId = request.rotationId() == null || request.rotationId().isBlank()
                ? null : request.rotationId();
        JsonNode payload = request.payload();
        if (isEmptyPayload(payload)) {
            if (rotationId == null) {
                throw new IllegalArgumentException("payload 与 rotationId 不能同时为空");
            }
            RotationDto rotation = rotationRepository.findById(rotationId)
                    .orElseThrow(() -> new NoSuchElementException("未找到轴: " + rotationId));
            payload = rotation.payload();
        }
        String expiresAt = resolveExpiresAt(request.expiresInSeconds());
        String payloadJson = objectMapper.writeValueAsString(payload);
        String createdAt = Instant.now().toString();

        for (int attempt = 0; attempt < MAX_CODE_ATTEMPTS; attempt++) {
            String code = generateCode();
            try {
                jdbcClient.sql("""
                                INSERT INTO shares (code, rotation_id, payload_json, created_at, expires_at)
                                VALUES (:code, :rotationId, :payloadJson, :createdAt, :expiresAt)
                                """)
                        .param("code", code)
                        .param("rotationId", rotationId)
                        .param("payloadJson", payloadJson)
                        .param("createdAt", createdAt)
                        .param("expiresAt", expiresAt)
                        .update();
                return new ShareDto(code, rotationId, payload, createdAt, expiresAt);
            } catch (DataIntegrityViolationException ex) {
                if (attempt == MAX_CODE_ATTEMPTS - 1) {
                    throw new IllegalStateException("短码生成冲突次数过多", ex);
                }
            }
        }
        throw new IllegalStateException("短码生成冲突次数过多");
    }

    /** 查询仍在有效期内的分享。 */
    public ShareDto findActiveByCode(String code) {
        ShareDto share = findByCode(code)
                .orElseThrow(() -> new NoSuchElementException("未找到分享: " + code));
        if (share.expiresAt() != null && Instant.parse(share.expiresAt()).isBefore(Instant.now())) {
            throw new NoSuchElementException("分享已过期: " + code);
        }
        return share;
    }

    private Optional<ShareDto> findByCode(String code) {
        return jdbcClient.sql("""
                        SELECT code, rotation_id, payload_json, created_at, expires_at
                        FROM shares
                        WHERE code = :code
                        """)
                .param("code", code)
                .query((rs, rowNum) -> new ShareDto(
                        rs.getString("code"),
                        rs.getString("rotation_id"),
                        objectMapper.readTree(rs.getString("payload_json")),
                        rs.getString("created_at"),
                        rs.getString("expires_at")))
                .optional();
    }

    private static String resolveExpiresAt(Long expiresInSeconds) {
        if (expiresInSeconds == null) {
            return null;
        }
        if (expiresInSeconds <= 0) {
            throw new IllegalArgumentException("expiresInSeconds 必须大于 0");
        }
        try {
            return Instant.now().plusSeconds(expiresInSeconds).toString();
        } catch (DateTimeException | ArithmeticException ex) {
            throw new IllegalArgumentException("expiresInSeconds 超出有效范围", ex);
        }
    }

    private String generateCode() {
        StringBuilder builder = new StringBuilder(CODE_LENGTH);
        for (int index = 0; index < CODE_LENGTH; index++) {
            builder.append(ALPHABET.charAt(secureRandom.nextInt(ALPHABET.length())));
        }
        return builder.toString();
    }

    private static boolean isEmptyPayload(JsonNode payload) {
        return payload == null || payload.isNull() || payload.isMissingNode();
    }
}
