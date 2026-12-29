package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.spi.ActionOutcome;
import com.hbr.planner.simulator.spi.ActionResolver;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import com.hbr.planner.simulator.spi.TurnFlow;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import com.hbr.planner.simulator.turn.DefaultTurnFlow;
import java.util.List;
import org.junit.jupiter.api.Test;

class StubContractsTest {

    @Test
    void defaultStatusEngineMethodsExecuteWithoutStubExceptions() {
        DefaultStatusEngine engine = new DefaultStatusEngine();
        assertNotNull(engine);
        BattleContext ctx = BattleContext.dummy(BattleMode.EX, 2, 1.0, 1.0);
        MutableBattleState state = new BattleSimulator().initialState(ctx).toMutable();
        StatusApplication application = new StatusApplication(
                1, "x", 1.0, 1, 0, 0, false, EffectExitCond.NONE, "");
        engine.apply(ctx, state, application);
        assertEquals(1, state.statusCount());
        assertNotNull(engine.modifiersFor(ctx, state, 0,
                new AttackProfile(1, "", List.of(), 1, false, 0)));
        engine.onAttackSkillUsed(ctx, state, 0,
                new AttackProfile(1, "", List.of(), 1, false, 0));
        engine.onPlayerTurnEnd(ctx, state, TurnKind.NORMAL, 0);
        engine.onEnemyTurnEnd(ctx, state);
        engine.dispel(ctx, state, 0, true, false, 1);
        assertTrue(state.statusCount() <= 1);
    }

    @Test
    void defaultActionStubsValidateDependenciesAndExecute() {
        StatusEngine engine = new DefaultStatusEngine();
        EffectApplier applier = new DefaultEffectApplier(engine);
        assertThrows(NullPointerException.class, () -> new DefaultEffectApplier(null));
        DefaultActionResolver resolver = new DefaultActionResolver(engine, applier);
        assertThrows(NullPointerException.class, () -> new DefaultActionResolver(engine, null));
        BattleContext ctx = BattleContext.dummy(BattleMode.EX, 2, 1.0, 1.0);
        MutableBattleState state = new BattleSimulator().initialState(ctx).toMutable();
        assertThrows(NullPointerException.class, () -> applier.applyPart(
                ctx, state, new EffectSource(0, 1, 1, 0, null, false), null, List.of()));
        assertTrue(resolver.validate(
                ctx, state, new ActionChoice(0, -1, BattleRuntimeState.ENEMY_TARGET_INDEX)).isEmpty());
        assertTrue(resolver.resolve(
                ctx, state, new ActionChoice(0, -1, BattleRuntimeState.ENEMY_TARGET_INDEX),
                new java.util.ArrayList<>()).valid());
    }

    @Test
    void actionChoiceAcceptsEnemyTargetAndRejectsSmallerIndices() {
        // 多敌机制下允许选择敌方槽位 0/1/2（-1/-2/-3），更小索引应抛出异常。
        ActionChoice enemySlot0 = new ActionChoice(0, -1, BattleRuntimeState.ENEMY_SLOT_0);
        ActionChoice enemySlot1 = new ActionChoice(0, -1, BattleRuntimeState.ENEMY_SLOT_1);
        ActionChoice enemySlot2 = new ActionChoice(0, -1, BattleRuntimeState.ENEMY_SLOT_2);
        assertEquals(BattleRuntimeState.ENEMY_SLOT_0, enemySlot0.targetIndex());
        assertEquals(BattleRuntimeState.ENEMY_SLOT_1, enemySlot1.targetIndex());
        assertEquals(BattleRuntimeState.ENEMY_SLOT_2, enemySlot2.targetIndex());
        assertThrows(IllegalArgumentException.class,
                () -> new ActionChoice(0, -1, BattleRuntimeState.ENEMY_SLOT_2 - 1));
    }

    @Test
    void defaultTurnFlowExecutesWithoutStubException() {
        StatusEngine engine = new DefaultStatusEngine();
        EffectApplier applier = new DefaultEffectApplier(engine);
        ActionResolver resolver = new DefaultActionResolver(engine, applier);
        DefaultTurnFlow flow = new DefaultTurnFlow(engine, resolver, applier);
        BattleContext ctx = BattleContext.dummy(BattleMode.EX, 2, 1.0, 1.0);
        BattleRuntimeState state = new BattleSimulator().initialState(ctx);

        assertEquals(1, flow.step(ctx, state, TurnDecision.empty()).state().turn());
    }
}
