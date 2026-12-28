package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.dsl.BattleUnitView;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DslStateAdapterTest {

    private static final BattleDslEvaluator EVALUATOR = new BattleDslEvaluator();

    @Test
    void convertsPlayersAndEnemyWithFrontlineAndStatusCounts() {
        BattleContext ctx = BattleContext.dummy(BattleMode.EX, 4, 100.0, 200.0);
        MutableBattleState state = new BattleSimulator().initialState(ctx).toMutable();
        state.addStatus(1, 1.0, 1, 0, 0, false, EffectExitCond.NONE);
        state.addStatus(2, 1.0, 1, 0, 0, false, EffectExitCond.NONE);
        state.addStatus(3, 1.0, 1, 0, -1, false, EffectExitCond.NONE);
        state.setActiveOdLevel(1);
        state.swapOrder(0, 3);

        BattleDslState dsl = DslStateAdapter.toDslState(ctx, state, 0);

        assertEquals(0, dsl.subject().characterId().compareTo("dummy-0"));
        assertFalse(dsl.subject().front());
        assertTrue(dsl.allUnits().get(1).front());
        assertEquals(1, dsl.subject().specialStatusCounts().get(1));
        assertEquals(1, dsl.subject().specialStatusCounts().get(2));
        assertTrue(dsl.allUnits().get(3).front());
        assertTrue(dsl.overDrive());
        assertEquals(1, dsl.enemyCount());
    }

    @Test
    void enemySubjectExposesWeaknessesAndDeathState() {
        EnemyResistancesIr resistances = EnemyResistancesIr.fromRaw(
                Map.of("Fire", -50, "Ice", 20), Map.of(), false, List.of());
        EnemySetup enemy = new EnemySetup(
                "target",
                100,
                1.0,
                0,
                0,
                1.0,
                resistances,
                List.of(new EnemyBarIr("dp", 100, "main", false)),
                List.of(new EnemyBarIr("hp", 200, "main", false)),
                null,
                100.0,
                300.0,
                1,
                100);
        BattleContext base = BattleContext.dummy(BattleMode.EX, 4, 100.0, 200.0);
        BattleContext ctx = new BattleContext(
                base.mode(), base.config(), base.party(), enemy, base.activeRules(),
                base.statusCatalog(), base.maxTurns());
        MutableBattleState state = new BattleSimulator().initialState(ctx).toMutable();
        state.setBroken(true);
        state.setEnemyDp(0.0);
        state.setEnemyHp(0.0);

        BattleDslState dsl = DslStateAdapter.toDslState(ctx, state.freeze(), -1);

        assertFalse(dsl.subject().player());
        assertTrue(dsl.subject().broken());
        assertTrue(dsl.subject().dead());
        assertTrue(dsl.subject().weakElements().contains("Fire"));
        assertFalse(dsl.subject().weakElements().contains("Ice"));
        assertEquals(0.0, dsl.subject().dpRate());
        assertEquals(0, dsl.enemyCount());
    }

    @Test
    void zeroEnemyDpProducesSafeDpRate() {
        BattleContext ctx = BattleContext.dummy(BattleMode.EX, 4, 0.0, 200.0);
        BattleRuntimeState state = new BattleSimulator().initialState(ctx);

        double dpRate = DslStateAdapter.toDslState(ctx, state, -1).subject().dpRate();

        assertEquals(0.0, dpRate);
        assertFalse(Double.isNaN(dpRate) || Double.isInfinite(dpRate));
    }

    @Test
    void statusCountsUseTypeIdAndFallBackToStatusId() {
        BattleContext base = BattleContext.dummy(BattleMode.EX, 2, 100.0, 200.0);
        StatusCatalog catalog = StatusCatalog.from(List.of(
                new SpecialStatusIr(244000020, 20, "SpecialStatus.AdditionalTurn", "AdditionalTurn",
                        "None", "Buff", "", false, false, false, false, false, false)));
        BattleContext ctx = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(), base.activeRules(), catalog, base.maxTurns());
        MutableBattleState state = new BattleSimulator().initialState(ctx).toMutable();
        state.addStatus(244000020, 1.0, 1, 0, 0, false, EffectExitCond.NONE);
        state.addStatus(999, 1.0, 1, 0, 0, false, EffectExitCond.NONE);

        Map<Integer, Integer> counts =
                DslStateAdapter.toDslState(ctx, state, 0).subject().specialStatusCounts();

        assertEquals(1, counts.get(20));
        assertEquals(1, counts.get(999));
        assertFalse(counts.containsKey(244000020));
    }

    @Test
    void reinforcedModeIsExposedForMutableAndFrozenStates() {
        BattleContext ctx = BattleContext.dummy(BattleMode.EX, 4, 100.0, 200.0);
        MutableBattleState state = new BattleSimulator().initialState(ctx).toMutable();
        state.setReinforcedMode(0, true, "Fire");

        BattleDslState mutableOn = DslStateAdapter.toDslState(ctx, state, 0);
        assertTrue(mutableOn.subject().reinforcedMode());
        assertFalse(mutableOn.allUnits().get(1).reinforcedMode());
        assertTrue(EVALUATOR.evaluate("IsReinforcedMode()", mutableOn));

        BattleDslState frozenOn = DslStateAdapter.toDslState(ctx, state.freeze(), 0);
        assertTrue(frozenOn.subject().reinforcedMode());
        assertFalse(frozenOn.allUnits().get(1).reinforcedMode());
        assertTrue(EVALUATOR.evaluate("IsReinforcedMode()", frozenOn));

        state.setReinforcedMode(0, false, "Fire");

        BattleDslState mutableOff = DslStateAdapter.toDslState(ctx, state, 0);
        assertFalse(mutableOff.subject().reinforcedMode());
        assertFalse(EVALUATOR.evaluate("IsReinforcedMode()", mutableOff));

        BattleDslState frozenOff = DslStateAdapter.toDslState(ctx, state.freeze(), 0);
        assertFalse(frozenOff.subject().reinforcedMode());
        assertFalse(EVALUATOR.evaluate("IsReinforcedMode()", frozenOff));
    }
}
