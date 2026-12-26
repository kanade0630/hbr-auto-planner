package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.server.battle.AvailableSkillDto;
import com.hbr.planner.server.web.CalcStatsResponse;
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
import tools.jackson.databind.ObjectMapper;

/** 目录索引与白值计算接口测试。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
class CatalogAndCalcControllerTest {

    @LocalServerPort
    private int port;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void catalogIndexReturnsCompiledMasterData() throws Exception {
        HttpResponse<String> response = get("/api/v1/catalog/index");
        assertThat(response.statusCode()).isEqualTo(200);

        CatalogIndexResponse catalog = objectMapper.readValue(response.body(), CatalogIndexResponse.class);
        assertThat(catalog.styles()).isNotEmpty();
        assertThat(catalog.skills()).isNotEmpty();
        assertThat(catalog.enemies()).isNotEmpty();
        assertThat(catalog.styles()).allMatch(item -> item.category().equals("style"));
        assertThat(catalog.skills()).allMatch(item -> item.category().equals("skill"));
        assertThat(catalog.enemies()).allMatch(item -> item.category().equals("enemy"));
    }

    @Test
    void sixMemberPartyCalculatesRealStylesEquipmentOverridesAndSkillSources() throws Exception {
        List<Integer> styleIds = List.of(1001103, 1001203, 1001303, 1001503, 1001104, 1002203);
        List<String> characterLabels = List.of(
                "RKayamori", "YIzumi", "MAikawa", "KAsakura", "RKayamori", "IMinase");
        List<Integer> overrides = List.of(100, 200, 300, 400, 500, 600);
        List<Integer> accessories = List.of(5004001, 5004002, 5004003, 5004004, 5004005, 5004006);
        List<Integer> boosters = List.of(86000101, 86000102, 86000103, 86000104, 86000105, 86000201);
        List<Integer> chips = List.of(87001001, 87001002, 87001003, 87001004, 87001005, 87001006);
        List<Integer> skillIds = List.of(46001104, 46001203, 46001305, 46001503, 46001106, 46002203);
        List<String> expectedSources = List.of("STYLE", "STYLE", "STYLE", "STYLE", "STYLE", "STYLE");
        List<String> bodyParts = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            int value = overrides.get(index);
            bodyParts.add("""
                    {
                      "index": %d,
                      "styleId": %d,
                      "characterLabel": "%s",
                      "level": 100,
                      "limitBreak": 2,
                      "skillLevel": 10,
                      "skillIds": [%d],
                      "accessoryIds": [%d],
                      "boosterId": %d,
                      "chipIds": [%d],
                      "ring": true,
                      "silverNecklace": true,
                      "hpEarring": true,
                      "hitCount": 3,
                      "useFullAbilityTree": true,
                      "abilityTreeBonusOverride": {
                        "str": 10, "dex": 11, "vit": 12, "spr": 13, "intel": 14, "luck": 15
                      },
                      "limitBreakBonusOverride": {
                        "str": 1, "dex": 2, "vit": 3, "spr": 4, "intel": 5, "luck": 6
                      },
                      "reinforcementBonus": {
                        "str": 2, "dex": 3, "vit": 4, "spr": 5, "intel": 6, "luck": 7
                      },
                      "reincarnationBonus": {
                        "str": 3, "dex": 4, "vit": 5, "spr": 6, "intel": 7, "luck": 8
                      },
                      "overrides": {
                        "str": %d, "dex": %d, "vit": %d, "spr": %d, "intel": %d, "luck": %d,
                        "dp": %d, "hp": %d
                      }
                    }
                    """.formatted(index, styleIds.get(index), characterLabels.get(index),
                    skillIds.get(index), accessories.get(index), boosters.get(index), chips.get(index),
                    value + 1, value + 2, value + 3, value + 4, value + 5, value + 6,
                    value + 1000, value + 2000));
        }

        String body = "{\"party\":[" + String.join(",", bodyParts) + "]}";
        HttpResponse<String> response = post("/api/v1/calc/stats", body);
        assertThat(response.statusCode()).isEqualTo(200);

        CalcStatsResponse result = objectMapper.readValue(response.body(), CalcStatsResponse.class);
        assertThat(result.members()).hasSize(6);
        for (int index = 0; index < 6; index++) {
            var member = result.members().get(index);
            assertThat(member.index()).isEqualTo(index);
            assertThat(member.styleId()).isEqualTo(styleIds.get(index));
            assertThat(member.finalStats().str()).isEqualTo(overrides.get(index) + 1);
            assertThat(member.finalStats().dex()).isEqualTo(overrides.get(index) + 2);
            assertThat(member.finalStats().vit()).isEqualTo(overrides.get(index) + 3);
            assertThat(member.finalStats().spr()).isEqualTo(overrides.get(index) + 4);
            assertThat(member.finalStats().intel()).isEqualTo(overrides.get(index) + 5);
            assertThat(member.finalStats().luck()).isEqualTo(overrides.get(index) + 6);
            assertThat(member.finalDp()).isEqualTo(overrides.get(index) + 1000);
            assertThat(member.finalHp()).isEqualTo(overrides.get(index) + 2000);
            assertThat(member.computedStats().str()).isPositive();
            assertThat(member.biases()).isNotNull();
            assertThat(member.availableSkills()).isNotEmpty();
            assertThat(member.availableSkills().stream().map(AvailableSkillDto::source).toList())
                    .contains(expectedSources.get(index));
            assertThat(member.availableSkills()).anyMatch(skill -> skill.source().equals("ORB"));
        }
        assertThat(result.members().stream()
                .flatMap(member -> member.availableSkills().stream())
                .map(AvailableSkillDto::source))
                .contains("MASTER", "ORB", "STYLE");
    }

    @Test
    void calcRejectsInvalidArgumentsAndUnknownStyle() throws Exception {
        HttpResponse<String> invalidParty = post("/api/v1/calc/stats", "{\"party\":[]}");
        assertThat(invalidParty.statusCode()).isEqualTo(400);

        HttpResponse<String> malformed = post("/api/v1/calc/stats", "{");
        assertThat(malformed.statusCode()).isEqualTo(400);

        HttpResponse<String> unknownStyle = post("/api/v1/calc/stats",
                "{\"party\":[{\"styleId\":999999999}]}");
        assertThat(unknownStyle.statusCode()).isEqualTo(404);
    }

    @Test
    void abilityTreeDpBonusAppliesOnlyWhenFullAbilityTreeEnabledWithoutOverride() throws Exception {
        String fullTreeBody = """
                {"party":[{
                  "styleId": 1001103,
                  "characterLabel": "RKayamori",
                  "level": 100,
                  "limitBreak": 0,
                  "useFullAbilityTree": true
                }]}
                """;
        String noTreeBody = """
                {"party":[{
                  "styleId": 1001103,
                  "characterLabel": "RKayamori",
                  "level": 100,
                  "limitBreak": 0,
                  "useFullAbilityTree": false
                }]}
                """;
        String overrideBody = """
                {"party":[{
                  "styleId": 1001103,
                  "characterLabel": "RKayamori",
                  "level": 100,
                  "limitBreak": 0,
                  "useFullAbilityTree": true,
                  "abilityTreeBonusOverride": {
                    "str": 10, "dex": 11, "vit": 12, "spr": 13, "intel": 14, "luck": 15
                  }
                }]}
                """;

        HttpResponse<String> fullTreeResponse = post("/api/v1/calc/stats", fullTreeBody);
        assertThat(fullTreeResponse.statusCode()).as(fullTreeResponse.body()).isEqualTo(200);
        HttpResponse<String> noTreeResponse = post("/api/v1/calc/stats", noTreeBody);
        assertThat(noTreeResponse.statusCode()).as(noTreeResponse.body()).isEqualTo(200);
        HttpResponse<String> overrideResponse = post("/api/v1/calc/stats", overrideBody);
        assertThat(overrideResponse.statusCode()).as(overrideResponse.body()).isEqualTo(200);

        var fullTree = objectMapper.readValue(fullTreeResponse.body(), CalcStatsResponse.class)
                .members().getFirst();
        var noTree = objectMapper.readValue(noTreeResponse.body(), CalcStatsResponse.class)
                .members().getFirst();
        var override = objectMapper.readValue(overrideResponse.body(), CalcStatsResponse.class)
                .members().getFirst();

        // 风格 1001103 的能力树 DP 合计为 200，且没有 HP 加成。
        assertThat(fullTree.computedDp()).isEqualTo(noTree.computedDp() + 200.0);
        assertThat(fullTree.finalDp()).isEqualTo(noTree.finalDp() + 200.0);
        assertThat(fullTree.computedHp()).isEqualTo(noTree.computedHp());
        assertThat(fullTree.finalHp()).isEqualTo(noTree.finalHp());
        // 手动覆盖能力树加成时，不再叠加能力树的 DP/HP 合计。
        assertThat(override.computedDp()).isEqualTo(noTree.computedDp());
        assertThat(override.finalDp()).isEqualTo(noTree.finalDp());
        assertThat(override.computedHp()).isEqualTo(noTree.computedHp());
        assertThat(override.finalHp()).isEqualTo(noTree.finalHp());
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

    private String baseUrl() {
        return "http://localhost:" + port;
    }
}
