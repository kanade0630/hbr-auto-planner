package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.server.battle.BattleContextAssembler;
import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.server.battle.EnemySetupRequest;
import com.hbr.planner.server.battle.PartyMemberRequest;
import com.hbr.planner.server.solve.SolveJobManager;
import com.hbr.planner.server.solve.SolveJobRequest;
import com.hbr.planner.server.web.BattleStateSnapshot;
import com.hbr.planner.server.web.SimulateController;
import com.hbr.planner.server.web.SimulateRequest;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.ProbabilisticMode;
import com.hbr.planner.solver.RotationSolver;
import com.hbr.planner.solver.SolveRequest;
import com.hbr.planner.solver.SolveResult;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/** Wave 2C 服务端契约测试：快照新字段兼容、概率求值口径透传与异步求解上下文重建。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
class Wave2CServerContractTest {

    @Autowired
    private BattleContextAssembler assembler;

    @Autowired
    private SimulateController simulateController;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    void snapshotJsonDefaultsAndLegacyConstructorsRemainCompatible() throws Exception {
        BattleStateSnapshot snapshot = BattleStateSnapshot.from(
                new BattleSimulator().initialState(assembler.assemble(setup(null, null))));
        assertThat(snapshot.ogreMode()).containsExactly(false);
        assertThat(snapshot.ogreRecoil()).containsExactly(false);
        assertThat(snapshot.allOutAttackAvailable()).isFalse();
        assertThat(snapshot.enemyCountdownTurns()).containsExactly(0, 0, 0);

        String json = objectMapper.writeValueAsString(snapshot);
        JsonNode node = objectMapper.readTree(json);
        assertThat(node.has("ogreMode")).isTrue();
        assertThat(node.has("ogreRecoil")).isTrue();
        assertThat(node.has("allOutAttackAvailable")).isTrue();
        assertThat(node.has("enemyCountdownTurns")).isTrue();

        ObjectNode legacyNode = (ObjectNode) objectMapper.readTree(json);
        legacyNode.remove("ogreMode");
        legacyNode.remove("ogreRecoil");
        legacyNode.remove("allOutAttackAvailable");
        legacyNode.remove("enemyCountdownTurns");
        BattleStateSnapshot legacyJson = objectMapper.readValue(
                objectMapper.writeValueAsString(legacyNode), BattleStateSnapshot.class);
        assertDefaultNewSnapshotFields(legacyJson);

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
        assertDefaultNewSnapshotFields(from34);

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
        assertDefaultNewSnapshotFields(from56);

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
                snapshot.synchroBacklineActionUnlocked(), true);
        assertThat(from57.suspendedNormalTurn()).isTrue();
        assertDefaultNewSnapshotFields(from57);

        BattleStateSnapshot from59 = new BattleStateSnapshot(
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
                snapshot.synchroBacklineActionUnlocked(), true,
                new int[]{2, 0, 0}, new int[]{0, 1, 0});
        assertThat(from59.suspendedNormalTurn()).isTrue();
        assertThat(from59.enemyBreakDownTurns()).containsExactly(2, 0, 0);
        assertThat(from59.enemyChargeSteps()).containsExactly(0, 1, 0);
        assertDefaultNewSnapshotFields(from59);
    }

    @Test
    void snapshotFromMapsOgreModeRecoilAllOutAttackAndEnemyCountdown() {
        BattleSetupRequest request = new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(dummyMember(0), dummyMember(1), dummyMember(2)),
                dummyEnemy(), null, List.of(), List.of(), null, null, null);
        MutableBattleState mutable = new BattleSimulator()
                .initialState(assembler.assemble(request)).toMutable();
        mutable.setOgreMode(0, true);
        mutable.setOgreMode(2, true);
        mutable.setOgreRecoil(1, true);
        mutable.setAllOutAttackAvailable(true);
        mutable.setEnemyCountdownTurn(0, 4);
        mutable.setEnemyCountdownTurn(2, 1);

        BattleStateSnapshot snapshot = BattleStateSnapshot.from(mutable.freeze());
        assertThat(snapshot.ogreMode()).containsExactly(true, false, true);
        assertThat(snapshot.ogreRecoil()).containsExactly(false, true, false);
        assertThat(snapshot.allOutAttackAvailable()).isTrue();
        assertThat(snapshot.enemyCountdownTurns()).containsExactly(4, 0, 1);
    }

    @Test
    void probabilisticModeConstructorsInheritanceAndOverrides() {
        BattleSetupRequest legacy7 = new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(dummyMember(0)), dummyEnemy(), null, List.of(), List.of());
        assertThat(legacy7.probabilisticMode()).isNull();
        assertThat(assembler.assemble(legacy7).probabilisticMode()).isEqualTo(ProbabilisticMode.PESSIMISTIC);

        BattleSetupRequest legacy8 = new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(dummyMember(0)), dummyEnemy(), null,
                List.of(), List.of(), null);
        assertThat(legacy8.probabilisticMode()).isNull();
        assertThat(assembler.assemble(legacy8).probabilisticMode()).isEqualTo(ProbabilisticMode.PESSIMISTIC);

        BattleSetupRequest legacy9 = new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(dummyMember(0)), dummyEnemy(), null,
                List.of(), List.of(), null, IncomingDamageMode.MAX_ROLL);
        assertThat(legacy9.probabilisticMode()).isNull();
        assertThat(assembler.assemble(legacy9).probabilisticMode()).isEqualTo(ProbabilisticMode.PESSIMISTIC);

        BattleSetupRequest optimisticSetup = setup(IncomingDamageMode.AVERAGE, ProbabilisticMode.OPTIMISTIC);
        assertThat(assembler.assemble(optimisticSetup).probabilisticMode())
                .isEqualTo(ProbabilisticMode.OPTIMISTIC);
        assertThat(assembler.assemble(setup(IncomingDamageMode.AVERAGE, null)).probabilisticMode())
                .isEqualTo(ProbabilisticMode.PESSIMISTIC);

        // SimulateRequest 4/5 参默认继承 setup，6 参支持显式覆盖。
        SimulateRequest sim4 = new SimulateRequest(optimisticSetup, List.of(), null, null);
        assertThat(sim4.probabilisticMode()).isNull();
        assertThat(simulateController.simulate(sim4).finalState()).isNotNull();

        SimulateRequest sim5 = new SimulateRequest(
                optimisticSetup, List.of(), null, null, IncomingDamageMode.AVERAGE);
        assertThat(sim5.probabilisticMode()).isNull();
        assertThat(simulateController.simulate(sim5).finalState()).isNotNull();

        SimulateRequest sim6 = new SimulateRequest(
                optimisticSetup, List.of(), null, null,
                IncomingDamageMode.AVERAGE, ProbabilisticMode.PESSIMISTIC);
        assertThat(sim6.probabilisticMode()).isEqualTo(ProbabilisticMode.PESSIMISTIC);
        assertThat(simulateController.simulate(sim6).finalState()).isNotNull();

        // SolveJobRequest 12/14 参默认继承 setup，15 参显式覆盖；均缺省回退 PESSIMISTIC。
        SolveJobRequest job12 = new SolveJobRequest(
                optimisticSetup, 5, true, OptimizationObjective.MAX_SCORE,
                0, List.of(), true, 16, 1000L, 3, 40, 1.0);
        assertThat(job12.toSolveOptions(10).probabilisticMode()).isEqualTo(ProbabilisticMode.OPTIMISTIC);

        SolveJobRequest job14 = new SolveJobRequest(
                optimisticSetup, 5, true, OptimizationObjective.MAX_SCORE,
                0, List.of(), true, 16, 1000L, 3, 40, 1.0, IncomingDamageMode.DISABLED, true);
        assertThat(job14.toSolveOptions(10).probabilisticMode()).isEqualTo(ProbabilisticMode.OPTIMISTIC);

        SolveJobRequest job15 = new SolveJobRequest(
                optimisticSetup, 5, true, OptimizationObjective.MAX_SCORE,
                0, List.of(), true, 16, 1000L, 3, 40, 1.0,
                IncomingDamageMode.AVERAGE, false, ProbabilisticMode.PESSIMISTIC);
        assertThat(job15.toSolveOptions(10).probabilisticMode()).isEqualTo(ProbabilisticMode.PESSIMISTIC);

        SolveJobRequest jobDefaultFallback = new SolveJobRequest(
                setup(IncomingDamageMode.AVERAGE, null), 5, true, OptimizationObjective.MAX_SCORE,
                0, List.of(), true, 16, 1000L, 3, 40, 1.0);
        assertThat(jobDefaultFallback.toSolveOptions(10).probabilisticMode())
                .isEqualTo(ProbabilisticMode.PESSIMISTIC);
    }

    @Test
    void solveJobManagerRebuildsSetupWithProbabilisticModeAndMaxTurns() throws Exception {
        LinkedBlockingQueue<SolveRequest> captured = new LinkedBlockingQueue<>();
        RotationSolver stubSolver = request -> {
            captured.offer(request);
            return new SolveResult(
                    OptimizationObjective.MAX_SCORE, 0, 0L, 1L, false, 0L, "test-stub", List.of());
        };
        SolveJobManager manager = new SolveJobManager(
                assembler, stubSolver, Duration.ofMinutes(5), Duration.ofMinutes(1));
        try {
            // 场景 1：请求级概率口径覆盖 setup，且 setup.maxTurns 非空时保持原 maxTurns。
            BattleSetupRequest baseSetup = new BattleSetupRequest(
                    BattleMode.NORMAL, 10, List.of(dummyMember(0)), dummyEnemy(),
                    null, List.of(), List.of(), null, IncomingDamageMode.AVERAGE, null);
            manager.submit(new SolveJobRequest(
                    baseSetup, 5, true, OptimizationObjective.MAX_SCORE,
                    0, List.of(), true, 16, 1000L, 3, 40, 1.0,
                    null, null, ProbabilisticMode.OPTIMISTIC));
            SolveRequest first = captured.poll(10, TimeUnit.SECONDS);
            assertThat(first).isNotNull();
            assertThat(first.context().probabilisticMode()).isEqualTo(ProbabilisticMode.OPTIMISTIC);
            assertThat(first.options().probabilisticMode()).isEqualTo(ProbabilisticMode.OPTIMISTIC);
            assertThat(first.context().maxTurns()).isEqualTo(10);

            // 场景 2：maxTurns == null 且 targetTurns > 10 的重建路径同时保留请求级 OPTIMISTIC。
            BattleSetupRequest nullMaxTurnsSetup = new BattleSetupRequest(
                    BattleMode.NORMAL, null, List.of(dummyMember(0)), dummyEnemy(),
                    null, List.of(), List.of(), null, null, null);
            manager.submit(new SolveJobRequest(
                    nullMaxTurnsSetup, 12, true, OptimizationObjective.MAX_SCORE,
                    0, List.of(), true, 16, 1000L, 3, 40, 1.0,
                    null, null, ProbabilisticMode.OPTIMISTIC));
            SolveRequest second = captured.poll(10, TimeUnit.SECONDS);
            assertThat(second).isNotNull();
            assertThat(second.context().maxTurns()).isEqualTo(12);
            assertThat(second.context().probabilisticMode()).isEqualTo(ProbabilisticMode.OPTIMISTIC);
            assertThat(second.options().probabilisticMode()).isEqualTo(ProbabilisticMode.OPTIMISTIC);

            // 场景 3：重建路径保留 setup 自带概率口径（请求未指定时继承）。
            BattleSetupRequest setupOptimisticNullMax = new BattleSetupRequest(
                    BattleMode.NORMAL, null, List.of(dummyMember(0)), dummyEnemy(),
                    null, List.of(), List.of(), null, null, ProbabilisticMode.OPTIMISTIC);
            manager.submit(new SolveJobRequest(
                    setupOptimisticNullMax, 11, true, OptimizationObjective.MAX_SCORE,
                    0, List.of(), true, 16, 1000L, 3, 40, 1.0));
            SolveRequest third = captured.poll(10, TimeUnit.SECONDS);
            assertThat(third).isNotNull();
            assertThat(third.context().maxTurns()).isEqualTo(11);
            assertThat(third.context().probabilisticMode()).isEqualTo(ProbabilisticMode.OPTIMISTIC);
        } finally {
            manager.shutdown();
        }
    }

    private static void assertDefaultNewSnapshotFields(BattleStateSnapshot snapshot) {
        assertThat(snapshot.ogreMode()).isEmpty();
        assertThat(snapshot.ogreRecoil()).isEmpty();
        assertThat(snapshot.allOutAttackAvailable()).isFalse();
        assertThat(snapshot.enemyCountdownTurns()).containsExactly(0, 0, 0);
    }

    private static BattleSetupRequest setup(IncomingDamageMode incomingDamageMode, ProbabilisticMode probabilisticMode) {
        return new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(dummyMember(0)), dummyEnemy(),
                null, List.of(), List.of(), null, incomingDamageMode, probabilisticMode);
    }

    private static EnemySetupRequest dummyEnemy() {
        return new EnemySetupRequest(null, null, 10_000.0, 50_000.0, null, null, null, null);
    }

    private static PartyMemberRequest dummyMember(int index) {
        return new PartyMemberRequest(
                index, 1001101, "RKayamori", 0, 10, List.of(46001102),
                false, false, false, 1,
                300.0, 300.0, 300.0, 300.0, 300.0, 300.0, 3000.0, 1000.0,
                null, List.of(), null, null, null, null, null);
    }
}
