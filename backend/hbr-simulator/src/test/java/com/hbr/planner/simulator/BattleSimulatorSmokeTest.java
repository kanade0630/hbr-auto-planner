package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.StatusEngine;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import com.hbr.planner.simulator.turn.DefaultTurnFlow;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class BattleSimulatorSmokeTest {

    private static final int ENEMY_SKILL_ID = 9001;

    @Test
    void initialStateInitializesAllMembersAndEnemy() {
        BattleContext ctx = BattleContext.dummy(BattleMode.EX, 12, 10_000.0, 250_000.0);
        BattleRuntimeState state = new BattleSimulator().initialState(ctx);

        assertEquals(0, state.turn());
        assertEquals(TurnKind.NORMAL, state.turnKind());
        assertArrayEquals(new int[] {1, 1, 1, 1, 1, 1}, state.sp());
        assertArrayEquals(new int[] {0, 1, 2, 3, 4, 5}, state.order());
        assertEquals(10_000.0, state.enemyDp());
        assertEquals(250_000.0, state.enemyHp());
        assertEquals(1.0, state.breakRate());
        assertFalse(state.broken());
        assertEquals(0, state.statusCount());
    }

    @Test
    void stateHashIsDeterministicForEquivalentStates() {
        BattleContext ctx = BattleContext.dummy(BattleMode.NORMAL, 5, 1_000.0, 2_000.0);
        BattleSimulator simulator = new BattleSimulator();

        BattleRuntimeState first = simulator.initialState(ctx);
        BattleRuntimeState second = simulator.initialState(ctx);

        assertEquals(first.stateHash(), second.stateHash());
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
    }

    @Test
    void dummyContextValidatesArguments() {
        assertThrows(NullPointerException.class,
                () -> BattleContext.dummy(null, 1, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> BattleContext.dummy(BattleMode.EX, 0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> BattleContext.dummy(BattleMode.EX, 1, -1.0, 1.0));
    }

    @Test
    void defaultTurnFlowAdvancesTurnAndRecoversSp() {
        BattleSimulator simulator = new BattleSimulator();
        BattleContext ctx = BattleContext.dummy(BattleMode.EX, 2, 100.0, 100.0);
        BattleRuntimeState state = simulator.initialState(ctx);

        TurnResult result = simulator.stepTurn(ctx, state);
        assertEquals(1, result.state().turn());
        assertArrayEquals(new int[] {3, 3, 3, 3, 3, 3}, result.state().sp());
    }

    @Test
    void enemyPreemptiveAppliesOnlySelfParts() {
        RecordingEffectApplier applier = new RecordingEffectApplier();
        BattleSimulator simulator = simulatorWith(applier);
        BattleContext ctx = preemptiveContext(
                new EnemyPatternEntryIr(1, "", 0, true, false, 1, "", List.of(ENEMY_SKILL_ID)));

        simulator.initialState(ctx);

        assertEquals(List.of("pre-self", "post-self"), applier.labels());
        EffectSource source = applier.sources.getFirst();
        assertEquals(BattleRuntimeState.ENEMY_TARGET_INDEX, source.ownerIndex());
        assertEquals(ENEMY_SKILL_ID, source.skillId());
        assertEquals(1, source.skillLevel());
        assertEquals(BattleRuntimeState.ENEMY_TARGET_INDEX, source.targetIndex());
        assertEquals(EffectTiming.ON_BATTLE_START, source.timing());
        assertFalse(source.fromPassive());
    }

    @Test
    void enemyPreemptiveSkipsNonPreemptiveAndUnsatisfiedConditions() {
        RecordingEffectApplier applier = new RecordingEffectApplier();
        BattleSimulator simulator = simulatorWith(applier);

        simulator.initialState(preemptiveContext(
                new EnemyPatternEntryIr(1, "", 0, false, false, 1, "", List.of(ENEMY_SKILL_ID))));
        assertTrue(applier.labels().isEmpty());

        simulator.initialState(preemptiveContext(
                new EnemyPatternEntryIr(
                        1, "", 0, true, false, 1, "IsPlayer()", List.of(ENEMY_SKILL_ID))));
        assertTrue(applier.labels().isEmpty());
    }

    private static BattleSimulator simulatorWith(EffectApplier applier) {
        StatusEngine statusEngine = new DefaultStatusEngine();
        DefaultActionResolver actionResolver = new DefaultActionResolver(statusEngine, applier);
        return new BattleSimulator(
                statusEngine, applier, actionResolver,
                new DefaultTurnFlow(statusEngine, actionResolver, applier));
    }

    private static BattleContext preemptiveContext(EnemyPatternEntryIr entry) {
        CompiledSkill skill = new CompiledSkill(
                ENEMY_SKILL_ID, "enemy-skill", null, null, 1, null, null, 0, 1, 0, false, false,
                List.of(), null, "", "", "", List.of(),
                List.of(part("pre-self", TargetType.SELF), part("pre-all", TargetType.ALL)),
                List.of(part("attack", TargetType.SINGLE)),
                List.of(part("post-self", TargetType.SELF)));
        EnemySetup enemy = new EnemySetup(
                "preemptive",
                200,
                1.0,
                0,
                0,
                10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 100, "main", false)),
                List.of(new EnemyBarIr("hp", 200, "main", false)),
                null,
                1.0,
                3.0,
                1,
                100,
                List.of(skill),
                List.of(entry));
        BattleContext base = BattleContext.dummy(BattleMode.EX, 4, 100.0, 200.0);
        return new BattleContext(
                base.mode(), base.config(), base.party(), enemy, base.activeRules(),
                base.statusCatalog(), base.maxTurns());
    }

    private static CompiledSkillPart part(String label, TargetType targetType) {
        return new CompiledSkillPart(
                label,
                new EffectPrimitive.MindEyeModifier("enemy"),
                targetType,
                "",
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                0,
                0,
                null,
                null,
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                null);
    }

    private static final class RecordingEffectApplier implements EffectApplier {

        private final List<EffectSource> sources = new ArrayList<>();
        private final List<String> partLabels = new ArrayList<>();

        @Override
        public void applyPart(
                BattleContext ctx,
                MutableBattleState st,
                EffectSource source,
                CompiledSkillPart part,
                List<TurnLogEntry> log) {
            sources.add(source);
            partLabels.add(part.label());
        }

        private List<String> labels() {
            return List.copyOf(partLabels);
        }
    }
}
