package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import com.hbr.planner.core.prob.FloatDistribution;
import com.hbr.planner.core.prob.FloatPoint;
import com.hbr.planner.server.web.BattleStateSnapshot;
import com.hbr.planner.server.web.FloatRiskReport;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** 战斗模拟接口测试。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
class SimulateControllerTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void dummyEnemySupportsNormalModeTurnByTurnSimulation() throws Exception {
        String turnBody = "{\"preOdLevel\":0,\"swaps\":[],\"actions\":[{\"memberIndex\":0,\"skillId\":-1,\"targetIndex\":-1}],\"postOdLevel\":0}";
        String body = simulationBody("NORMAL", 3, "{\"dummyDp\":10000,\"dummyHp\":50000}",
                List.of(
                        turnBody, turnBody, turnBody),
                "{\"difficulty\":40,\"targets\":1,\"bonusDmg\":0,\"damageCoeff\":1,\"modifier\":1,\"hasShield\":false}",
                "{\"hitCount\":3,\"bodyWeights\":[1,2,3,2,1],\"targetDamage\":10000,\"samples\":200}");

        HttpResponse<String> response = post("/api/v1/simulate", body);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);

        JsonNode root = objectMapper.readTree(response.body());
        JsonNode turns = root.path("turns");
        assertThat(turns.isArray()).isTrue();
        assertThat(turns.size()).isEqualTo(3);
        assertThat(turns.get(0).path("turnIndex").asInt()).isEqualTo(0);
        assertThat(turns.get(1).path("turnIndex").asInt()).isEqualTo(1);
        assertThat(turns.get(2).path("turnIndex").asInt()).isEqualTo(2);
        assertThat(turns.get(0).path("state").path("totalDamage").asDouble()).isGreaterThan(0);
        assertThat(turns.get(2).path("state").path("totalDamage").asDouble())
                .isGreaterThan(turns.get(1).path("state").path("totalDamage").asDouble());
        assertThat(turns.get(0).path("logs").isArray()).isTrue();
        assertThat(turns.get(0).path("logs")).isNotEmpty();

        BattleStateSnapshot finalState = objectMapper.treeToValue(
                root.path("finalState"), BattleStateSnapshot.class);
        assertThat(finalState.turn()).isEqualTo(3);
        assertThat(finalState.totalDamage()).isEqualTo(turns.get(2).path("state").path("totalDamage").asDouble());
        assertThat(finalState.enemyDp()).isLessThan(10000);
        assertThat(finalState.maxSingleDamage()).isGreaterThan(0);

        JsonNode score = root.path("scoreEstimate");
        assertThat(score.path("totalDmg").asDouble()).isEqualTo(finalState.totalDamage());
        assertThat(score.path("baseScore").asDouble()).isGreaterThan(0);
        assertThat(score.path("damageScore").asDouble()).isGreaterThan(0);
        assertThat(score.path("turnCoeff").asDouble()).isGreaterThan(0);
        assertThat(score.path("totalScore").asDouble()).isGreaterThan(0);

        FloatRiskReport risk = objectMapper.treeToValue(root.path("floatRisk"), FloatRiskReport.class);
        assertThat(risk.risk().expectedDamage()).isGreaterThan(0);
        assertThat(risk.risk().minDamage()).isLessThanOrEqualTo(risk.risk().maxDamage());
        assertThat(risk.risk().floorDamage90()).isBetween(
                risk.risk().minDamage(), risk.risk().maxDamage());
        assertThat(risk.risk().floorDamage95()).isBetween(
                risk.risk().minDamage(), risk.risk().maxDamage());
        assertThat(risk.risk().reachTargetProbability()).isNotNull();
        assertThat(risk.distribution()).isNotNull();
        FloatDistribution distribution = risk.distribution();
        assertThat(distribution.points()).hasSize(200);
        assertThat(distribution.variance()).isGreaterThan(0);
        assertThat(distribution.stdDev()).isCloseTo(
                Math.sqrt(distribution.variance()), within(1e-9));
        List<FloatPoint> points = distribution.points();
        assertThat(points).allMatch(point -> point.up() >= -0.1 && point.up() <= 0.1);
        assertThat(points.getFirst().survivalProb()).isGreaterThanOrEqualTo(
                points.getLast().survivalProb());
    }

    @Test
    void realEnemySupportsExModeSimulation() throws Exception {
        String turnBody = "{\"preOdLevel\":0,\"swaps\":[],\"actions\":[{\"memberIndex\":0,\"skillId\":-1,\"targetIndex\":-1}],\"postOdLevel\":0}";
        String body = simulationBody("EX", 2, """
                {"enemyLabel":"AbyssKnockerFerocious_scoreattack_a"}
                """, List.of(turnBody, turnBody),
                "{\"difficulty\":60,\"targets\":2,\"bonusDmg\":100,\"damageCoeff\":1.2,\"modifier\":1.1,\"hasShield\":true}",
                "{\"hitCount\":2,\"bodyWeights\":[1,1,2,1,1],\"samples\":50}");

        HttpResponse<String> response = post("/api/v1/simulate", body);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);

        JsonNode root = objectMapper.readTree(response.body());
        assertThat(root.path("turns").size()).isEqualTo(2);
        BattleStateSnapshot finalState = objectMapper.treeToValue(
                root.path("finalState"), BattleStateSnapshot.class);
        assertThat(finalState.turn()).isEqualTo(2);
        assertThat(finalState.turnKind()).isNotBlank();
        assertThat(finalState.totalDamage()).isGreaterThan(0);
        assertThat(finalState.enemyDp() + finalState.enemyHp()).isGreaterThan(0);

        JsonNode score = root.path("scoreEstimate");
        assertThat(score.path("totalDmg").asDouble()).isEqualTo(finalState.totalDamage() * 2 + 100);
        assertThat(score.path("baseScore").asDouble()).isEqualTo(100000.0);
        assertThat(score.path("damageScore").asDouble())
                .isCloseTo(score.path("totalDmg").asDouble() * 1.2 / 10000.0, within(1e-6));
        assertThat(score.path("shieldScore").asDouble()).isZero();
        assertThat(score.path("turnCoeff").asDouble()).isEqualTo(2.0);
        assertThat(score.path("modifier").asDouble()).isEqualTo(1.1);
        assertThat(score.path("totalScore").asDouble()).isGreaterThan(0);

        FloatRiskReport risk = objectMapper.treeToValue(root.path("floatRisk"), FloatRiskReport.class);
        assertThat(risk.risk().expectedDamage()).isGreaterThan(0);
        assertThat(risk.distribution()).isNotNull();
        assertThat(risk.distribution().points()).hasSize(50);
    }

    @Test
    void rejectsTooManyTurnsAndTooManyActionsInOneTurn() throws Exception {
        List<String> tooManyTurns = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            tooManyTurns.add("{\"actions\":[{\"memberIndex\":0,\"skillId\":-1,\"targetIndex\":-1}]}");
        }
        HttpResponse<String> overMaxTurns = post("/api/v1/simulate",
                simulationBody("NORMAL", 3, "{\"dummyDp\":10000,\"dummyHp\":50000}",
                        tooManyTurns, null, null));
        assertThat(overMaxTurns.statusCode()).isEqualTo(400);

        List<String> tooManyActions = new ArrayList<>();
        for (int index = 0; index < 4; index++) {
            tooManyActions.add("{\"memberIndex\":0,\"skillId\":-1,\"targetIndex\":-1}");
        }
        HttpResponse<String> overActionLimit = post("/api/v1/simulate",
                simulationBody("NORMAL", 3, "{\"dummyDp\":10000,\"dummyHp\":50000}",
                        List.of("{\"actions\":[" + String.join(",", tooManyActions) + "]}"), null, null));
        assertThat(overActionLimit.statusCode()).isEqualTo(400);
    }

    @Test
    void rejectsMissingOrNegativeMemberStats() throws Exception {
        var missingStat = objectMapper.readTree(simulationBody("NORMAL", 3,
                "{\"dummyDp\":10000,\"dummyHp\":50000}",
                List.of("{\"actions\":[{\"memberIndex\":0,\"skillId\":-1,\"targetIndex\":-1}]}"),
                null, null));
        ((tools.jackson.databind.node.ObjectNode) missingStat.path("setup").path("party").get(0))
                .remove("hp");
        HttpResponse<String> missingResponse = post("/api/v1/simulate",
                objectMapper.writeValueAsString(missingStat));
        assertThat(missingResponse.statusCode()).isEqualTo(400);

        var negativeStat = objectMapper.readTree(simulationBody("NORMAL", 3,
                "{\"dummyDp\":10000,\"dummyHp\":50000}",
                List.of("{\"actions\":[{\"memberIndex\":0,\"skillId\":-1,\"targetIndex\":-1}]}"),
                null, null));
        ((tools.jackson.databind.node.ObjectNode) negativeStat.path("setup").path("party").get(0))
                .put("str", -10);
        HttpResponse<String> negativeResponse = post("/api/v1/simulate",
                objectMapper.writeValueAsString(negativeStat));
        assertThat(negativeResponse.statusCode()).isEqualTo(400);
    }

    @Test
    void configuredMemberWithEmptyPlaceholderSlotSimulatesCleanly() throws Exception {
        var root = objectMapper.readTree(simulationBody("NORMAL", 2,
                "{\"dummyDp\":10000,\"dummyHp\":50000}",
                List.of("{\"actions\":[{\"memberIndex\":0,\"skillId\":-1,\"targetIndex\":-1}]}"),
                null, null));
        var party = (tools.jackson.databind.node.ArrayNode) root.path("setup").path("party");
        var placeholder = party.addObject();
        placeholder.put("index", 1);
        placeholder.put("styleId", 0);

        HttpResponse<String> response = post("/api/v1/simulate",
                objectMapper.writeValueAsString(root));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
    }

    private String simulationBody(String mode, int maxTurns, String enemy,
            List<String> turns, String scoreOptions, String floatOptions) {
        var root = objectMapper.createObjectNode();
        var setup = root.putObject("setup");
        setup.put("mode", mode);
        setup.put("maxTurns", maxTurns);
        var party = setup.putArray("party");
        var member = party.addObject();
        member.put("index", 0);
        member.put("styleId", 1001103);
        member.put("characterLabel", "RKayamori");
        member.put("limitBreak", 2);
        member.put("skillLevel", 10);
        member.put("str", 300);
        member.put("dex", 300);
        member.put("vit", 300);
        member.put("spr", 300);
        member.put("intel", 300);
        member.put("luck", 300);
        member.put("dp", 3000);
        member.put("hp", 1000);
        setup.set("enemy", objectMapper.readTree(enemy));
        var turnArray = root.putArray("turns");
        for (String turn : turns) {
            turnArray.add(objectMapper.readTree(turn));
        }
        if (scoreOptions != null) {
            root.set("scoreOptions", objectMapper.readTree(scoreOptions));
        }
        if (floatOptions != null) {
            root.set("floatProbOptions", objectMapper.readTree(floatOptions));
        }
        return objectMapper.writeValueAsString(root);
    }

    private HttpResponse<String> post(String path, String json) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
        return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
