package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.hbr.planner.model.BattleMode;
import org.junit.jupiter.api.Test;

class BattleSimulatorSmokeTest {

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
        assertEquals(100.0, state.breakRate());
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
}
