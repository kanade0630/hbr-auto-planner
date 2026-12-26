package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 预设、轴与分享接口测试。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
class StorageControllerTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcClient jdbcClient;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void presetsSupportFullCrudAndPreserveCreatedAtOnUpdate() throws Exception {
        String createBody = """
                {
                  "id": "preset-crud",
                  "name": "初始预设",
                  "payload": {"party":[{"styleId":1001103}],"note":"v1"}
                }
                """;
        HttpResponse<String> created = post("/api/v1/presets", createBody);
        assertThat(created.statusCode()).isEqualTo(200);
        JsonNode createdJson = objectMapper.readTree(created.body());
        assertThat(createdJson.path("id").asString()).isEqualTo("preset-crud");
        assertThat(createdJson.path("name").asString()).isEqualTo("初始预设");
        assertThat(createdJson.path("payload").path("note").asString()).isEqualTo("v1");
        String createdAt = createdJson.path("createdAt").asString();
        String initialUpdatedAt = createdJson.path("updatedAt").asString();
        assertThat(Instant.parse(createdAt)).isNotNull();
        assertThat(Instant.parse(initialUpdatedAt)).isNotNull();

        HttpResponse<String> list = get("/api/v1/presets");
        assertThat(list.statusCode()).isEqualTo(200);
        JsonNode listJson = objectMapper.readTree(list.body());
        assertThat(listJson.isArray()).isTrue();
        assertThat(listJson).anyMatch(item -> item.path("id").asString().equals("preset-crud"));

        HttpResponse<String> fetched = get("/api/v1/presets/preset-crud");
        assertThat(fetched.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(fetched.body()).path("name").asString()).isEqualTo("初始预设");

        HttpResponse<String> updated = post("/api/v1/presets", """
                {
                  "id": "preset-crud",
                  "name": "更新后的预设",
                  "payload": {"party":[{"styleId":1001203}],"note":"v2"}
                }
                """);
        assertThat(updated.statusCode()).isEqualTo(200);
        JsonNode updatedJson = objectMapper.readTree(updated.body());
        assertThat(updatedJson.path("name").asString()).isEqualTo("更新后的预设");
        assertThat(updatedJson.path("payload").path("note").asString()).isEqualTo("v2");
        assertThat(updatedJson.path("createdAt").asString()).isEqualTo(createdAt);
        assertThat(Instant.parse(updatedJson.path("updatedAt").asString()))
                .isAfterOrEqualTo(Instant.parse(initialUpdatedAt));

        HttpResponse<String> deleted = delete("/api/v1/presets/preset-crud");
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(deleted.body()).isEmpty();

