package com.hbr.planner.server.solve;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;

import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.server.battle.EnemySetupRequest;
import com.hbr.planner.server.battle.PartyMemberRequest;
import com.hbr.planner.server.data.MasterDataRegistry;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** 异步求解 REST 与 SSE 接口集成测试。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
class SolveControllerIntegrationTest {

    private static final String EVENT_PROGRESS = "progress";
    private static final String EVENT_COMPLETED = "completed";
    private static final String EVENT_CANCELLED = "cancelled";
    private static final String EVENT_FAILED = "failed";
    private static final double LATENCY_LIMIT_MILLIS = 50.0;

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MasterDataRegistry masterDataRegistry;

    private final HttpClient httpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    @Test
    void asyncSolveStreamsProgressAndCompletedAndReturnsValidTopK() throws Exception {
        int topK = 3;
        String requestBody = solveRequestBody(buildParty(3), 4, 48, 2000L, topK);

        HttpResponse<String> submitResponse = send("POST", "/api/v1/solve", requestBody);
        assertThat(submitResponse.statusCode()).as(submitResponse.body()).isEqualTo(202);
        JsonNode submitJson = objectMapper.readTree(submitResponse.body());
        String jobId = submitJson.path("jobId").asText();
        assertThat(jobId).isNotBlank();
        assertThat(submitJson.path("status").asText()).isEqualTo("PENDING");

        SseCollector collector = collectSseUntilTerminal(jobId, Duration.ofSeconds(15));
        assertThat(collector.statusCode).isEqualTo(200);
        List<String> eventNames = collector.events.stream().map(SseEvent::event).toList();
        assertThat(eventNames).contains(EVENT_PROGRESS);
        assertThat(eventNames).contains(EVENT_COMPLETED);

        HttpResponse<String> statusResponse = send("GET", "/api/v1/solve/" + jobId, null);
        assertThat(statusResponse.statusCode()).as(statusResponse.body()).isEqualTo(200);
        String statusBody = statusResponse.body();
        assertThat(statusBody).doesNotContain("-Infinity").doesNotContain("NaN");
        JsonNode statusJson = objectMapper.readTree(statusBody);
        assertThat(statusJson.path("status").asText()).isEqualTo("COMPLETED");

        JsonNode result = statusJson.path("result");
        assertThat(result.path("workerThreadName").asText()).startsWith("hbr-solver-worker-");
        JsonNode candidates = result.path("candidates");
        assertThat(candidates.isArray()).isTrue();
        assertThat(candidates.size()).isGreaterThan(0).isLessThanOrEqualTo(topK);
        for (int index = 0; index < candidates.size(); index++) {
            JsonNode candidate = candidates.get(index);
            assertThat(candidate.path("rank").asInt()).isEqualTo(index + 1);
            assertThat(candidate.path("decisions").isArray()).isTrue();
            assertThat(candidate.path("decisions").size()).isGreaterThan(0);
            assertThat(candidate.path("turnResults").isArray()).isTrue();
            assertThat(candidate.path("turnResults").size()).isGreaterThan(0);
            assertThat(candidate.path("turnResults").get(0).path("state").isObject()).isTrue();
        }

        SseCollector lateCollector = collectSseUntilTerminal(jobId, Duration.ofSeconds(5));
        assertThat(lateCollector.statusCode).isEqualTo(200);
        assertThat(lateCollector.events).isNotEmpty();
        assertThat(lateCollector.events.getFirst().event()).isEqualTo(EVENT_COMPLETED);
    }

