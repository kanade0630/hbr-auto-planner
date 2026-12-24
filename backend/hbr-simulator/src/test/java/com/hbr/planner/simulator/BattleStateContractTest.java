package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.core.damage.EquipmentConfig;
import java.util.List;
import org.junit.jupiter.api.Test;

class BattleStateContractTest {

    private static BattleContext context() {
        return BattleContext.dummy(BattleMode.EX, 10, 1_000.0, 2_000.0);
    }

    private static BattleRuntimeState initial() {
        return new BattleSimulator().initialState(context());
    }

    @Test
    void runtimeArraysAreDefensiveCopies() {
        BattleRuntimeState state = initial();
        int[] sp = state.sp();
        sp[0] = 99;
        state.statusIds();
        assertEquals(1, state.sp(0));
    }

    @Test
    void mutableCopyUsesCopyOnWriteForStatusPool() {
        MutableBattleState base = initial().toMutable();
        base.addStatus(1, 10.0, 2, 0, 0, false, EffectExitCond.NONE);
        BattleRuntimeState frozen = base.freeze();
        MutableBattleState copy = frozen.toMutable();

        copy.updateStatus(0, 20.0, 1);

        assertEquals(10.0, frozen.statusValues()[0]);
        assertEquals(2, frozen.statusRemainings()[0]);
        assertEquals(20.0, copy.statusValue(0));
    }

    @Test
    void freezeIsIsolatedFromSubsequentMutations() {
        MutableBattleState mutable = initial().toMutable();
        BattleRuntimeState frozen = mutable.freeze();
        mutable.setTurn(4);
        mutable.setEnemyHp(5.0);

        assertEquals(0, frozen.turn());
        assertEquals(2_000.0, frozen.enemyHp());
    }

    @Test
    void statusPoolSupportsOrderPreservingRemovalAndGrowth() {
        MutableBattleState state = initial().toMutable();
        for (int index = 0; index < 12; index++) {
            state.addStatus(index, index, 1, 0, index, index % 2 == 0, EffectExitCond.NONE);
        }
        assertEquals(12, state.statusCount());
        state.removeStatus(2);
        assertEquals(11, state.statusCount());
        assertArrayEquals(
                new int[] {0, 1, 3, 4, 5, 6, 7, 8, 9, 10, 11},
                state.statusIds());
        state.clearStatuses();
        assertEquals(0, state.statusCount());
    }

    @Test
    void swapAndOdQueueRespectOrdering() {
        MutableBattleState state = initial().toMutable();
        state.swapOrder(0, 2);
        assertArrayEquals(new int[] {2, 1, 0, 3, 4, 5}, state.order());
        state.enqueuePendingOd(1);
        state.enqueuePendingOd(2);
        assertEquals(1, state.pollPendingOd());
        assertEquals(2, state.pollPendingOd());
        assertEquals(0, state.pollPendingOd());
    }

    @Test
    void equalityAndHashCoverEveryField() {
        BattleContext ctx = BattleContext.dummy(BattleMode.EX, 10, 1_000.0, 2_000.0);
        CompiledSkill skill = new CompiledSkill(
                1, "skill", null, null, 1, null, null, 0, 1, 0, false, false,
                List.of(), null, "", "", "", List.of(), List.of(), List.of(), List.of());
        PartyMember member = new PartyMember(
                0, "member", 1, "", "", "", ctx.party().getFirst().stats(),
                List.of(new SkillLoadout(skill, 1, 2)), List.of(),
                new EquipmentConfig(false, false, false, 0), 0);
        java.util.ArrayList<PartyMember> party = new java.util.ArrayList<>(ctx.party());
        party.set(0, member);
        ctx = new BattleContext(
                ctx.mode(), ctx.config(), party, ctx.enemy(), ctx.activeRules(),
                ctx.statusCatalog(), ctx.maxTurns());
        BattleRuntimeState base = new BattleSimulator().initialState(ctx);
        assertEquals(base, base.copy());
        assertEquals(base.hashCode(), base.copy().hashCode());
        assertEquals(base.stateHash(), base.copy().stateHash());

        MutableBattleState changed = base.toMutable();
        changed.setTurn(1);
        changed.setSubTurn(2);
        changed.setTurnKind(TurnKind.EXTRA);
        changed.setSp(0, 3);
        changed.setEp(0, 4);
        changed.setDp(0, 5.0);
        changed.setHp(0, 6.0);
        changed.setToken(0, 7);
        changed.setOrder(0, 5);
        changed.setSkillUse(0, 0, 1);
        changed.setOdGauge(9.0);
        changed.setActiveOdLevel(1);
        changed.setOdTurnsRemaining(2);
        changed.enqueuePendingOd(3);
        changed.setExtraTurnMask(4);
        changed.setBarIndex(1);
        changed.setEnemyDp(8.0);
        changed.setEnemyHp(9.0);
        changed.setBreakRate(10.0);
        changed.setBroken(true);
        changed.setElementShieldRemaining(1);
        changed.addStatus(7, 8.0, 9, 0, 0, true, EffectExitCond.COUNT);
        changed.setTotalDamage(11.0);
        changed.setMaxSingleDamage(12.0);

        assertNotEquals(base, changed.freeze());
        assertNotEquals(base.hashCode(), changed.freeze().hashCode());
        assertNotEquals(base.stateHash(), changed.freeze().stateHash());
        assertTrue(changed.freeze().statusCount() == 1);
    }
}
