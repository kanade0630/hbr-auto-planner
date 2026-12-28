package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.CritDamageConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyBaseParamIr;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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

    @Test
    void newArrayFieldsAreDefensiveCopiesAndIsolatedAcrossFreezeAndCopy() {
        MutableBattleState mutable = initial().toMutable();
        mutable.setReinforcedMode(0, true, "Fire");
        mutable.setDivineMightMode(1, true);
        mutable.setEnemyInscriptionDamage(123.0);
        mutable.setEnemyInscriptionHits(4);

        boolean[] modes = mutable.reinforcedMode();
        modes[0] = false;
        String[] elements = mutable.reinforcedElement();
        elements[0] = "Ice";
        boolean[] divine = mutable.divineMightMode();
        divine[1] = false;
        assertTrue(mutable.reinforcedMode(0));
        assertEquals("Fire", mutable.reinforcedElement(0));
        assertTrue(mutable.divineMightMode(1));

        BattleRuntimeState frozen = mutable.freeze();
        boolean[] frozenModes = frozen.reinforcedMode();
        frozenModes[0] = false;
        String[] frozenElements = frozen.reinforcedElement();
        frozenElements[0] = "Ice";
        boolean[] frozenDivine = frozen.divineMightMode();
        frozenDivine[1] = false;
        assertTrue(frozen.reinforcedMode(0));
        assertEquals("Fire", frozen.reinforcedElement(0));
        assertTrue(frozen.divineMightMode(1));

        BattleRuntimeState copy = frozen.copy();
        assertEquals(frozen, copy);
        assertEquals(frozen.stateHash(), copy.stateHash());

        mutable.setReinforcedMode(0, false, "Fire");
        mutable.setDivineMightMode(1, false);
        mutable.setEnemyInscriptionDamage(999.0);
        mutable.setEnemyInscriptionHits(9);
        assertTrue(frozen.reinforcedMode(0));
        assertTrue(frozen.divineMightMode(1));
        assertEquals(123.0, frozen.enemyInscriptionDamage());
        assertEquals(4, frozen.enemyInscriptionHits());

        MutableBattleState roundTrip = frozen.toMutable();
        roundTrip.setReinforcedElement(0, "Light");
        assertEquals("Fire", frozen.reinforcedElement(0));
        assertEquals("Light", roundTrip.reinforcedElement(0));
    }

    @Test
    void setReinforcedModeWithElementNormalizesValues() {
        MutableBattleState state = initial().toMutable();

        state.setReinforcedMode(0, true, "Fire");
        assertTrue(state.reinforcedMode(0));
        assertEquals("Fire", state.reinforcedElement(0));

        state.setReinforcedMode(1, true, null);
        assertTrue(state.reinforcedMode(1));
        assertEquals("", state.reinforcedElement(1));

        state.setReinforcedMode(0, false, "Fire");
        assertFalse(state.reinforcedMode(0));
        assertEquals("", state.reinforcedElement(0));

        state.setReinforcedElement(2, null);
        assertEquals("", state.reinforcedElement(2));
    }

    @Test
    void enemyInscriptionFieldsAreClamped() {
        MutableBattleState state = initial().toMutable();
        assertEquals(0.0, state.enemyInscriptionDamage());
        assertEquals(0, state.enemyInscriptionHits());

        state.setEnemyInscriptionDamage(-5.0);
        assertEquals(0.0, state.enemyInscriptionDamage());
        state.setEnemyInscriptionDamage(Double.NaN);
        assertEquals(0.0, state.enemyInscriptionDamage());
        state.setEnemyInscriptionDamage(Double.POSITIVE_INFINITY);
        assertEquals(0.0, state.enemyInscriptionDamage());
        state.setEnemyInscriptionDamage(-0.0);
        assertEquals(
                Double.doubleToRawLongBits(0.0),
                Double.doubleToRawLongBits(state.enemyInscriptionDamage()));
        state.setEnemyInscriptionDamage(3_000_000_000.0);
        assertEquals(2_000_000_000.0, state.enemyInscriptionDamage());
        state.setEnemyInscriptionDamage(12.5);
        assertEquals(12.5, state.enemyInscriptionDamage());

        state.setEnemyInscriptionHits(-3);
        assertEquals(0, state.enemyInscriptionHits());
        state.setEnemyInscriptionHits(7);
        assertEquals(7, state.enemyInscriptionHits());
    }

    @Test
    void newFieldsParticipateInEqualityAndHashes() {
        BattleRuntimeState base = initial();
        assertEquals(base, base.copy());

        MutableBattleState reinforced = base.toMutable();
        reinforced.setReinforcedMode(0, true, "Fire");
        assertChanged(base, reinforced.freeze());

        MutableBattleState element = base.toMutable();
        element.setReinforcedElement(0, "Fire");
        assertChanged(base, element.freeze());

        MutableBattleState divine = base.toMutable();
        divine.setDivineMightMode(0, true);
        assertChanged(base, divine.freeze());

        MutableBattleState damage = base.toMutable();
        damage.setEnemyInscriptionDamage(1.0);
        assertChanged(base, damage.freeze());

        MutableBattleState hits = base.toMutable();
        hits.setEnemyInscriptionHits(1);
        assertChanged(base, hits.freeze());
    }

    private static void assertChanged(BattleRuntimeState base, BattleRuntimeState changed) {
        assertNotEquals(base, changed);
        assertNotEquals(base.hashCode(), changed.hashCode());
        assertNotEquals(base.stateHash(), changed.stateHash());
    }

    @Test
    void enemySetupKeepsSkillsAndPattern() {
        CompiledSkill skill = skill(1);
        EnemyPatternEntryIr entry = new EnemyPatternEntryIr(
                1, "", 0, true, false, 1, "", List.of(1));
        EnemyResistancesIr resistances =
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of());
        List<EnemyBarIr> dpBars = List.of(new EnemyBarIr("dp", 100, "e", false));
        List<EnemyBarIr> hpBars = List.of(new EnemyBarIr("hp", 200, "e", false));

        EnemySetup compat = new EnemySetup(
                "e", 200, 1.0, 0, 0, 10.0, resistances, dpBars, hpBars,
                null, 1.0, 3.0, 1, 100);
        assertTrue(compat.skills().isEmpty());
        assertTrue(compat.pattern().isEmpty());

        EnemySetup nullable = new EnemySetup(
                "e", 200, 1.0, 0, 0, 10.0, resistances, dpBars, hpBars,
                null, 1.0, 3.0, 1, 100, null, null);
        assertTrue(nullable.skills().isEmpty());
        assertTrue(nullable.pattern().isEmpty());

        List<CompiledSkill> skills = new ArrayList<>(List.of(skill));
        List<EnemyPatternEntryIr> pattern = new ArrayList<>(List.of(entry));
        EnemySetup full = new EnemySetup(
                "e", 200, 1.0, 0, 0, 10.0, resistances, dpBars, hpBars,
                null, 1.0, 3.0, 1, 100, skills, pattern);
        skills.clear();
        pattern.clear();
        assertEquals(1, full.skills().size());
        assertEquals(1, full.pattern().size());
        assertThrows(UnsupportedOperationException.class, () -> full.skills().add(skill));

        CompiledEnemy compiled = new CompiledEnemy(
                1,
                "e",
                null,
                new EnemyBaseParamIr(100, 200, 200, 1.0, 10, 300, 100, 1, 100, 0, 0),
                resistances,
                List.of(),
                List.of(),
                0,
                null,
                List.of(skill),
                List.of(entry));
        EnemySetup fromCompiled = EnemySetup.fromCompiled(compiled);
        assertEquals(1, fromCompiled.skills().size());
        assertEquals(1, fromCompiled.pattern().size());
        assertEquals(100.0, fromCompiled.initialDp());
    }

    @Test
    void actionChoiceNormalizesSelectedElement() {
        ActionChoice compat = new ActionChoice(0, 1, -1);
        assertEquals("", compat.selectedElement());
        assertFalse(compat.damageLimiterOn());

        assertEquals("Fire", new ActionChoice(0, 1, -1, "  Fire  ", true).selectedElement());
        assertEquals("", new ActionChoice(0, 1, -1, null, true).selectedElement());
        assertThrows(IllegalArgumentException.class, () -> new ActionChoice(-1, 1, -1, "", false));
    }

    @Test
    void turnDecisionNormalizesRoleAbilityActivations() {
        TurnDecision compat = new TurnDecision(0, List.of(), List.of(), 0);
        assertTrue(compat.roleAbilityActivations().isEmpty());
        assertTrue(new TurnDecision(0, List.of(), List.of(), 0, null)
                .roleAbilityActivations().isEmpty());

        List<Integer> activations = new ArrayList<>(List.of(0, 2));
        TurnDecision decision = new TurnDecision(0, List.of(), List.of(), 0, activations);
        activations.clear();
        assertEquals(List.of(0, 2), decision.roleAbilityActivations());
        assertThrows(
                UnsupportedOperationException.class,
                () -> decision.roleAbilityActivations().add(1));

        assertThrows(
                IllegalArgumentException.class,
                () -> new TurnDecision(0, List.of(), List.of(), 0, List.of(-1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new TurnDecision(
                        0, List.of(), List.of(), 0, Arrays.asList((Integer) null)));
    }

    @Test
    void effectSourceNormalizesSelectedElement() {
        EffectSource compat = new EffectSource(
                0, 1, 1, 0, EffectTiming.ON_BATTLE_START, false);
        assertEquals("", compat.selectedElement());
        assertEquals("", new EffectSource(
                0, 1, 1, 0, EffectTiming.ON_BATTLE_START, false, null).selectedElement());
        assertEquals("Fire", new EffectSource(
                0, 1, 1, 0, EffectTiming.ON_BATTLE_START, false, "Fire").selectedElement());
    }

    @Test
    void modifierSnapshotNormalizesTakenDamageLimit() {
        assertEquals(0.0, ModifierSnapshot.empty().takenDamageLimit());

        ModifierSnapshot compat20 = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0, "");
        assertEquals(0.0, compat20.takenDamageLimit());

        ModifierSnapshot compat24 = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0, "",
                0.0, 0.0, 1.0, "");
        assertEquals(0.0, compat24.takenDamageLimit());

        assertEquals(500.0, snapshotWithLimit(500.0).takenDamageLimit());
        assertEquals(0.0, snapshotWithLimit(0.0).takenDamageLimit());
        assertEquals(0.0, snapshotWithLimit(-1.0).takenDamageLimit());
        assertEquals(0.0, snapshotWithLimit(-0.0).takenDamageLimit());
        assertEquals(0.0, snapshotWithLimit(Double.NaN).takenDamageLimit());
        assertEquals(0.0, snapshotWithLimit(Double.POSITIVE_INFINITY).takenDamageLimit());
    }

    private static ModifierSnapshot snapshotWithLimit(double takenDamageLimit) {
        return new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0, "",
                0.0, 0.0, 1.0, "", takenDamageLimit);
    }

    @Test
    void statusEngineConsumeTakenDamageLimitDefaultsToFalse() {
        StatusEngine engine = new StatusEngine() {

            @Override
            public void apply(BattleContext ctx, MutableBattleState st, StatusApplication application) {
            }

            @Override
            public ModifierSnapshot modifiersFor(
                    BattleContext ctx,
                    MutableBattleState st,
                    int attackerIndex,
                    AttackProfile profile) {
                return ModifierSnapshot.empty();
            }

            @Override
            public void onAttackSkillUsed(
                    BattleContext ctx,
                    MutableBattleState st,
                    int attackerIndex,
                    AttackProfile profile) {
            }

            @Override
            public void onPlayerTurnEnd(
                    BattleContext ctx, MutableBattleState st, TurnKind turnKind, int actorMask) {
            }

            @Override
            public void onEnemyTurnEnd(BattleContext ctx, MutableBattleState st) {
            }

            @Override
            public int dispel(
                    BattleContext ctx,
                    MutableBattleState st,
                    int targetIndex,
                    boolean buffs,
                    boolean debuffs,
                    int maxCount) {
                return 0;
            }
        };

        assertFalse(engine.consumeTakenDamageLimit(
                context(), initial().toMutable(), BattleRuntimeState.ENEMY_TARGET_INDEX));
    }

    private static CompiledSkill skill(int id) {
        return new CompiledSkill(
                id, "skill", null, null, 1, null, null, 0, 1, 0, false, false,
                List.of(), null, "", "", "", List.of(), List.of(), List.of(), List.of());
    }
}