    @Test
    void cancelMidSolveTransitionsToCancelled() throws Exception {
        String requestBody = solveRequestBody(buildParty(6), 8, 128, 5000L, 5);
        String jobId = submitJob(requestBody);
        try {
            waitForStatus(jobId, node -> "RUNNING".equals(node.path("status").asText()),
                    Duration.ofSeconds(5));

            HttpResponse<String> cancelResponse = send("DELETE", "/api/v1/solve/" + jobId, null);
            assertThat(cancelResponse.statusCode()).as(cancelResponse.body()).isEqualTo(200);
            JsonNode cancelJson = objectMapper.readTree(cancelResponse.body());
            assertThat(cancelJson.path("status").asText()).isIn("CANCELLING", "CANCELLED");

            JsonNode terminal = waitForStatus(jobId,
                    node -> node.path("status").asText().equals("COMPLETED")
                            || node.path("status").asText().equals("CANCELLED")
                            || node.path("status").asText().equals("FAILED"),
                    Duration.ofSeconds(5));
            assertThat(terminal.path("status").asText()).isEqualTo("CANCELLED");
            assertThat(terminal.path("completedAt").isNull()).isFalse();
        } finally {
            cleanupJob(jobId);
        }
    }

    @Test
    void healthAndCatalogStayFastDuringConcurrentMultiSecondSolve() throws Exception {
        for (int warmup = 0; warmup < 2; warmup++) {
            assertThat(send("GET", "/api/v1/health", null).statusCode()).isEqualTo(200);
            assertThat(send("GET", "/api/v1/catalog/index", null).statusCode()).isEqualTo(200);
        }

        String requestBody = solveRequestBody(buildParty(6), 8, 128, 5000L, 5);
        String jobId = submitJob(requestBody);
        try {
            waitForStatus(jobId, node -> "RUNNING".equals(node.path("status").asText())
                            && !node.path("progress").isMissingNode()
                            && !node.path("progress").isNull(),
                    Duration.ofSeconds(5));

            List<Double> healthLatencies = new ArrayList<>();
            List<Double> catalogLatencies = new ArrayList<>();
            for (int sample = 0; sample < 5; sample++) {
                long healthStart = System.nanoTime();
                HttpResponse<String> healthResponse = send("GET", "/api/v1/health", null);
                healthLatencies.add(elapsedMillis(healthStart));
                assertThat(healthResponse.statusCode()).isEqualTo(200);

                long catalogStart = System.nanoTime();
                HttpResponse<String> catalogResponse = send("GET", "/api/v1/catalog/index", null);
                catalogLatencies.add(elapsedMillis(catalogStart));
                assertThat(catalogResponse.statusCode()).isEqualTo(200);

                JsonNode current = objectMapper.readTree(
                        send("GET", "/api/v1/solve/" + jobId, null).body());
                assertThat(current.path("status").asText())
                        .as("压测期间求解任务应保持运行")
                        .isEqualTo("RUNNING");
            }
            printLatencies("health", healthLatencies);
            printLatencies("catalog", catalogLatencies);
            assertThat(healthLatencies).allMatch(value -> value < LATENCY_LIMIT_MILLIS);
            assertThat(catalogLatencies).allMatch(value -> value < LATENCY_LIMIT_MILLIS);
        } finally {
            cleanupJob(jobId);
        }
    }

    @Test
    void unknownJobIdReturnsNotFound() throws Exception {
        assertThat(send("GET", "/api/v1/solve/non-existent-id", null).statusCode()).isEqualTo(404);
        assertThat(send("DELETE", "/api/v1/solve/non-existent-id", null).statusCode()).isEqualTo(404);
        assertThat(send("GET", "/api/v1/solve/non-existent-id/events", null).statusCode())
                .isEqualTo(404);
    }

    @Test
    void invalidSolveRequestReturnsBadRequest() throws Exception {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("targetTurns", 5);
        ObjectNode setup = root.putObject("setup");
        setup.put("mode", "NORMAL");
        setup.put("maxTurns", 3);
        ArrayNode party = setup.putArray("party");
        CompiledStyle style = masterDataRegistry.currentData().styles().getFirst();
        ObjectNode member = party.addObject();
        member.put("index", 0);
        member.put("styleId", style.id());
        member.put("characterLabel", style.characterLabel());
        ObjectNode enemy = setup.putObject("enemy");
        enemy.put("dummyDp", 1.0e12);
        enemy.put("dummyHp", 1.0e12);

        HttpResponse<String> response = send("POST", "/api/v1/solve",
                objectMapper.writeValueAsString(root));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(400);
    }