        assertThat(get("/api/v1/presets/preset-crud").statusCode()).isEqualTo(404);
        assertThat(delete("/api/v1/presets/preset-crud").statusCode()).isEqualTo(404);
    }

    @Test
    void presetsRejectMissingNameOrPayload() throws Exception {
        assertThat(post("/api/v1/presets", "{\"name\":\" \",\"payload\":{}}").statusCode())
                .isEqualTo(400);
        assertThat(post("/api/v1/presets", "{\"name\":\"缺少载荷\"}").statusCode())
                .isEqualTo(400);
        assertThat(post("/api/v1/presets", "{\"name\":\"空载荷\",\"payload\":null}").statusCode())
                .isEqualTo(400);
    }

    @Test
    void rotationsSupportFullCrudFilteringAndNotFound() throws Exception {
        String createBody = """
                {
                  "id": "rotation-crud",
                  "presetId": "preset-a",
                  "title": "轴一",
                  "payload": {"steps":["a"]}
                }
                """;
        HttpResponse<String> created = post("/api/v1/rotations", createBody);
        assertThat(created.statusCode()).isEqualTo(200);
        JsonNode createdJson = objectMapper.readTree(created.body());
        assertThat(createdJson.path("id").asString()).isEqualTo("rotation-crud");
        assertThat(createdJson.path("presetId").asString()).isEqualTo("preset-a");
        assertThat(createdJson.path("title").asString()).isEqualTo("轴一");
        assertThat(createdJson.path("payload").path("steps").get(0).asString()).isEqualTo("a");
        String createdAt = createdJson.path("createdAt").asString();

        assertThat(post("/api/v1/rotations", """
                {
                  "id": "rotation-other",
                  "presetId": "preset-b",
                  "title": "轴二",
                  "payload": {"steps":["b"]}
                }
                """).statusCode()).isEqualTo(200);

        HttpResponse<String> all = get("/api/v1/rotations");
        assertThat(all.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(all.body()).size()).isGreaterThanOrEqualTo(2);

        HttpResponse<String> filtered = get("/api/v1/rotations?presetId=preset-a");
        assertThat(filtered.statusCode()).isEqualTo(200);
        JsonNode filteredJson = objectMapper.readTree(filtered.body());
        assertThat(filteredJson).allMatch(item -> item.path("presetId").asString().equals("preset-a"));
        assertThat(filteredJson).anyMatch(item -> item.path("id").asString().equals("rotation-crud"));
        assertThat(filteredJson).noneMatch(item -> item.path("id").asString().equals("rotation-other"));

        HttpResponse<String> fetched = get("/api/v1/rotations/rotation-crud");
        assertThat(fetched.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(fetched.body()).path("title").asString()).isEqualTo("轴一");

        HttpResponse<String> updated = post("/api/v1/rotations", """
                {
                  "id": "rotation-crud",
                  "presetId": "preset-a",
                  "title": "轴一更新",
                  "payload": {"steps":["a","b"]}
                }
                """);
        assertThat(updated.statusCode()).isEqualTo(200);
        JsonNode updatedJson = objectMapper.readTree(updated.body());
        assertThat(updatedJson.path("title").asString()).isEqualTo("轴一更新");
        assertThat(updatedJson.path("payload").path("steps").size()).isEqualTo(2);
        assertThat(updatedJson.path("createdAt").asString()).isEqualTo(createdAt);

        HttpResponse<String> deleted = delete("/api/v1/rotations/rotation-crud");
        assertThat(deleted.statusCode()).isEqualTo(204);
        assertThat(get("/api/v1/rotations/rotation-crud").statusCode()).isEqualTo(404);
        assertThat(delete("/api/v1/rotations/rotation-crud").statusCode()).isEqualTo(404);
        assertThat(get("/api/v1/rotations?presetId=preset-a").body())
                .doesNotContain("rotation-crud");
        assertThat(post("/api/v1/rotations", """
                {"id":"rotation-bad","title":"","payload":{}}
                """).statusCode()).isEqualTo(400);
    }

    @Test
    void sharesSupportDirectPayloadRotationReferenceAndExpiry() throws Exception {
        HttpResponse<String> direct = post("/api/v1/shares", """
                {
                  "payload": {"shared":true,"items":[1,2,3]},
                  "expiresInSeconds": 3600
                }
                """);
        assertThat(direct.statusCode()).isEqualTo(201);
        JsonNode directJson = objectMapper.readTree(direct.body());
        String directCode = directJson.path("code").asString();
        assertThat(directCode).matches("^[A-Za-z0-9]{8}$");
        assertThat(directJson.path("rotationId").isNull()).isTrue();
        assertThat(directJson.path("payload").path("shared").asBoolean()).isTrue();
        assertThat(directJson.path("expiresAt").asString()).isNotBlank();

        HttpResponse<String> directFetched = get("/api/v1/shares/" + directCode);
        assertThat(directFetched.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(directFetched.body()).path("code").asString())
                .isEqualTo(directCode);
        assertThat(objectMapper.readTree(directFetched.body()).path("payload").path("items").size())
                .isEqualTo(3);

        assertThat(post("/api/v1/rotations", """
                {
                  "id": "rotation-share",
                  "title": "可分享轴",
                  "payload": {"steps":["share-1","share-2"]}
                }
                """).statusCode()).isEqualTo(200);

        HttpResponse<String> referenced = post("/api/v1/shares", """
                {"rotationId":"rotation-share"}
                """);
        assertThat(referenced.statusCode()).isEqualTo(201);
        JsonNode referencedJson = objectMapper.readTree(referenced.body());
        String referencedCode = referencedJson.path("code").asString();
        assertThat(referencedCode).matches("^[A-Za-z0-9]{8}$");
        assertThat(referencedJson.path("rotationId").asString()).isEqualTo("rotation-share");
        assertThat(referencedJson.path("payload").path("steps").get(1).asString())
                .isEqualTo("share-2");
        assertThat(referencedJson.path("expiresAt").isNull()).isTrue();

        HttpResponse<String> referencedFetched = get("/api/v1/shares/" + referencedCode);
        assertThat(referencedFetched.statusCode()).isEqualTo(200);
        assertThat(objectMapper.readTree(referencedFetched.body()).path("rotationId").asString())
                .isEqualTo("rotation-share");

        assertThat(post("/api/v1/shares", "{}").statusCode()).isEqualTo(400);
        assertThat(post("/api/v1/shares", "{\"rotationId\":\"missing-rotation\"}").statusCode())
                .isEqualTo(404);
        assertThat(post("/api/v1/shares",
                "{\"payload\":{\"x\":1},\"expiresInSeconds\":0}").statusCode()).isEqualTo(400);

        jdbcClient.sql("""
                        INSERT INTO shares (code, rotation_id, payload_json, created_at, expires_at)
                        VALUES (:code, NULL, :payloadJson, :createdAt, :expiresAt)
                        """)
                .param("code", "Expired1")
                .param("payloadJson", "{\"expired\":true}")
                .param("createdAt", "2026-01-01T00:00:00Z")
                .param("expiresAt", "2026-01-01T00:00:01Z")
                .update();
        assertThat(get("/api/v1/shares/Expired1").statusCode()).isEqualTo(404);
        assertThat(get("/api/v1/shares/NotExist").statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + path)).GET().build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> delete(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(baseUrl() + path))
                .DELETE()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private String baseUrl() {
        return "http://localhost:" + port;
    }
}
