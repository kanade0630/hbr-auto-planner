package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.hbr.planner.model.BattleMode;
import org.junit.jupiter.api.Test;

class BattleSimulatorSmokeTest {

    private final BattleSimulator simulator = new BattleSimulator();

    private static BattleContext context() {
        return new BattleContext(BattleMode.NORMAL, 6, 12, 0.0, 10_000.0, 250_000.0);
    }

    @Test
    void initialStateMatchesContext() {
        BattleContext ctx = context();
        BattleRuntimeState state = simulator.initialState(ctx);

        assertEquals(6, state.partySize());
        assertEquals(1, state.enemyCount());
        assertEquals(0, state.turn());
        assertEquals(0.0, state.odGauge());
        assertEquals(0.0, state.destructionRate());
        assertEquals(10_000.0, state.enemyDp(0));
        assertEquals(250_000.0, state.enemyHp(0));
        for (int index = 0; index < state.partySize(); index++) {
            assertEquals(0, state.sp(index));
            assertEquals(index < 3 ? 1 : 0, state.frontSlot(index));
        }
    }

    @Test
    void stepTurnAdvancesTurnAndRecoversSpWithoutMutatingInput() {
        BattleContext ctx = context();
        BattleRuntimeState initial = simulator.initialState(ctx);
        long initialHash = initial.stateHash();

        BattleRuntimeState next = simulator.stepTurn(ctx, initial);

        assertEquals(1, next.turn());
        assertEquals(0, initial.turn());
        assertEquals(initialHash, initial.stateHash());
        for (int index = 0; index < next.partySize(); index++) {
            assertEquals(2, next.sp(index));
            assertEquals(0, initial.sp(index));
        }
        assertNotEquals(initial, next);
    }

    @Test
    void stepTurnCapsSpAtTwenty() {
        BattleContext ctx = context();
        BattleRuntimeState state = simulator.initialState(ctx);
        for (int turn = 0; turn < 15; turn++) {
            state = simulator.stepTurn(ctx, state);
        }

        assertEquals(15, state.turn());
        for (int index = 0; index < state.partySize(); index++) {
            assertEquals(20, state.sp(index));
        }
    }

    @Test
    void copyIsolatesPrimitiveArrays() {
        BattleContext ctx = context();
        BattleRuntimeState original = simulator.initialState(ctx);
        BattleRuntimeState clone = original.copy();

        assertNotSame(original, clone);
        assertEquals(original, clone);
        assertEquals(original.stateHash(), clone.stateHash());

        clone.withSp(0, 19);
        assertEquals(0, original.sp(0));

        BattleRuntimeState mutated = original.withSp(0, 19);
        assertNotSame(original, mutated);
        assertEquals(19, mutated.sp(0));
        assertEquals(0, original.sp(0));
        assertNotEquals(original.stateHash(), mutated.stateHash());
    }

    @Test
    void stateHashIsDeterministic() {
        BattleContext ctx = context();
        BattleRuntimeState first = simulator.initialState(ctx);
        BattleRuntimeState second = simulator.initialState(ctx);

        assertEquals(first.stateHash(), second.stateHash());
        assertEquals(first.stateHash(), first.copy().stateHash());
        assertEquals(simulator.stepTurn(ctx, first).stateHash(),
                simulator.stepTurn(ctx, second).stateHash());
    }

    @Test
    void contextValidationRejectsInvalidArguments() {
        assertThrows(IllegalArgumentException.class,
                () -> new BattleContext(BattleMode.NORMAL, 0, 12, 0.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new BattleContext(BattleMode.NORMAL, 6, 0, 0.0, 1.0, 1.0));
        assertThrows(IllegalArgumentException.class,
                () -> new BattleContext(null, 6, 12, 0.0, 1.0, 1.0));
    }
}
