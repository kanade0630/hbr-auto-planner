package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.dsl.BattleUnitView;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.AttackModMode;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.DefenseModMode;
import com.hbr.planner.model.ir.DefenseUtilityMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.enemy.EnemyBarController;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import com.hbr.planner.simulator.status.IncomingDefenseProfile;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * V2-P2 Wave 1 基础契约单元测试。
 */
class Wave1FoundationContractTest {

    private static StatusCatalog loadCatalog() {
        return StatusCatalog.from(CompiledDataFixtures.load().specialStatuses());
    }

    private static BattleContext contextWithCatalog(EnemySetup enemy, StatusCatalog catalog, IncomingDamageMode mode) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 10, 10_000, 10_000);
        return new BattleContext(
                base.mode(), base.config(), base.party(), enemy, List.of(),
                catalog, base.maxTurns(), Map.of(), SynchroConfig.NONE, mode);
    }

    @Test
    void battleContextSupportsIncomingDamageModeAndBackwardCompat() {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 10, 10_000, 10_000);
        assertEquals(IncomingDamageMode.AVERAGE, base.incomingDamageMode());

        BattleContext nineArg = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(),
                List.of(), StatusCatalog.empty(), 10, Map.of(), SynchroConfig.NONE);
        assertEquals(IncomingDamageMode.AVERAGE, nineArg.incomingDamageMode());

        BattleContext nullNormalized = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(),
                List.of(), StatusCatalog.empty(), 10, Map.of(), SynchroConfig.NONE, null);
        assertEquals(IncomingDamageMode.AVERAGE, nullNormalized.incomingDamageMode());

        BattleContext maxRoll = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(),
                List.of(), StatusCatalog.empty(), 10, Map.of(), SynchroConfig.NONE, IncomingDamageMode.MAX_ROLL);
        assertEquals(IncomingDamageMode.MAX_ROLL, maxRoll.incomingDamageMode());

        BattleContext disabled = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(),
                List.of(), StatusCatalog.empty(), 10, Map.of(), SynchroConfig.NONE, IncomingDamageMode.DISABLED);
        assertEquals(IncomingDamageMode.DISABLED, disabled.incomingDamageMode());
    }

    @Test
    void enemyAiStateArraysSupportCowEqualsHashStateHashAndSummonReset() {
        BattleContext ctx = BattleContext.dummy(BattleMode.NORMAL, 10, 10_000, 10_000);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        BattleRuntimeState initialFrozen = st.freeze();
        assertArrayEquals(new int[3], initialFrozen.enemyBreakDownTurns());
        assertArrayEquals(new int[3], initialFrozen.enemyChargeSteps());
        assertArrayEquals(new int[3], initialFrozen.enemyPatternCursors());
        assertArrayEquals(new long[3], initialFrozen.enemyOncePatternMasks());

        // 负值应钳位到 0
        st.setEnemyBreakDownTurn(0, -3);
        st.setEnemyChargeStep(0, -1);
        st.setEnemyPatternCursor(0, -2);
        assertEquals(0, st.enemyBreakDownTurn(0));
        assertEquals(0, st.enemyChargeStep(0));
        assertEquals(0, st.enemyPatternCursor(0));

        st.setEnemyBreakDownTurn(0, 2);
        st.setEnemyChargeStep(0, 3);
        st.setEnemyPatternCursor(0, 4);
        st.setEnemyOncePatternMask(0, 0b1010L);
        BattleRuntimeState snap1 = st.freeze();
        assertEquals(2, snap1.enemyBreakDownTurn(0));
        assertEquals(3, snap1.enemyChargeStep(0));
        assertEquals(4, snap1.enemyPatternCursor(0));
        assertEquals(0b1010L, snap1.enemyOncePatternMask(0));
        assertNotEquals(initialFrozen, snap1);
        assertNotEquals(initialFrozen.stateHash(), snap1.stateHash());

        // 验证写时复制隔离：修改派生状态不影响 snap1
        MutableBattleState branch = snap1.toMutable();
        branch.setEnemyBreakDownTurn(0, 1);
        branch.setEnemyChargeStep(0, 0);
        branch.setEnemyPatternCursor(0, 5);
        branch.setEnemyOncePatternMask(0, 0b1110L);
        assertEquals(2, snap1.enemyBreakDownTurn(0));
        assertEquals(3, snap1.enemyChargeStep(0));
        assertEquals(4, snap1.enemyPatternCursor(0));
        assertEquals(0b1010L, snap1.enemyOncePatternMask(0));

        BattleRuntimeState snap1Copy = snap1.toMutable().freeze();
        assertEquals(snap1, snap1Copy);
        assertEquals(snap1.hashCode(), snap1Copy.hashCode());
        assertEquals(snap1.stateHash(), snap1Copy.stateHash());

        // 召唤槽位入场时重置旧 AI 状态
        branch.setEnemyBreakDownTurn(1, 3);
        branch.setEnemyChargeStep(1, 2);
        branch.setEnemyPatternCursor(1, 7);
        branch.setEnemyOncePatternMask(1, 0xFFL);
        int summonedSlot = branch.summonEnemy(EnemySetup.dummy(500, 1000));
        assertEquals(1, summonedSlot);
        assertEquals(0, branch.enemyBreakDownTurn(1));
        assertEquals(0, branch.enemyChargeStep(1));
        assertEquals(0, branch.enemyPatternCursor(1));
        assertEquals(0L, branch.enemyOncePatternMask(1));
    }

    @Test
    void enemyBarControllerHandlesBreakDownTurnCurrentDpBarMaxAndPhaseGroup() {
        EnemySetup multiDpBoss = new EnemySetup(
                "boss-multi-dp", 200, 1.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(
                        new EnemyBarIr("dp", 1000, "dp_phase_1", false),
                        new EnemyBarIr("dp", 2500, "dp_phase_2", false)),
                List.of(new EnemyBarIr("hp", 5000, "hp_phase_final", false)),
                null, 1.0, 3.0, 2, 100,
                List.of(),
                List.of(new EnemyPatternEntryIr(1, "fallback_group", 1, false, false, 100, "", List.of())));
        assertEquals(1000.0, EnemyBarController.currentDpBarMax(multiDpBoss, 0));
        assertEquals(2500.0, EnemyBarController.currentDpBarMax(multiDpBoss, 1));
        assertEquals(2500.0, EnemyBarController.currentDpBarMax(multiDpBoss, 9));

        BattleContext ctx = contextWithCatalog(multiDpBoss, StatusCatalog.empty(), IncomingDamageMode.AVERAGE);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        assertEquals("dp_phase_1", EnemyBarController.resolvePhaseGroup(multiDpBoss, st, 0));

        // 切换至下一管 DP 时不写入倒地回合
        EnemyBarController.BarTransition switchRes =
                EnemyBarController.applyPostAttackBars(multiDpBoss, st, 0, 0.0, 5000.0, true);
        assertTrue(switchRes.dpBarSwitched());
        assertEquals(0, st.enemyBreakDownTurn(0));
        assertEquals("dp_phase_2", EnemyBarController.resolvePhaseGroup(multiDpBoss, st, 0));

        // 最后一管 DP 破盾时写入 breakDownTurn
        EnemyBarController.BarTransition finalBreak =
                EnemyBarController.applyPostAttackBars(multiDpBoss, st, 0, 0.0, 5000.0, true);
        assertFalse(finalBreak.dpBarSwitched());
        assertTrue(finalBreak.dpBroken());
        assertEquals(2, st.enemyBreakDownTurn(0));
        assertEquals("hp_phase_final", EnemyBarController.resolvePhaseGroup(multiDpBoss, st, 0));

        // 无 DP 条多 HP 管 Boss：按当前 barIndex 取 hpBars groupLabel，空标签回退到 pattern 首个 phaseGroup
        EnemySetup noDpMultiHp = new EnemySetup(
                "boss-no-dp", 200, 1.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(),
                List.of(
                        new EnemyBarIr("hp", 1000, "hp_p0", false),
                        new EnemyBarIr("hp", 2000, "hp_p1", false),
                        new EnemyBarIr("hp", 3000, "", false)),
                null, 1.0, 3.0, 0, 100,
                List.of(),
                List.of(new EnemyPatternEntryIr(1, "fallback_group", 1, false, false, 100, "", List.of())));
        assertEquals(0.0, EnemyBarController.currentDpBarMax(noDpMultiHp, 0));
        MutableBattleState noDpSt = new BattleSimulator().initialState(
                contextWithCatalog(noDpMultiHp, StatusCatalog.empty(), IncomingDamageMode.AVERAGE)).toMutable();
        assertEquals("hp_p0", EnemyBarController.resolvePhaseGroup(noDpMultiHp, noDpSt, 0));
        noDpSt.setEnemyBarIndex(0, 1);
        assertEquals("hp_p1", EnemyBarController.resolvePhaseGroup(noDpMultiHp, noDpSt, 0));
        noDpSt.setEnemyBarIndex(0, 2);
        assertEquals("fallback_group", EnemyBarController.resolvePhaseGroup(noDpMultiHp, noDpSt, 0));
    }

    @Test
    void dslStateAdapterMapsHpIndexDpRateBreakDownTurnAndChargeStep() {
        EnemySetup boss = new EnemySetup(
                "boss-dsl", 200, 1.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(
                        new EnemyBarIr("dp", 1000, "d0", false),
                        new EnemyBarIr("dp", 4000, "d1", false)),
                List.of(
                        new EnemyBarIr("hp", 1000, "h0", false),
                        new EnemyBarIr("hp", 2000, "h1", false),
                        new EnemyBarIr("hp", 3000, "h2", false)),
                null, 1.0, 3.0, 2, 100);
        BattleContext ctx = contextWithCatalog(boss, StatusCatalog.empty(), IncomingDamageMode.AVERAGE);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setHp(0, 5_000.0);
        st.setEnemyBarIndex(0, 1);
        st.setEnemyDp(0, 1_000.0); // 当前 DP 上限为 4000 -> dpRate 应为 0.25，而非 initialDp 1000 对应的 1.0
        st.setEnemyBreakDownTurn(0, 2);
        st.setEnemyChargeStep(0, 3);

        BattleDslState fromMutable = DslStateAdapter.toDslState(ctx, st, BattleRuntimeState.ENEMY_TARGET_INDEX);
        BattleDslState fromRuntime = DslStateAdapter.toDslState(ctx, st.freeze(), BattleRuntimeState.ENEMY_TARGET_INDEX);

        for (BattleDslState dsl : List.of(fromMutable, fromRuntime)) {
            BattleUnitView player0 = dsl.allUnits().getFirst();
            assertTrue(player0.player());
            assertEquals(0.0, player0.hpIndex());

            BattleUnitView enemy0 = dsl.subject();
            assertFalse(enemy0.player());
            assertEquals(1.0, enemy0.hpIndex());
            assertEquals(0.25, enemy0.dpRate(), 1e-9);
            assertEquals(2.0, enemy0.breakDownTurn());
            assertEquals(2.0, dsl.targetBreakDownTurn());
            assertEquals(3.0, dsl.enemyChargeStep());
        }
    }

    @Test
    void statusEngineHandlesEnemyTurnStartMarkLv2BarrierIsolationAndDefenses() {
        StatusCatalog catalog = loadCatalog();
        DefaultStatusEngine engine = new DefaultStatusEngine();
        BattleContext ctx = contextWithCatalog(EnemySetup.dummy(1000, 1000), catalog, IncomingDamageMode.AVERAGE);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();

        // 印记 Lv1 不触发减伤，Lv2 启用 mark=true
        st.setFireMark(0, 1);
        assertFalse(engine.incomingDefenseFor(ctx, st, 0).mark());
        st.setFireMark(0, 2);
        assertTrue(engine.incomingDefenseFor(ctx, st, 0).mark());

        // ENEMY_TURN_START 衰减与领域清理
        st.setZoneElement("Fire");
        engine.apply(ctx, st, new StatusApplication(
                catalog.findByType("Zone").getFirst().id(),
                "SpecialStatus.Zone", 1.0, 1, 0, 0, false, EffectExitCond.ENEMY_TURN_START, "Zone"));
        engine.onEnemyTurnStart(ctx, st);
        assertEquals("", st.zoneElement());
        assertEquals(0, st.statusCount());

        // DefenseUp 两层与 Barrier 共存，且 extraDefUpPercents 不混入 Barrier
        int defUpId = catalog.findByType("DefenseUp").getFirst().id();
        int barrierId = catalog.findByType("Barrier").getFirst().id();
        engine.apply(ctx, st, new StatusApplication(
                defUpId, "SpecialStatus.DefenseUp", 30.0, 2, 0, 0, false, EffectExitCond.ENEMY_TURN_END, "DefenseUp"));
        engine.apply(ctx, st, new StatusApplication(
                defUpId, "SpecialStatus.DefenseUp", 45.0, 2, 0, 0, false, EffectExitCond.ENEMY_TURN_END, "DefenseUp"));
        engine.apply(ctx, st, new StatusApplication(
                barrierId, "SpecialStatus.Barrier", 5000.0, 0, 0, 0, false, EffectExitCond.ETERNAL, "DefenseUp"));

        IncomingDefenseProfile profile = engine.incomingDefenseFor(ctx, st, 0);
        assertArrayEquals(new double[] {45.0, 30.0}, profile.extraDefUpPercents(), 1e-9);
        assertEquals(5000.0, profile.barrierAmount(), 1e-9);

        // Provoke / Cover / SuperCover 目标查找
        int provokeId = catalog.findByType("Provoke").getFirst().id();
        int coverId = catalog.findByType("Cover").getFirst().id();
        int superCoverId = catalog.findByType("SuperCover").getFirst().id();
        engine.apply(ctx, st, new StatusApplication(
                provokeId, "SpecialStatus.Provoke", 1.0, 2, 1, 1, false, EffectExitCond.ENEMY_TURN_END, ""));
        assertEquals(1, engine.findProvokeTarget(ctx, st));
        engine.apply(ctx, st, new StatusApplication(
                coverId, "SpecialStatus.Cover", 1.0, 2, 2, 2, false, EffectExitCond.ENEMY_TURN_END, ""));
        assertEquals(2, engine.findCoverTarget(ctx, st, 0, false));
        assertEquals(-1, engine.findCoverTarget(ctx, st, 0, true));
        assertEquals(-1, engine.findCoverTarget(ctx, st, 2, false));
        engine.apply(ctx, st, new StatusApplication(
                superCoverId, "SpecialStatus.SuperCover", 1.0, 2, 3, 3, false, EffectExitCond.ENEMY_TURN_END, ""));
        assertEquals(3, engine.findCoverTarget(ctx, st, 0, true));

        // consumeIncomingHitDefenses：COUNT 回避消耗 1 次，Barrier 扣减后保留剩余
        int dodgeId = catalog.findByType("Dodge").getFirst().id();
        engine.apply(ctx, st, new StatusApplication(
                dodgeId, "SpecialStatus.Dodge", 1.0, 1, 0, 0, false, EffectExitCond.COUNT, ""));
        engine.consumeIncomingHitDefenses(ctx, st, 0, true, 1200.0);
        IncomingDefenseProfile afterHit = engine.incomingDefenseFor(ctx, st, 0);
        assertFalse(afterHit.dodge());
        assertEquals(3800.0, afterHit.barrierAmount(), 1e-9);
        engine.consumeIncomingHitDefenses(ctx, st, 0, false, 4000.0);
        assertEquals(0.0, engine.incomingDefenseFor(ctx, st, 0).barrierAmount(), 1e-9);

        // tryConsumeDebuffGuard：COUNT 型消耗后失效
        int debuffGuardId = catalog.findByType("DebuffGuard").getFirst().id();
        engine.apply(ctx, st, new StatusApplication(
                debuffGuardId, "SpecialStatus.DebuffGuard", 1.0, 1, 0, 0, false, EffectExitCond.COUNT, ""));
        assertTrue(engine.tryConsumeDebuffGuard(ctx, st, 0));
        assertFalse(engine.tryConsumeDebuffGuard(ctx, st, 0));
    }

    @Test
    void allThirteenDefenseUtilitiesAndDebuffGuardWorkInEffectApplier() {
        StatusCatalog catalog = loadCatalog();
        DefaultStatusEngine engine = new DefaultStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        BattleContext ctx = contextWithCatalog(EnemySetup.dummy(1000, 1000), catalog, IncomingDamageMode.AVERAGE);

        List<DefenseUtilityMode> thirteenModes = List.of(
                DefenseUtilityMode.PROVOKE,
                DefenseUtilityMode.COVER,
                DefenseUtilityMode.SUPER_COVER,
                DefenseUtilityMode.INVINCIBLE,
                DefenseUtilityMode.DODGE,
                DefenseUtilityMode.SUPER_AVOIDANCE,
                DefenseUtilityMode.SUPER_ILLUSION,
                DefenseUtilityMode.BARRIER,
                DefenseUtilityMode.IMMORTALITY,
                DefenseUtilityMode.IMMORTALITY_DP,
                DefenseUtilityMode.DEBUFF_GUARD,
                DefenseUtilityMode.BREAK_GUARD,
                DefenseUtilityMode.EA_GUARD);

        for (DefenseUtilityMode mode : thirteenModes) {
            MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
            CompiledSkillPart part = new CompiledSkillPart(
                    "def-" + mode.name(),
                    new EffectPrimitive.DefenseUtility(mode.name(), mode, false),
                    TargetType.SELF, "", List.of(),
                    mode == DefenseUtilityMode.BARRIER ? List.of(0.0) : List.of(1.0),
                    mode == DefenseUtilityMode.BARRIER ? List.of(1.0) : List.of(),
                    List.of(), 0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                    new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.ENEMY_TURN_END, List.of(2)));
            applier.applyPart(ctx, st, new EffectSource(0, 1, 1, 0, EffectTiming.NONE, false), part, new ArrayList<>());
            assertEquals(1, st.statusCount(), "DefenseUtilityMode 未写入状态: " + mode);
            if (mode == DefenseUtilityMode.BARRIER) {
                assertEquals(1.0, engine.incomingDefenseFor(ctx, st, 0).barrierAmount(), 1e-9);
            }
        }

        // DEBUFF_GUARD 拦截敌方对我方施加的 DefenseDown / AttackDown，但不拦截我方对敌减益
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        int debuffGuardId = catalog.findByType("DebuffGuard").getFirst().id();
        engine.apply(ctx, st, new StatusApplication(
                debuffGuardId, "SpecialStatus.DebuffGuard", 1.0, 1, 0, 0, false, EffectExitCond.COUNT, ""));
        CompiledSkillPart enemyAttackDown = new CompiledSkillPart(
                "enemy-atk-down",
                new EffectPrimitive.AttackModifier("AttackDown", AttackModMode.ATTACK_DOWN, false),
                TargetType.ALLY_SINGLE, "", List.of(), List.of(0.3), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.ENEMY_TURN_END, List.of(2)));
        applier.applyPart(ctx, st,
                new EffectSource(BattleRuntimeState.ENEMY_TARGET_INDEX, 0, 1, 0, EffectTiming.NONE, false),
                enemyAttackDown, new ArrayList<>());
        assertEquals(0, st.statusCount(), "敌方 AttackDown 应被 DebuffGuard 抵消并消耗该按次守护");

        CompiledSkillPart playerDefDown = new CompiledSkillPart(
                "player-def-down",
                new EffectPrimitive.DefenseModifier("DefenseDown", DefenseModMode.DEFENSE_DOWN, false),
                TargetType.SINGLE, "", List.of(), List.of(0.3), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.ENEMY_TURN_END, List.of(2)));
        applier.applyPart(ctx, st,
                new EffectSource(0, BattleRuntimeState.ENEMY_TARGET_INDEX, 1, 0, EffectTiming.NONE, false),
                playerDefDown, new ArrayList<>());
        assertEquals(1, st.statusCount(), "我方对敌减益不应受影响");
    }
}
