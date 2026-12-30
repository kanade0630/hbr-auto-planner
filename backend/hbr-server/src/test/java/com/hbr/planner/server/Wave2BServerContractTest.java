package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.server.battle.BattleContextAssembler;
import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.server.battle.EnemySetupRequest;
import com.hbr.planner.server.battle.PartyMemberRequest;
import com.hbr.planner.server.web.BattleStateSnapshot;
import com.hbr.planner.server.web.SimulateController;
import com.hbr.planner.server.web.SimulateRequest;
import com.hbr.planner.server.web.SimulateResponse;
import com.hbr.planner.server.solve.SolveJobRequest;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.solver.SolveOptions;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** Wave 2B 服务端契约测试：快照片段兼容、受击伤害口径透传与零破盾选项解析。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
class Wave2BServerContractTest {

    @Autowired
    private BattleContextAssembler assembler;

    @Autowired
    private SimulateController simulateController;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void battleStateSnapshotPopulatesEnemyMetaAndKeepsLegacyConstructors() throws Exception {
        BattleContext context = assembler.assemble(setup(null));
        MutableBattleState mutable = new BattleSimulator().initialState(context).toMutable();
        mutable.setEnemyBreakDownTurn(0, 2);
        mutable.setEnemyChargeStep(1, 3);
        BattleStateSnapshot snapshot = BattleStateSnapshot.from(mutable.freeze());

        assertThat(snapshot.enemyBreakDownTurns()).containsExactly(2, 0, 0);
        assertThat(snapshot.enemyChargeSteps()).containsExactly(0, 3, 0);

        String json = objectMapper.writeValueAsString(snapshot);
        JsonNode node = objectMapper.readTree(json);
        assertThat(node.path("enemyBreakDownTurns").get(0).asInt()).isEqualTo(2);
        assertThat(node.path("enemyChargeSteps").get(1).asInt()).isEqualTo(3);

        BattleStateSnapshot roundTripped = objectMapper.readValue(json, BattleStateSnapshot.class);
        assertThat(roundTripped.enemyBreakDownTurns()).containsExactly(2, 0, 0);
        assertThat(roundTripped.enemyChargeSteps()).containsExactly(0, 3, 0);

        // 旧版 JSON 缺少新字段时归一化为长度 3 的零数组。
        tools.jackson.databind.node.ObjectNode legacyNode =
                (tools.jackson.databind.node.ObjectNode) objectMapper.readTree(json);
        legacyNode.remove("enemyBreakDownTurns");
        legacyNode.remove("enemyChargeSteps");
        BattleStateSnapshot legacyJson = objectMapper.readValue(
                objectMapper.writeValueAsString(legacyNode),
                BattleStateSnapshot.class);
        assertThat(legacyJson.enemyBreakDownTurns()).containsExactly(0, 0, 0);
        assertThat(legacyJson.enemyChargeSteps()).containsExactly(0, 0, 0);

        // 校验 34 / 56 / 57 参历史构造器均默认填充长度 3 的零数组。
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
        assertThat(from34.enemyBreakDownTurns()).containsExactly(0, 0, 0);
        assertThat(from34.enemyChargeSteps()).containsExactly(0, 0, 0);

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
        assertThat(from56.enemyBreakDownTurns()).containsExactly(0, 0, 0);
        assertThat(from56.enemyChargeSteps()).containsExactly(0, 0, 0);

        BattleStateSnapshot from57 = new BattleStateSnapshot(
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
                snapshot.synchroBacklineActionUnlocked(), snapshot.suspendedNormalTurn());
        assertThat(from57.enemyBreakDownTurns()).containsExactly(0, 0, 0);
        assertThat(from57.enemyChargeSteps()).containsExactly(0, 0, 0);
    }

    @Test
    void incomingDamageModeAndNoBreakCheckFlowThroughRequests() {
        BattleSetupRequest legacy7 = new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(dummyMember()), dummyEnemy(), null, List.of(), List.of());
        assertThat(legacy7.incomingDamageMode()).isNull();
        assertThat(assembler.assemble(legacy7).incomingDamageMode()).isEqualTo(IncomingDamageMode.AVERAGE);

        BattleSetupRequest legacy8 = new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(dummyMember()), dummyEnemy(), null, List.of(), List.of(), null);
        assertThat(legacy8.incomingDamageMode()).isNull();

        BattleSetupRequest maxRollSetup = setup(IncomingDamageMode.MAX_ROLL);
        assertThat(assembler.assemble(maxRollSetup).incomingDamageMode()).isEqualTo(IncomingDamageMode.MAX_ROLL);

        // SimulateRequest 4 参兼容与 5 参覆盖。
        SimulateRequest legacySim = new SimulateRequest(maxRollSetup, List.of(), null, null);
        assertThat(legacySim.incomingDamageMode()).isNull();
        SimulateResponse legacyResp = simulateController.simulate(legacySim);
        assertThat(legacyResp.finalState().enemyBreakDownTurns()).hasSize(BattleRuntimeState.MAX_ENEMY_SLOTS);

        SimulateRequest overrideSim = new SimulateRequest(
                maxRollSetup, List.of(), null, null, IncomingDamageMode.DISABLED);
        SimulateResponse overrideResp = simulateController.simulate(overrideSim);
        assertThat(overrideResp.finalState().enemyChargeSteps()).hasSize(BattleRuntimeState.MAX_ENEMY_SLOTS);

        // SolveJobRequest 12 参兼容、继承 setup 口径与显式覆盖。
        SolveJobRequest legacyJob = new SolveJobRequest(
                maxRollSetup, 5, true, OptimizationObjective.MAX_SCORE,
                0, List.of(), true, 16, 1000L, 3, 40, 1.0);
        SolveOptions inherited = legacyJob.toSolveOptions(10);
        assertThat(inherited.incomingDamageMode()).isEqualTo(IncomingDamageMode.MAX_ROLL);
        assertThat(inherited.noBreakCheckEnabled()).isFalse();

        SolveJobRequest explicitJob = new SolveJobRequest(
                maxRollSetup, 5, true, OptimizationObjective.MAX_SCORE,
                0, List.of(), true, 16, 1000L, 3, 40, 1.0,
                IncomingDamageMode.DISABLED, Boolean.TRUE);
        SolveOptions overridden = explicitJob.toSolveOptions(10);
        assertThat(overridden.incomingDamageMode()).isEqualTo(IncomingDamageMode.DISABLED);
        assertThat(overridden.noBreakCheckEnabled()).isTrue();
    }

    private static BattleSetupRequest setup(IncomingDamageMode mode) {
        return new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(dummyMember()), dummyEnemy(),
                null, List.of(), List.of(), null, mode);
    }

    private static EnemySetupRequest dummyEnemy() {
        return new EnemySetupRequest(null, null, 10_000.0, 50_000.0, null, null, null, null);
    }

    private static PartyMemberRequest dummyMember() {
        return new PartyMemberRequest(
                0, 1001101, "RKayamori", 0, 10, List.of(46001102),
                false, false, false, 1,
                300.0, 300.0, 300.0, 300.0, 300.0, 300.0, 3000.0, 1000.0,
                null, List.of(), null, null, null, null, null);
    }
}