    @Test
    void solveFallsBackToTargetTurnsWhenSetupMaxTurnsOmitted() throws Exception {
        BattleSetupRequest setup = new BattleSetupRequest(
                null,
                null,
                buildParty(2),
                new EnemySetupRequest(null, null, 1.0e12, 1.0e12, null, null),
                null,
                null,
                null);
        ObjectNode root = objectMapper.createObjectNode();
        root.set("setup", objectMapper.valueToTree(setup));
        root.put("targetTurns", 12);
        root.put("exactTurnCount", true);
        root.put("survivalCheckEnabled", false);
        root.put("beamWidth", 8);
        root.put("timeBudgetMillis", 3000);
        root.put("topK", 1);

        HttpResponse<String> submitResponse = send("POST", "/api/v1/solve",
                objectMapper.writeValueAsString(root));
        assertThat(submitResponse.statusCode()).as(submitResponse.body()).isEqualTo(202);
        String jobId = objectMapper.readTree(submitResponse.body()).path("jobId").asText();
        assertThat(jobId).isNotBlank();
        try {
            JsonNode terminal = waitForStatus(jobId,
                    node -> node.path("status").asText().equals("COMPLETED")
                            || node.path("status").asText().equals("CANCELLED")
                            || node.path("status").asText().equals("FAILED"),
                    Duration.ofSeconds(15));
            assertThat(terminal.path("status").asText()).as(terminal.toString()).isEqualTo("COMPLETED");
            JsonNode candidates = terminal.path("result").path("candidates");
            assertThat(candidates.isArray()).isTrue();
            assertThat(candidates.size()).isGreaterThan(0);
        } finally {
            cleanupJob(jobId);
        }
    }

    private List<PartyMemberRequest> buildParty(int memberCount) {
        List<PartyMemberRequest> party = new ArrayList<>();
        Set<String> usedCharacters = new HashSet<>();
        for (CompiledStyle style : masterDataRegistry.currentData().styles()) {
            String characterLabel = style.characterLabel();
            if (style.skillIds().size() >= 2
                    && characterLabel != null
                    && !characterLabel.isBlank()
                    && usedCharacters.add(characterLabel)) {
                party.add(new PartyMemberRequest(
                        party.size(),
                        style.id(),
                        characterLabel,
                        100,
                        2,
                        10,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));
                if (party.size() >= memberCount) {
                    break;
                }
            }
        }
        assertThat(party).as("应能构造指定人数的多技能队伍").hasSize(memberCount);
        return party;
    }

    private String solveRequestBody(List<PartyMemberRequest> party, int targetTurns,
            int beamWidth, long timeBudgetMillis, int topK) throws Exception {
        BattleSetupRequest setup = new BattleSetupRequest(
                null,
                targetTurns,
                party,
                new EnemySetupRequest(null, null, 1.0e12, 1.0e12, null, null),
                null,
                null,
                null);
        ObjectNode root = objectMapper.createObjectNode();
        root.set("setup", objectMapper.valueToTree(setup));
        root.put("targetTurns", targetTurns);
        root.put("exactTurnCount", true);
        root.put("survivalCheckEnabled", false);
        root.put("beamWidth", beamWidth);
        root.put("timeBudgetMillis", timeBudgetMillis);
        root.put("topK", topK);
        return objectMapper.writeValueAsString(root);
    }

    private String submitJob(String requestBody) throws Exception {
        HttpResponse<String> response = send("POST", "/api/v1/solve", requestBody);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(202);
        String jobId = objectMapper.readTree(response.body()).path("jobId").asText();
        assertThat(jobId).isNotBlank();
        return jobId;
    }

