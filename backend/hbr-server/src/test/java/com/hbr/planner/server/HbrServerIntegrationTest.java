package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.model.HealthStatus;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
public class HbrServerIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void sqliteSchemaIsInitialized() {
        List<String> tables = jdbcClient.sql("SELECT name FROM sqlite_master WHERE type = 'table'")
                .query(String.class)
                .list();
        assertThat(tables).contains("presets", "rotations", "shares");

        jdbcClient.sql("""
                        INSERT INTO presets (id, name, payload_json, created_at, updated_at)
                        VALUES (:id, :name, :payloadJson, :createdAt, :updatedAt)
                        """)
                .param("id", "preset-round-trip")
                .param("name", "Round Trip")
                .param("payloadJson", "{}")
                .param("createdAt", "2026-01-01T00:00:00Z")
                .param("updatedAt", "2026-01-01T00:00:00Z")
                .update();

        String name = jdbcClient.sql("SELECT name FROM presets WHERE id = :id")
                .param("id", "preset-round-trip")
                .query(String.class)
                .single();
        assertThat(name).isEqualTo("Round Trip");
    }

    @Test
    void healthEndpointReportsUp() throws Exception {
        HttpResponse<String> response = get("/api/v1/health");
        assertThat(response.statusCode()).isEqualTo(200);

        HealthStatus health = objectMapper.readValue(response.body(), HealthStatus.class);
        assertThat(health.status()).isEqualTo("UP");
        assertThat(health.service()).isEqualTo("hbr-auto-planner");
        assertThat(health.javaVersion()).isNotBlank();
    }

    @Test
    void catalogIndexLoadsCompiledMasterData() throws Exception {
        HttpResponse<String> response = get("/api/v1/catalog/index");
        assertThat(response.statusCode()).isEqualTo(200);

        CatalogIndexResponse catalog = objectMapper.readValue(response.body(), CatalogIndexResponse.class);
        assertThat(catalog.styles()).isNotEmpty();
        assertThat(catalog.skills()).isNotEmpty();
        assertThat(catalog.enemies()).isNotEmpty();
    }

    @Test
    void openApiDocumentsApiEndpoints() throws Exception {
        HttpResponse<String> response = get("/v3/api-docs");
        assertThat(response.statusCode()).isEqualTo(200);

        JsonNode paths = objectMapper.readTree(response.body()).path("paths");
        assertThat(paths.has("/api/v1/health")).isTrue();
        assertThat(paths.has("/api/v1/catalog/index")).isTrue();
        assertThat(paths.has("/api/v1/catalog/teams")).isTrue();
        assertThat(paths.has("/api/v1/catalog/growth")).isTrue();
        assertThat(paths.has("/api/v1/solve")).isTrue();
        assertThat(paths.has("/api/v1/solve/{jobId}")).isTrue();
        assertThat(paths.has("/api/v1/solve/{jobId}/events")).isTrue();
    }

    @Test
    void unknownApiPathReturnsNotFound() throws Exception {
        HttpResponse<String> response = get("/api/v1/does-not-exist");
        assertThat(response.statusCode()).isEqualTo(404);
    }

    private HttpResponse<String> get(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .GET()
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
