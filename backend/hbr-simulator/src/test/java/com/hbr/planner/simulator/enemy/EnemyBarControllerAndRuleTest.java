package com.hbr.planner.simulator.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.EffectApplier;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 敌方血条与高分挑战规则应用测试。 */
class EnemyBarControllerAndRuleTest {

    @Test
    void multiDpBarsSwitchUntilLastBarBreaks() {
        EnemySetup enemy = new EnemySetup(
                "multi-dp", 200, 1.0, 0, 0, 10.0,
                EnemySetup.dummy(1, 1).resistances(),
                List.of(new EnemyBarIr("dp", 100, "a", false),
                        new EnemyBarIr("dp", 200, "b", false),
                        new EnemyBarIr("dp", 300, "c", false)),
                List.of(new EnemyBarIr("hp", 1000, "hp", false)),
                null, 100, 300, 1, 100);
        BattleContext ctx = context(enemy, List.of(), StatusCatalog.empty());
        MutableBattleState st = newState(ctx);

        EnemyBarController.BarTransition first =
                EnemyBarController.applyPostAttackBars(enemy, st, 0.0, 1000.0, true);
        assertTrue(first.dpBarSwitched());
        assertTrue(first.dpBroken());
        assertFalse(first.enemyDefeated());
        assertEquals(1, first.barIndex());
        assertEquals(200.0, st.enemyDp());
        assertFalse(st.broken());
        assertEquals(1000.0, st.enemyHp());

        EnemyBarController.BarTransition second =
                EnemyBarController.applyPostAttackBars(enemy, st, 0.0, 1000.0, true);
        assertTrue(second.dpBarSwitched());
        assertEquals(2, second.barIndex());
        assertEquals(300.0, st.enemyDp());
        assertFalse(st.broken());

        EnemyBarController.BarTransition third =
                EnemyBarController.applyPostAttackBars(enemy, st, 0.0, 900.0, true);
        assertFalse(third.dpBarSwitched());
        assertTrue(third.dpBroken());
        assertTrue(st.broken());
        assertEquals(900.0, st.enemyHp());
    }

    @Test
    void multiHpBarsSwitchUntilLastBarIsDefeated() {
        EnemySetup enemy = new EnemySetup(
                "multi-hp", 200, 1.0, 0, 0, 10.0,
                EnemySetup.dummy(1, 1).resistances(),
                List.of(),
                List.of(new EnemyBarIr("hp", 100, "a", false),
                        new EnemyBarIr("hp", 200, "b", false),
                        new EnemyBarIr("hp", 300, "c", false)),
                null, 100, 300, 1, 100);
        BattleContext ctx = context(enemy, List.of(), StatusCatalog.empty());
        MutableBattleState st = newState(ctx);

        EnemyBarController.BarTransition first =
                EnemyBarController.applyPostAttackBars(enemy, st, 0.0, 0.0, false);
        assertTrue(first.hpBarSwitched());
        assertEquals(1, first.barIndex());
        assertEquals(200.0, st.enemyHp());
        assertFalse(first.enemyDefeated());

        EnemyBarController.BarTransition second =
                EnemyBarController.applyPostAttackBars(enemy, st, 0.0, 0.0, false);
        assertTrue(second.hpBarSwitched());
        assertEquals(2, second.barIndex());
        assertEquals(300.0, st.enemyHp());

        EnemyBarController.BarTransition third =
                EnemyBarController.applyPostAttackBars(enemy, st, 0.0, 0.0, false);
        assertFalse(third.hpBarSwitched());
        assertTrue(third.enemyDefeated());
        assertEquals(2, third.barIndex());
    }

    @Test
    void noDpEnemyDoesNotReportDpBroken() {
        EnemySetup enemy = new EnemySetup(
                "no-dp", 200, 1.0, 0, 0, 10.0,
                EnemySetup.dummy(1, 1).resistances(),
                List.of(),
                List.of(new EnemyBarIr("hp", 100, "a", false),
                        new EnemyBarIr("hp", 200, "b", false)),
                null, 100, 300, 1, 100);
        BattleContext ctx = context(enemy, List.of(), StatusCatalog.empty());
        MutableBattleState st = newState(ctx);
        EnemyBarController.BarTransition transition =
                EnemyBarController.applyPostAttackBars(enemy, st, 0.0, 0.0, false);
        assertFalse(transition.dpBroken());
        assertTrue(transition.hpBarSwitched());
        assertEquals(1, transition.barIndex());
    }

    @Test
    void realFixturesHaveExpectedBarCountsAndTransitions() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledEnemy feeler = data.enemies().stream()
                .filter(enemy -> enemy.label().equals("Feeler_scoreattack_e"))
                .findFirst().orElseThrow();
        EnemySetup feelerSetup = EnemySetup.fromCompiled(feeler);
        assertEquals(3, feelerSetup.totalDpBars());
        assertEquals(1, feelerSetup.totalHpBars());

