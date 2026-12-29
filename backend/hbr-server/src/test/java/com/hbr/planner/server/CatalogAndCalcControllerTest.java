package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.server.battle.AvailableSkillDto;
import com.hbr.planner.server.web.CalcStatsResponse;
import com.hbr.planner.server.web.CatalogAccessoryDto;
import com.hbr.planner.server.web.CatalogCharacterGroupDto;
import com.hbr.planner.server.web.CatalogGrowthResponse;
import com.hbr.planner.server.web.CatalogLatentAbilityDto;
import com.hbr.planner.server.web.CatalogRoleAbilityDto;
import com.hbr.planner.server.web.CatalogScoreAttackBattleDto;
import com.hbr.planner.server.web.CatalogScoreAttackDto;
import com.hbr.planner.server.web.CatalogScoreAttackRuleDto;
import com.hbr.planner.server.web.CatalogScoreAttacksResponse;
import com.hbr.planner.server.web.CatalogStyleItemDto;
import com.hbr.planner.server.web.CatalogTeamGroupDto;
import com.hbr.planner.server.web.CatalogTeamsResponse;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
    void catalogTeamsGroupsCharactersAndSortsStylesByTierAndIdDesc() throws Exception {
        HttpResponse<String> indexResponse = get("/api/v1/catalog/index");
        assertThat(indexResponse.statusCode()).isEqualTo(200);
        CatalogIndexResponse index = objectMapper.readValue(indexResponse.body(), CatalogIndexResponse.class);

        HttpResponse<String> response = get("/api/v1/catalog/teams");
        assertThat(response.statusCode()).isEqualTo(200);

        CatalogTeamsResponse teamsResponse = objectMapper.readValue(response.body(), CatalogTeamsResponse.class);
        assertThat(teamsResponse.teams().stream().map(CatalogTeamGroupDto::team).toList())
                .containsExactly("31A", "31B", "31C", "31D", "31E", "31F", "31X", "30G",
                        "司令部", "19A", "Angel Beats", "PERSONA5R");

        int totalStyles = 0;
        for (CatalogTeamGroupDto team : teamsResponse.teams()) {
            assertThat(team.characters()).as("部队 %s 应包含至少一个角色", team.team()).isNotEmpty();
            for (CatalogCharacterGroupDto character : team.characters()) {
                List<CatalogStyleItemDto> styles = character.styles();
                assertThat(styles).as("角色 %s 应包含至少一个风格", character.characterLabel()).isNotEmpty();
                totalStyles += styles.size();

                for (int i = 0; i < styles.size(); i++) {
                    CatalogStyleItemDto current = styles.get(i);
                    assertThat(current.tier()).isNotBlank();
                    assertThat(current.role()).isNotBlank();
                    assertThat(current.weaponType()).isNotBlank();

                    if (i > 0) {
                        CatalogStyleItemDto previous = styles.get(i - 1);
                        int prevRank = tierRank(previous.tier());
                        int currRank = tierRank(current.tier());
                        assertThat(currRank)
                                .as("角色 %s 风格稀有度顺序应为 SSR -> SS -> S -> A", character.characterLabel())
                                .isGreaterThanOrEqualTo(prevRank);
                        if (currRank == prevRank) {
                            assertThat(current.id())
                                    .as("角色 %s 同稀有度风格应按 ID 降序排列", character.characterLabel())
                                    .isLessThan(previous.id());
                        }
                    }
                }
            }
        }

        assertThat(totalStyles).isEqualTo(index.styles().size());
    }

    @Test
    void catalogScoreAttacksReturnsSortedTreeWithResolvedStatsAndDeduplicatedExRules() throws Exception {
        HttpResponse<String> response = get("/api/v1/catalog/score-attacks");
        assertThat(response.statusCode()).isEqualTo(200);

        CatalogScoreAttacksResponse catalog = objectMapper.readValue(
                response.body(), CatalogScoreAttacksResponse.class);
        assertThat(catalog.scoreAttacks()).hasSize(108);
        assertThat(catalog.scoreAttacks().getFirst().id()).isEqualTo(145000108);

        CatalogScoreAttackDto sa108 = catalog.scoreAttacks().getFirst();
        assertThat(sa108.hasEx()).isTrue();
        assertThat(sa108.maxRules()).isEqualTo(1);
        assertThat(sa108.battles()).isNotEmpty();

        CatalogScoreAttackBattleDto exBattle = sa108.battles().getFirst();
        assertThat(exBattle.label()).isEqualTo("Battle.Scoreattack108_EX");
        assertThat(exBattle.ex()).isTrue();

        CatalogScoreAttackBattleDto diff40 = sa108.battles().get(1);
        assertThat(diff40.label()).isEqualTo("scoreAttackBattle_40_108");
        assertThat(diff40.difficulty()).isEqualTo(40);
        assertThat(diff40.enemies()).hasSize(1);
        assertThat(diff40.enemies().getFirst().dp()).isEqualTo(20_000_000L);
        assertThat(diff40.enemies().getFirst().hp()).isEqualTo(200_000_000L);
        assertThat(diff40.enemies().getFirst().paramBorder()).isEqualTo(800);
        assertThat(diff40.enemies().getFirst().atkRate()).isEqualTo(3.5);

        List<CatalogScoreAttackRuleDto> exRules = sa108.rules().stream()
                .filter(CatalogScoreAttackRuleDto::ex)
                .toList();
        List<CatalogScoreAttackRuleDto> normalRules = sa108.rules().stream()
                .filter(rule -> !rule.ex())
                .toList();
        assertThat(exRules).hasSize(4);
        assertThat(exRules).allMatch(rule -> rule.aliasIds().size() == 2);
        assertThat(normalRules).hasSize(6);
        assertThat(normalRules).allMatch(rule ->
                !rule.nameZh().isBlank() && !rule.descriptionZh().isBlank()
                        && rule.nameZh().length() <= rule.descriptionZh().length());

        CatalogScoreAttackDto sa107 = catalog.scoreAttacks().stream()
                .filter(item -> item.id() == 145000107)
                .findFirst()
                .orElseThrow();
        CatalogScoreAttackBattleDto sa107Diff40 = sa107.battles().stream()
                .filter(battle -> "scoreAttackBattle_40_107".equals(battle.label()))
                .findFirst()
                .orElseThrow();
        assertThat(sa107Diff40.enemies()).hasSize(2);
        assertThat(sa107Diff40.enemies().get(0).slotIndex()).isEqualTo(0);
        assertThat(sa107Diff40.enemies().get(1).slotIndex()).isEqualTo(1);
        assertThat(sa107Diff40.enemies().get(0).dp()).isEqualTo(6_500_000L);
        assertThat(sa107Diff40.enemies().get(1).hp()).isEqualTo(171_000_000L);
        assertThat(sa107Diff40.enemies().get(1).paramBorder()).isEqualTo(800);
        assertThat(sa107Diff40.enemies().get(1).atkRate()).isEqualTo(3.5);
    }

    private static int tierRank(String tier) {
        return switch (tier.toUpperCase(Locale.ROOT)) {
            case "SSR" -> 0;
            case "SS" -> 1;
            case "S" -> 2;
            case "A" -> 3;
            default -> 4;
        };
    }

    @Test
    void sixMemberPartyUsesDirectStatsAndExposesAllSkillSources() throws Exception {
        List<Integer> styleIds = List.of(1001103, 1001203, 1001303, 1001503, 1001104, 1002203);
        List<String> characterLabels = List.of(
                "RKayamori", "YIzumi", "MAikawa", "KAsakura", "RKayamori", "IMinase");
        List<Integer> baseValues = List.of(100, 200, 300, 400, 500, 600);
        List<Integer> skillIds = List.of(46001104, 46001203, 46001305, 46001503, 46001106, 46002203);
        List<String> bodyParts = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            int value = baseValues.get(index);
            bodyParts.add("""
                    {
                      "index": %d,
                      "styleId": %d,
                      "characterLabel": "%s",
                      "limitBreak": 2,
                      "skillLevel": 10,
                      "skillIds": [%d],
                      "ring": true,
                      "silverNecklace": true,
                      "hpEarring": true,
                      "hitCount": 3,
                      "str": %d,
                      "dex": %d,
                      "vit": %d,
                      "spr": %d,
                      "intel": %d,
                      "luck": %d,
                      "dp": %d,
                      "hp": %d
                    }
                    """.formatted(index, styleIds.get(index), characterLabels.get(index),
                    skillIds.get(index),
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
            int value = baseValues.get(index);
            assertThat(member.index()).isEqualTo(index);
            assertThat(member.styleId()).isEqualTo(styleIds.get(index));
            assertThat(member.finalStats().str()).isEqualTo(value + 1);
            assertThat(member.finalStats().dex()).isEqualTo(value + 2);
            assertThat(member.finalStats().vit()).isEqualTo(value + 3);
            assertThat(member.finalStats().spr()).isEqualTo(value + 4);
            assertThat(member.finalStats().intel()).isEqualTo(value + 5);
            assertThat(member.finalStats().luck()).isEqualTo(value + 6);
            assertThat(member.finalDp()).isEqualTo(value + 1000.0);
            assertThat(member.finalHp()).isEqualTo(value + 2000.0);
            assertThat(member.biases()).isNotNull();
            assertThat(member.biases().hpBias()).isEqualTo((2.0 * (value + 1) + (value + 2)) / 3.0);
            assertThat(member.availableSkills()).isNotEmpty();
            assertThat(member.availableSkills().stream().map(AvailableSkillDto::source).toList())
                    .contains("STYLE", "ORB");
        }
        assertThat(result.members().stream()
                .flatMap(member -> member.availableSkills().stream())
                .map(AvailableSkillDto::source))
                .contains("MASTER", "ORB", "STYLE");
    }

    @Test
    void styleIdOnlyReturnsCharacterAndSkillsWithNullStatsAndBiases() throws Exception {
        HttpResponse<String> response = post("/api/v1/calc/stats", "{\"party\":[{\"styleId\":1001103}]}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);

        CalcStatsResponse result = objectMapper.readValue(response.body(), CalcStatsResponse.class);
        assertThat(result.members()).hasSize(1);
        var member = result.members().getFirst();
        assertThat(member.styleId()).isEqualTo(1001103);
        assertThat(member.characterLabel()).isNotBlank();
        assertThat(member.finalStats()).isNull();
        assertThat(member.finalDp()).isNull();
        assertThat(member.finalHp()).isNull();
        assertThat(member.biases()).isNull();
        assertThat(member.availableSkills()).isNotEmpty();
        assertThat(member.availableSkills().stream().map(AvailableSkillDto::source).toList())
                .contains("STYLE", "ORB");
    }

    @Test
    void availableSkillsIncludeNonRestrictedAndGeneralizedSkillsFromOtherStyles() throws Exception {
        HttpResponse<String> response = post("/api/v1/calc/stats", "{\"party\":[{\"styleId\":1001103}]}");
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);

        CalcStatsResponse result = objectMapper.readValue(response.body(), CalcStatsResponse.class);
        var skillsById = result.members().getFirst().availableSkills().stream()
                .collect(java.util.stream.Collectors.toMap(AvailableSkillDto::id, skill -> skill));

        // 同角色未通用化其他风格的非专属小技能（A/SS/SSR）均应以 GENERALIZED 来源开放。
        assertThat(skillsById).containsKeys(46001102, 46001108, 46001116);
        assertThat(skillsById.get(46001102).source()).isEqualTo("GENERALIZED");
        assertThat(skillsById.get(46001108).source()).isEqualTo("GENERALIZED");
        assertThat(skillsById.get(46001116).source()).isEqualTo("GENERALIZED");

        // 同角色已通用化风格（1001104）的专属技能应以 GENERALIZED 来源开放。
        assertThat(skillsById).containsKey(46001107);
        assertThat(skillsById.get(46001107).source()).isEqualTo("GENERALIZED");

        // 同角色未通用化风格的专属技能不应开放。
        assertThat(skillsById).doesNotContainKeys(46001109, 46001113);
    }

    @Test
    void catalogGrowthReturnsAccessoriesSupportLatentAndRoleAbilities() throws Exception {
        HttpResponse<String> response = get("/api/v1/catalog/growth");
        assertThat(response.statusCode()).isEqualTo(200);

        CatalogGrowthResponse growth = objectMapper.readValue(response.body(), CatalogGrowthResponse.class);
        assertThat(growth.accessories()).isNotEmpty();
        assertThat(growth.supportSkills()).isNotEmpty();
        assertThat(growth.latentAbilities()).isNotEmpty();
        assertThat(growth.roleAbilities()).isNotEmpty();

        CatalogAccessoryDto driveEarring = growth.accessories().stream()
                .filter(a -> a.id() == 5021003)
                .findFirst()
                .orElseThrow();
        assertThat(driveEarring.driveEarring()).isTrue();
        assertThat(driveEarring.highestRandomPassiveName()).isNotBlank();

        CatalogAccessoryDto limiterOrb = growth.accessories().stream()
                .filter(a -> a.id() == 5004019)
                .findFirst()
                .orElseThrow();
        assertThat(limiterOrb.hasForceOneDamage()).isTrue();
        assertThat(limiterOrb.orbSkillNames()).isNotEmpty();

        CatalogRoleAbilityDto naruse = growth.roleAbilities().stream()
                .filter(r -> "RoleAbility.HNaruse03.1".equals(r.label()))
                .findFirst()
                .orElseThrow();
        assertThat(naruse.selectableElements()).containsExactly("Thunder", "Light", "Dark");
        assertThat(naruse.activatable()).isFalse();
        assertThat(naruse.supportedInSimulator()).isTrue();

        CatalogRoleAbilityDto tsukishiro = growth.roleAbilities().stream()
                .filter(r -> "RoleAbility.MTsukishiro08.1".equals(r.label()))
                .findFirst()
                .orElseThrow();
        assertThat(tsukishiro.activatable()).isTrue();
        assertThat(tsukishiro.supportedInSimulator()).isTrue();

        CatalogRoleAbilityDto tezuka = growth.roleAbilities().stream()
                .filter(r -> "RoleAbility.STezuka03.1".equals(r.label()))
                .findFirst()
                .orElseThrow();
        assertThat(tezuka.activatable()).isTrue();
        assertThat(tezuka.supportedInSimulator()).isFalse();
    }

    @Test
    void calcStatsExposesV2P0MemberMetadata() throws Exception {
        String body = """
                {
                  "party": [{
                    "index": 0,
                    "styleId": 1004208,
                    "accessoryIds": [5004019],
                    "odEarringPercent": 15.0,
                    "breakNecklace": true
                  }]
                }
                """;
        HttpResponse<String> response = post("/api/v1/calc/stats", body);
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);

        CalcStatsResponse result = objectMapper.readValue(response.body(), CalcStatsResponse.class);
        var member = result.members().getFirst();
        assertThat(member.resonanceLabel()).isNotNull();
        assertThat(member.availableMasterPassives()).isNotNull();
        assertThat(member.availableLatentAbilities()).isNotEmpty();
        assertThat(member.availableLatentAbilities().getFirst().recommended()).isTrue();
        // 校验推荐项全部位于通用项之前
        boolean seenNonRecommended = false;
        for (CatalogLatentAbilityDto item : member.availableLatentAbilities()) {
            if (!item.recommended()) {
                seenNonRecommended = true;
            } else {
                assertThat(seenNonRecommended)
                        .as("推荐潜能能力必须全部排在通用潜能能力之前")
                        .isFalse();
            }
        }
        assertThat(member.roleAbility()).isNotNull();
        assertThat(member.roleAbility().label()).isEqualTo("RoleAbility.MTsukishiro08.1");
        assertThat(member.hasDamageLimiterOrb()).isTrue();
    }

    @Test
    void calcRejectsNegativeStat() throws Exception {
        HttpResponse<String> negativeStat = post("/api/v1/calc/stats",
                "{\"party\":[{\"styleId\":1001103,\"str\":-1}]}");
        assertThat(negativeStat.statusCode()).isEqualTo(400);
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
