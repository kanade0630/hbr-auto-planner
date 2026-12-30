package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.server.battle.BattleContextAssembler;
import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.server.battle.EnemySetupRequest;
import com.hbr.planner.server.battle.PartyMemberRequest;
import com.hbr.planner.server.solve.SolveCandidateDto;
import com.hbr.planner.server.web.BattleStateSnapshot;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.solver.PinnedAction;
import com.hbr.planner.solver.PinnedTurn;
import com.hbr.planner.solver.SolveCandidate;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** P3 服务端后续修复测试：饰品固定被动去重、排轴候选职能能力透传、快照 P2/P3 状态字段序列化。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
class ServerP3FollowupTest {

    @LocalServerPort
    private int port;

    @Autowired
    private BattleContextAssembler assembler;

    @Autowired
    private ObjectMapper objectMapper;

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @Test
    void duplicateAccessoryFixedPassivesAreDeduplicatedById() {
        // 5025007 光辉古代项链带有 3 条固定被动（57005513, 57008004, 57008005）
        PartyMemberRequest duplicated = baseMember(List.of(5025007, 5025007));
        BattleContext context = assembler.assemble(singleMemberSetup(duplicated));
        List<CompiledPassive> passives = context.party().getFirst().passives();

        assertThat(passives.stream().filter(p -> p.id() == 57005513)).hasSize(1);
        assertThat(passives.stream().filter(p -> p.id() == 57008004)).hasSize(1);
        assertThat(passives.stream().filter(p -> p.id() == 57008005)).hasSize(1);
    }

    @Test
    void solveCandidateDtoPreservesRoleAbilityActivations() {
        TurnDecision decision = new TurnDecision(0, List.of(), List.of(), 0, List.of(1));
        SolveCandidate candidate = new SolveCandidate(
                1, 100.0, 200.0, 150.0, 300.0, 1,
                List.of(decision), List.of(), null, null);

        SolveCandidateDto dto = SolveCandidateDto.from(candidate);

        assertThat(dto.decisions()).hasSize(1);
        assertThat(dto.decisions().getFirst().roleAbilityActivations()).containsExactly(1);
    }