    private JsonNode waitForStatus(String jobId, Predicate<JsonNode> condition, Duration timeout)
            throws Exception {
        long deadline = System.nanoTime() + timeout.toNanos();
        JsonNode last = null;
        while (System.nanoTime() < deadline) {
            HttpResponse<String> response = send("GET", "/api/v1/solve/" + jobId, null);
            assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
            last = objectMapper.readTree(response.body());
            if (condition.test(last)) {
                return last;
            }
            Thread.sleep(20L);
        }
        fail("等待求解任务状态超时, 最后状态: " + (last == null ? "null" : last.toString()));
        return last;
    }

    private void cleanupJob(String jobId) {
        try {
            send("DELETE", "/api/v1/solve/" + jobId, null);
            waitForStatus(jobId, node -> node.path("status").asText().equals("COMPLETED")
                            || node.path("status").asText().equals("CANCELLED")
                            || node.path("status").asText().equals("FAILED"),
                    Duration.ofSeconds(5));
        } catch (Exception ignored) {
            // 清理阶段失败不覆盖测试主断言。
        }
    }

    private SseCollector collectSseUntilTerminal(String jobId, Duration timeout) throws Exception {
        SseCollector collector = new SseCollector();
        ExecutorService reader = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "solve-sse-test-reader");
            thread.setDaemon(true);
            return thread;
        });
        Future<?> future = reader.submit(() -> {
            HttpRequest request = HttpRequest.newBuilder(uri("/api/v1/solve/" + jobId + "/events"))
                    .header("Accept", "text/event-stream")
                    .GET()
                    .build();
            HttpResponse<Stream<String>> response = httpClient.send(
                    request, HttpResponse.BodyHandlers.ofLines());
            collector.statusCode = response.statusCode();
            if (response.statusCode() != 200) {
                try (Stream<String> ignored = response.body()) {
                    return null;
                }
            }
            try (Stream<String> lines = response.body()) {
                String eventName = null;
                StringBuilder data = new StringBuilder();
                Iterator<String> iterator = lines.iterator();
                while (iterator.hasNext()) {
                    String line = iterator.next();
                    if (line.startsWith(":")) {
                        continue;
                    }
                    if (line.startsWith("event:")) {
                        eventName = line.substring("event:".length()).trim();
                    } else if (line.startsWith("data:")) {
                        if (data.length() > 0) {
                            data.append('\n');
                        }
                        String value = line.substring("data:".length());
                        if (value.startsWith(" ")) {
                            value = value.substring(1);
                        }
                        data.append(value);
                    } else if (line.isEmpty() && eventName != null) {
                        collector.events.add(new SseEvent(eventName, data.toString()));
                        boolean terminal = EVENT_COMPLETED.equals(eventName)
                                || EVENT_CANCELLED.equals(eventName)
                                || EVENT_FAILED.equals(eventName);
                        eventName = null;
                        data.setLength(0);
                        if (terminal) {
                            break;
                        }
                    }
                }
            }
            return null;
        });
        try {
            future.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            future.cancel(true);
            throw exception;
        } finally {
            reader.shutdownNow();
        }
        return collector;
    }

    private static void printLatencies(String name, List<Double> latencies) {
        double min = latencies.stream().mapToDouble(Double::doubleValue).min().orElse(0.0);
        double max = latencies.stream().mapToDouble(Double::doubleValue).max().orElse(0.0);
        double avg = latencies.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        System.out.printf("%s latency ms: min=%.2f avg=%.2f max=%.2f samples=%s%n",
                name, min, avg, max, latencies);
    }

    private static double elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000.0;
    }

    private HttpResponse<String> send(String method, String path, String body) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri(path));
        if ("POST".equals(method)) {
            builder.header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        } else if ("DELETE".equals(method)) {
            builder.DELETE();
        } else {
            builder.GET();
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private record SseEvent(String event, String data) {
    }

    private static final class SseCollector {
        private final List<SseEvent> events = new ArrayList<>();
        private int statusCode;
    }
}