        CompiledEnemy kaleido = data.enemies().stream()
                .filter(enemy -> enemy.label().equals("KaleidoOuroboros_scoreattack97_h_40"))
                .findFirst().orElseThrow();
        EnemySetup kaleidoSetup = EnemySetup.fromCompiled(kaleido);
        assertEquals(0, kaleidoSetup.totalDpBars());
        assertEquals(6, kaleidoSetup.totalHpBars());
        BattleContext ctx = context(kaleidoSetup, List.of(), StatusCatalog.empty());
        MutableBattleState st = newState(ctx);
        for (int index = 0; index < 5; index++) {
            EnemyBarController.BarTransition transition =
                    EnemyBarController.applyPostAttackBars(kaleidoSetup, st, 0.0, 0.0, false);
            assertTrue(transition.hpBarSwitched());
            assertFalse(transition.enemyDefeated());
        }
        EnemyBarController.BarTransition finalTransition =
                EnemyBarController.applyPostAttackBars(kaleidoSetup, st, 0.0, 0.0, false);
        assertFalse(finalTransition.hpBarSwitched());
        assertTrue(finalTransition.enemyDefeated());
        assertTrue(EnemyBarController.isEnemyDefeated(kaleidoSetup, st));
    }

    @Test
    void elementShieldMitigationAndLayerConsumptionWork() {
        EnemySetup enemy = new EnemySetup(
                "shield", 200, 1.0, 0, 0, 10.0,
                EnemySetup.dummy(1, 1).resistances(),
                List.of(new EnemyBarIr("dp", 100, "dp", false)),
                List.of(new EnemyBarIr("hp", 1000, "hp", false)),
                new ElementShieldIr(0.99, 500, List.of("Fire", "Ice")),
                100, 300, 1, 100);
        BattleContext ctx = context(enemy, List.of(), StatusCatalog.empty());
        MutableBattleState st = newState(ctx);
        st.setElementShieldRemaining(2);

        EnemyBarController.ShieldMitigation matched =
                EnemyBarController.evaluateElementShield(enemy, st, List.of("fire"), false);
        assertFalse(matched.blocked());
        assertEquals(1.0, matched.damageMultiplier());
        assertEquals(500, matched.damageCap());
        assertEquals(500.0, EnemyBarController.applyShieldCap(900.0, matched));

        EnemyBarController.ShieldMitigation unmatched =
                EnemyBarController.evaluateElementShield(enemy, st, List.of("Thunder"), false);
        assertFalse(unmatched.blocked());
        assertEquals(0.01, unmatched.damageMultiplier(), 1e-9);
        assertEquals(9.0, EnemyBarController.applyShieldCap(900.0, unmatched), 1e-9);
        assertEquals(500.0, EnemyBarController.applyShieldCap(900.0,
                new EnemyBarController.ShieldMitigation(false, 1.0, 500, false, 1, "")), 1e-9);

        EnemyBarController.ShieldMitigation ignored =
                EnemyBarController.evaluateElementShield(enemy, st, List.of("Thunder"), true);
        assertFalse(ignored.blocked());
        assertTrue(ignored.ignoredByEffect());
        assertEquals(1.0, ignored.damageMultiplier());

        assertEquals(1, EnemyBarController.consumeElementShieldLayer(st));
        assertEquals(0, EnemyBarController.consumeElementShieldLayer(st));
        EnemyBarController.ShieldMitigation expired =
                EnemyBarController.evaluateElementShield(enemy, st, List.of("Thunder"), false);
        assertEquals(1.0, expired.damageMultiplier());
        assertFalse(expired.blocked());
    }

    @Test
    void scoreAttackRulesApplyAllKnownTypesAndSkipUnknown() {
        CompiledSkillPart buff = new CompiledSkillPart(
                "buff", new EffectPrimitive.AttackModifier("AttackUp", com.hbr.planner.model.ir.AttackModMode.ATTACK_UP, false),
                com.hbr.planner.model.ir.TargetType.ALLY_ALL, "", List.of(), List.of(0.2), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", com.hbr.planner.model.ir.EffectLimitType.NONE,
                        EffectExitCond.PLAYER_TURN_END, List.of(2)));
        List<ScoreAttackRuleIr> rules = List.of(
                rule(1, "MaxDpRate", 20, List.of(), List.of()),
                rule(2, "MaxHpRate", 50, List.of(), List.of()),
                rule(3, "MaxDamageRate", 25, List.of(EffectTiming.ON_BATTLE_START), List.of(buff)),
                rule(4, "SkillPart", 0, List.of(EffectTiming.ON_BATTLE_START), List.of(buff)),
                rule(5, "LimitTurnCount", 12, List.of(), List.of()),
                rule(6, "LimitMinOverDriveLv", 2, List.of(), List.of()),
                rule(7, "LimitSkillByUsedCount", 3, List.of(), List.of()),
                rule(8, "LimitHealSpByOverDrive", 5, List.of(), List.of()),
                rule(9, "RefParamUp", 10, List.of(), List.of()),
                rule(10, "CommandPattern", 0, List.of(), List.of()),
                rule(11, "UnknownRule", 0, List.of(), List.of()));
        EnemySetup enemy = EnemySetup.dummy(100, 1000);
        BattleContext ctx = context(enemy, rules, StatusCatalog.empty());
        MutableBattleState st = newState(ctx);
        List<CompiledSkillPart> applied = new ArrayList<>();
        EffectApplier applier = (c, state, source, part, log) -> {
            applied.add(part);
            log.add(new com.hbr.planner.simulator.TurnEventLog(
                    "RULE_PART", state.turn(), state.subTurn(), state.turnKind(), "规则效果已写入日志"));
        };

        ScoreAttackRuleApplier.RuleApplicationResult result =
                ScoreAttackRuleApplier.applyBattleStartRulesWithSummary(ctx, st, applier);
        assertEquals(120.0, st.enemyDp(), 1e-9);
        assertEquals(1500.0, st.enemyHp(), 1e-9);
        assertEquals(25.0, result.maxDamageRateOverride());
        assertEquals(12, result.turnLimitOverride());
        assertEquals(2, result.minOdLevelOverride());
        assertEquals(3, result.skillUseLimitOverride());
        assertEquals(5, result.odSpHealCapOverride());
        assertEquals(10, result.refParamUpPercent());
        assertTrue(result.hasCommandPatternOverride());
        assertEquals(2, result.appliedPartCount());
        assertEquals(2, applied.size());
        assertEquals(13, result.events().size());
        assertTrue(result.events().stream().anyMatch(event -> event.message().contains("规则效果已写入日志")));
        assertTrue(result.events().stream()
                .anyMatch(event -> event.message().contains("未知开场规则类型")));
    }

    @Test
    void defeatingSummonSlotClearsOnlyThatSlotStatusesAndResummonIsClean() {
        EnemySetup boss = EnemySetup.dummy(0, 1000);
        EnemySetup summon = new EnemySetup(
                "tentacle", 100, 1.0, 0, 0, 10.0,
                EnemySetup.dummy(1, 1).resistances(),
                List.of(),
                List.of(new EnemyBarIr("hp", 100, "hp", false)),
                null, 100, 300, 1, 100);
        BattleContext ctx = context(boss, List.of(), StatusCatalog.empty());
        MutableBattleState st = newState(ctx);

        int slot1 = st.summonEnemy(summon);
        int slot2 = st.summonEnemy(summon);
        assertEquals(1, slot1);
        assertEquals(2, slot2);

        int bossTarget = BattleRuntimeState.targetIndexForEnemySlot(0);
        int slot1Target = BattleRuntimeState.targetIndexForEnemySlot(slot1);
        int slot2Target = BattleRuntimeState.targetIndexForEnemySlot(slot2);

        // 分别在友方、主 Boss、槽位 1 和槽位 2 上挂载状态（含减益与刻印）。
        st.addStatus(100, 0.2, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END);
        st.addStatus(200, 0.3, 2, 0, bossTarget, false, EffectExitCond.ENEMY_TURN_END);
        st.addStatus(201, 0.3, 2, 0, slot1Target, false, EffectExitCond.ENEMY_TURN_END);
        st.addStatus(244000223, 1.0, 2, 0, slot1Target, false, EffectExitCond.NONE);
        st.addStatus(202, 0.3, 2, 0, slot2Target, false, EffectExitCond.ENEMY_TURN_END);
        st.addStatus(244000223, 1.0, 2, 0, slot2Target, false, EffectExitCond.NONE);

        // 击败槽位 1：应清除 -2 全部状态，保留 0、-1、-3。
        EnemyBarController.BarTransition t1 =
                EnemyBarController.applyPostAttackBars(summon, st, slot1, 0.0, 0.0, false);
        assertTrue(t1.enemyDefeated());
        assertFalse(st.enemyAlive(slot1));
        assertEquals(0, countStatusesForTarget(st, slot1Target));
        assertEquals(1, countStatusesForTarget(st, 0));
        assertEquals(1, countStatusesForTarget(st, bossTarget));
        assertEquals(2, countStatusesForTarget(st, slot2Target));

        // 击败槽位 2：应清除 -3 全部状态，保留 0、-1。
        EnemyBarController.BarTransition t2 =
                EnemyBarController.applyPostAttackBars(summon, st, slot2, 0.0, 0.0, false);
        assertTrue(t2.enemyDefeated());
        assertFalse(st.enemyAlive(slot2));
        assertEquals(0, countStatusesForTarget(st, slot2Target));
        assertEquals(1, countStatusesForTarget(st, 0));
        assertEquals(1, countStatusesForTarget(st, bossTarget));

        // 再次召唤复用槽位 1/2 时应无任何残留状态。
        int reused1 = st.summonEnemy(summon);
        int reused2 = st.summonEnemy(summon);
        assertEquals(1, reused1);
        assertEquals(2, reused2);
        assertEquals(0, countStatusesForTarget(st, slot1Target));
        assertEquals(0, countStatusesForTarget(st, slot2Target));

        // 击败主 Boss（槽位 0）时应保留其终局状态，避免影响单 Boss 回归断言。
        EnemyBarController.BarTransition tBoss =
                EnemyBarController.applyPostAttackBars(boss, st, 0, 0.0, 0.0, false);
        assertTrue(tBoss.enemyDefeated());
        assertFalse(st.enemyAlive(0));
        assertEquals(1, countStatusesForTarget(st, bossTarget));
    }

    @Test
    void summonEnemyDefensivelyClearsStaleStatusesOnReusedSlot() {
        EnemySetup boss = EnemySetup.dummy(0, 1000);
        EnemySetup summon = new EnemySetup(
                "tentacle", 100, 1.0, 0, 0, 10.0,
                EnemySetup.dummy(1, 1).resistances(),
                List.of(),
                List.of(new EnemyBarIr("hp", 100, "hp", false)),
                null, 100, 300, 1, 100);
        BattleContext ctx = context(boss, List.of(), StatusCatalog.empty());
        MutableBattleState st = newState(ctx);

        int bossTarget = BattleRuntimeState.ENEMY_SLOT_0;
        int slot1Target = BattleRuntimeState.ENEMY_SLOT_1;
        int slot2Target = BattleRuntimeState.ENEMY_SLOT_2;

        // 模拟未走 EnemyBarController 时槽位 1/2 已阵亡但残留旧状态。
        st.addStatus(200, 0.3, 2, 0, bossTarget, false, EffectExitCond.ENEMY_TURN_END);
        st.addStatus(201, 0.3, 2, 0, slot1Target, false, EffectExitCond.ENEMY_TURN_END);
        st.addStatus(244000223, 1.0, 2, 0, slot1Target, false, EffectExitCond.NONE);
        st.addStatus(202, 0.3, 2, 0, slot2Target, false, EffectExitCond.ENEMY_TURN_END);

        int reused1 = st.summonEnemy(summon);
        assertEquals(1, reused1);
        assertTrue(st.enemyAlive(1));
        assertEquals(0, countStatusesForTarget(st, slot1Target));
        assertEquals(1, countStatusesForTarget(st, bossTarget));
        assertEquals(1, countStatusesForTarget(st, slot2Target));

        int reused2 = st.summonEnemy(summon);
        assertEquals(2, reused2);
        assertTrue(st.enemyAlive(2));
        assertEquals(0, countStatusesForTarget(st, slot2Target));
        assertEquals(1, countStatusesForTarget(st, bossTarget));
    }

    private static int countStatusesForTarget(MutableBattleState st, int targetIndex) {
        int count = 0;
        for (int i = 0; i < st.statusCount(); i++) {
            if (st.statusTarget(i) == targetIndex) {
                count++;
            }
        }
        return count;
    }

    private static ScoreAttackRuleIr rule(
            int id, String type, int arg, List<EffectTiming> timings, List<CompiledSkillPart> parts) {
        return new ScoreAttackRuleIr(id, type, null, null, type, "Enemy", 0, 0, 0, arg, 0, timings, parts);
    }

    private static BattleContext context(
            EnemySetup enemy, List<ScoreAttackRuleIr> rules, StatusCatalog catalog) {
        return new BattleContext(
                BattleMode.NORMAL,
                BattleContext.dummy(BattleMode.NORMAL, 20, 1, 1).config(),
                BattleContext.dummy(BattleMode.NORMAL, 20, 1, 1).party(),
                enemy,
                rules,
                catalog,
                20);
    }

    private static MutableBattleState newState(BattleContext ctx) {
        BattleContext ruleFree = new BattleContext(
                ctx.mode(), ctx.config(), ctx.party(), ctx.enemy(), List.of(),
                ctx.statusCatalog(), ctx.maxTurns());
        return new com.hbr.planner.simulator.BattleSimulator().initialState(ruleFree).toMutable();
    }
}