    @Test
    void battleStateSnapshotAndSimulateResponseExposeP2P3Fields() throws Exception {
        BattleContext context = assembler.assemble(singleMemberSetup(baseMember(List.of())));
        BattleRuntimeState initial = new BattleSimulator().initialState(context);
        MutableBattleState mutable = initial.toMutable();
        mutable.setFireMark(0, 1);
        mutable.setIceMark(0, 2);
        mutable.setLightMark(0, 3);
        mutable.setThunderMark(0, 4);
        mutable.setDarkMark(0, 5);
        mutable.setReinforcedMode(0, true, "Fire");
        mutable.setDivineMightMode(0, true);
        mutable.setEnemyAlive(1, true);
        mutable.setEnemyLabel(1, "SubEnemy");
        mutable.setEnemyBarIndex(1, 2);
        mutable.setEnemyDp(1, 1234.0);
        mutable.setEnemyHp(1, 5678.0);
        mutable.setEnemyBreakRate(1, 250.0);
        mutable.setEnemyBroken(1, true);
        mutable.setEnemyElementShieldRemaining(1, 3);
        mutable.setEnemyInscriptionDamage(0, 999.0);
        mutable.setEnemyInscriptionHits(0, 7);
        mutable.setSynchroGauge(150.0);
        mutable.setSynchroBurstActive(true);
        mutable.setSynchroFullOdGranted(true);
        mutable.setSynchroBacklineActionUnlocked(true);
        BattleRuntimeState state = mutable.freeze();

        BattleStateSnapshot snapshot = BattleStateSnapshot.from(state);
        String snapshotJson = objectMapper.writeValueAsString(snapshot);
        JsonNode node = objectMapper.readTree(snapshotJson);

        assertThat(node.path("fireMark").get(0).asInt()).isEqualTo(1);
        assertThat(node.path("iceMark").get(0).asInt()).isEqualTo(2);
        assertThat(node.path("lightMark").get(0).asInt()).isEqualTo(3);
        assertThat(node.path("thunderMark").get(0).asInt()).isEqualTo(4);
        assertThat(node.path("darkMark").get(0).asInt()).isEqualTo(5);
        assertThat(node.path("reinforcedMode").get(0).asBoolean()).isTrue();
        assertThat(node.path("reinforcedElement").get(0).asString()).isEqualTo("Fire");
        assertThat(node.path("divineMightMode").get(0).asBoolean()).isTrue();
        assertThat(node.path("enemyAlive").get(1).asBoolean()).isTrue();
        assertThat(node.path("enemyLabels").get(1).asString()).isEqualTo("SubEnemy");
        assertThat(node.path("enemyBarIndices").get(1).asInt()).isEqualTo(2);
        assertThat(node.path("enemyDps").get(1).asDouble()).isEqualTo(1234.0);
        assertThat(node.path("enemyHps").get(1).asDouble()).isEqualTo(5678.0);
        assertThat(node.path("enemyBreakRates").get(1).asDouble()).isEqualTo(250.0);
        assertThat(node.path("enemyBrokens").get(1).asBoolean()).isTrue();
        assertThat(node.path("enemyElementShieldRemainings").get(1).asInt()).isEqualTo(3);
        assertThat(node.path("enemyInscriptionDamages").get(0).asDouble()).isEqualTo(999.0);
        assertThat(node.path("enemyInscriptionHits").get(0).asInt()).isEqualTo(7);
        assertThat(node.path("synchroGauge").asDouble()).isEqualTo(150.0);
        assertThat(node.path("synchroBurstActive").asBoolean()).isTrue();
        assertThat(node.path("synchroFullOdGranted").asBoolean()).isTrue();
        assertThat(node.path("synchroBacklineActionUnlocked").asBoolean()).isTrue();

        // 验证 /api/v1/simulate 接口 JSON 包含新增字段且能反序列化回 BattleStateSnapshot
        String body = """
                {
                  "setup": {
                    "mode": "NORMAL",
                    "maxTurns": 2,
                    "party": [{
                      "index": 0, "styleId": 1001103, "characterLabel": "RKayamori",
                      "limitBreak": 2, "skillLevel": 10,
                      "str": 300, "dex": 300, "vit": 300, "spr": 300, "intel": 300, "luck": 300,
                      "dp": 3000, "hp": 1000
                    }],
                    "enemy": {"dummyDp": 10000, "dummyHp": 50000}
                  },
                  "turns": [{
                    "preOdLevel": 0,
                    "swaps": [],
                    "actions": [{"memberIndex": 0, "skillId": -1, "targetIndex": -1}],
                    "postOdLevel": 0
                  }]
                }
                """;
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/v1/simulate"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);

        JsonNode finalStateNode = objectMapper.readTree(response.body()).path("finalState");
        assertThat(finalStateNode.has("lightMark")).isTrue();
        assertThat(finalStateNode.has("thunderMark")).isTrue();
        assertThat(finalStateNode.has("darkMark")).isTrue();
        assertThat(finalStateNode.has("reinforcedMode")).isTrue();
        assertThat(finalStateNode.has("reinforcedElement")).isTrue();
        assertThat(finalStateNode.has("divineMightMode")).isTrue();
        assertThat(finalStateNode.has("enemyAlive")).isTrue();
        assertThat(finalStateNode.has("enemyLabels")).isTrue();
        assertThat(finalStateNode.has("enemyBarIndices")).isTrue();
        assertThat(finalStateNode.has("enemyDps")).isTrue();
        assertThat(finalStateNode.has("enemyHps")).isTrue();
        assertThat(finalStateNode.has("enemyBreakRates")).isTrue();
        assertThat(finalStateNode.has("enemyBrokens")).isTrue();
        assertThat(finalStateNode.has("enemyElementShieldRemainings")).isTrue();
        assertThat(finalStateNode.has("enemyInscriptionDamages")).isTrue();
        assertThat(finalStateNode.has("enemyInscriptionHits")).isTrue();
        assertThat(finalStateNode.has("synchroGauge")).isTrue();
        assertThat(finalStateNode.has("synchroBurstActive")).isTrue();
        assertThat(finalStateNode.has("synchroFullOdGranted")).isTrue();
        assertThat(finalStateNode.has("synchroBacklineActionUnlocked")).isTrue();
        assertThat(finalStateNode.has("suspendedNormalTurn")).isTrue();

        BattleStateSnapshot roundTripped = objectMapper.readValue(snapshotJson, BattleStateSnapshot.class);
        JsonNode roundTripNode = objectMapper.valueToTree(roundTripped);
        assertThat(roundTripNode.path("enemyInscriptionHits").get(0).asInt()).isEqualTo(7);
        assertThat(roundTripNode.path("synchroGauge").asDouble()).isEqualTo(150.0);
        assertThat(roundTripNode.path("reinforcedElement").get(0).asString()).isEqualTo("Fire");
    }

    @Test
    void suspendedNormalTurnSnapshotAndSubTurnPinSerialization() throws Exception {
        BattleContext context = assembler.assemble(singleMemberSetup(baseMember(List.of())));
        BattleRuntimeState initial = new BattleSimulator().initialState(context);
        MutableBattleState mutable = initial.toMutable();
        mutable.setSuspendedNormalTurn(true);
        BattleRuntimeState state = mutable.freeze();

        BattleStateSnapshot snapshot = BattleStateSnapshot.from(state);
        assertThat(snapshot.suspendedNormalTurn()).isTrue();

        String snapshotJson = objectMapper.writeValueAsString(snapshot);
        JsonNode node = objectMapper.readTree(snapshotJson);
        assertThat(node.path("suspendedNormalTurn").asBoolean()).isTrue();

        BattleStateSnapshot roundTripped = objectMapper.readValue(snapshotJson, BattleStateSnapshot.class);
        assertThat(roundTripped.suspendedNormalTurn()).isTrue();

        // 既有 34 参构造器应将挂起主回合标记默认置为 false
        BattleStateSnapshot from34 = new BattleStateSnapshot(
                snapshot.turn(), snapshot.subTurn(), snapshot.turnKind(), snapshot.sp(), snapshot.ep(),
                snapshot.dp(), snapshot.hp(), snapshot.token(), snapshot.order(), snapshot.skillUses(),
                snapshot.skillUseOffsets(), snapshot.odGauge(), snapshot.activeOdLevel(),
                snapshot.odTurnsRemaining(), snapshot.pendingOdQueue(), snapshot.pendingOdCount(),
                snapshot.extraTurnMask(), snapshot.barIndex(), snapshot.enemyDp(), snapshot.enemyHp(),
                snapshot.breakRate(), snapshot.broken(), snapshot.elementShieldRemaining(),
                snapshot.statusCount(), snapshot.statusIds(), snapshot.statusValues(),
                snapshot.statusRemainings(), snapshot.statusOwners(), snapshot.statusTargets(),
                snapshot.statusIsPassive(), snapshot.statusExitConds(), snapshot.statuses(),
                snapshot.totalDamage(), snapshot.maxSingleDamage());
        assertThat(from34.suspendedNormalTurn()).isFalse();

        // 既有 56 参构造器同样默认挂起主回合标记为 false
        BattleStateSnapshot from56 = new BattleStateSnapshot(
                snapshot.turn(), snapshot.subTurn(), snapshot.turnKind(), snapshot.sp(), snapshot.ep(),
                snapshot.dp(), snapshot.hp(), snapshot.token(), snapshot.order(), snapshot.skillUses(),
                snapshot.skillUseOffsets(), snapshot.odGauge(), snapshot.activeOdLevel(),
                snapshot.odTurnsRemaining(), snapshot.pendingOdQueue(), snapshot.pendingOdCount(),
                snapshot.extraTurnMask(), snapshot.barIndex(), snapshot.enemyDp(), snapshot.enemyHp(),
                snapshot.breakRate(), snapshot.broken(), snapshot.elementShieldRemaining(),
                snapshot.statusCount(), snapshot.statusIds(), snapshot.statusValues(),
                snapshot.statusRemainings(), snapshot.statusOwners(), snapshot.statusTargets(),
                snapshot.statusIsPassive(), snapshot.statusExitConds(), snapshot.statuses(),
                snapshot.totalDamage(), snapshot.maxSingleDamage(),
                snapshot.fireMark(), snapshot.iceMark(), snapshot.lightMark(), snapshot.thunderMark(),
                snapshot.darkMark(), snapshot.reinforcedMode(), snapshot.reinforcedElement(),
                snapshot.divineMightMode(), snapshot.enemyAlive(), snapshot.enemyLabels(),
                snapshot.enemyBarIndices(), snapshot.enemyDps(), snapshot.enemyHps(),
                snapshot.enemyBreakRates(), snapshot.enemyBrokens(), snapshot.enemyElementShieldRemainings(),
                snapshot.enemyInscriptionDamages(), snapshot.enemyInscriptionHits(),
                snapshot.synchroGauge(), snapshot.synchroBurstActive(), snapshot.synchroFullOdGranted(),
                snapshot.synchroBacklineActionUnlocked());
        assertThat(from56.suspendedNormalTurn()).isFalse();

        // PinnedTurn 显式 subTurn=1、subTurn=null 以及历史无 subTurn 字段 JSON 均可正常序列化/反序列化
        PinnedTurn explicitSub = new PinnedTurn(
                1, 1, 0, null, List.of(new PinnedAction(0, -1, -1)), List.of(), 1);
        PinnedTurn roundTripSub = objectMapper.readValue(
                objectMapper.writeValueAsString(explicitSub), PinnedTurn.class);
        assertThat(roundTripSub.subTurn()).isEqualTo(1);
        assertThat(roundTripSub.resolvedSubTurn()).isEqualTo(1);

        PinnedTurn nullSub = new PinnedTurn(
                1, 1, 0, null, List.of(new PinnedAction(0, -1, -1)), List.of(), null);
        PinnedTurn roundTripNull = objectMapper.readValue(
                objectMapper.writeValueAsString(nullSub), PinnedTurn.class);
        assertThat(roundTripNull.subTurn()).isNull();
        assertThat(roundTripNull.resolvedSubTurn()).isEqualTo(0);

        String legacyJson = """
                {"turn":1,"preOdLevel":1,"postOdLevel":0,"actions":[{"memberIndex":0,"skillId":-1,"targetIndex":-1,"damageLimiterOn":false}]}
                """;
        PinnedTurn legacyPin = objectMapper.readValue(legacyJson, PinnedTurn.class);
        assertThat(legacyPin.subTurn()).isNull();
        assertThat(legacyPin.resolvedSubTurn()).isEqualTo(0);
        assertThat(legacyPin.preOdLevel()).isEqualTo(1);
    }

    private static BattleSetupRequest singleMemberSetup(PartyMemberRequest member) {
        return new BattleSetupRequest(
                BattleMode.NORMAL,
                10,
                List.of(member),
                new EnemySetupRequest(null, null, 10000.0, 50000.0, null, null, null, null),
                null,
                List.of(),
                List.of(),
                null);
    }

    private static PartyMemberRequest baseMember(List<Integer> accessoryIds) {
        return new PartyMemberRequest(
                0, 1004208, "MTsukishiro", 0, 10, List.of(),
                false, false, false, 1,
                300.0, 300.0, 300.0, 300.0, 300.0, 300.0, 3000.0, 1000.0,
                null, accessoryIds, null, null, null);
    }
}
