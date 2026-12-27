package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.AmplifierMode;
import com.hbr.planner.model.ir.AttackModMode;
import com.hbr.planner.model.ir.AttackVariant;
import com.hbr.planner.model.ir.ChargeModMode;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.DefenseModMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.EpModifyMode;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.PartMultipliers;
import com.hbr.planner.model.ir.ResistModMode;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.model.ir.ZoneModMode;
import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 模拟器核心机制 TDD 回归测试（P1-1..P1-4, P2-2..P2-4）。 */
class SimulatorMechanicsTest {

    private static final BattleDslEvaluator DSL = new BattleDslEvaluator();

    // ------------------------------------------------------------------ P1-1

    @Test
    void mindEyeBoostsDamageOnlyWhenHittingWeakness() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());
        BattleSimulator sim = new BattleSimulator();

        EnemySetup weakEnemy = enemyWithResistances(Map.of("fire", -50), 1.0, 3.0);
        EnemySetup neutralEnemy = enemyWithResistances(Map.of(), 1.0, 3.0);

        BattleContext weakCtx = customContext(BattleMode.NORMAL, catalog, weakEnemy, List.of(), List.of());
        BattleContext neutralCtx = customContext(BattleMode.NORMAL, catalog, neutralEnemy, List.of(), List.of());

        CompiledSkillPart mindEyePart = part(
                new EffectPrimitive.MindEyeModifier("MindEye"),
                TargetType.SELF, List.of(), List.of(0.5), List.of(), EffectExitCond.PLAYER_TURN_END, List.of(3));

        MutableBattleState weakBase = sim.initialState(weakCtx).toMutable();
        double weakWithout = sim.actionResolver()
                .resolve(weakCtx, weakBase, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();

        MutableBattleState weakWith = sim.initialState(weakCtx).toMutable();
        sim.effectApplier().applyPart(weakCtx, weakWith, selfSource(0), mindEyePart, new ArrayList<>());
        double weakBoosted = sim.actionResolver()
                .resolve(weakCtx, weakWith, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertEquals(weakWithout * 1.5, weakBoosted, weakWithout * 1e-6);

        MutableBattleState neutralBase = sim.initialState(neutralCtx).toMutable();
        double neutralWithout = sim.actionResolver()
                .resolve(neutralCtx, neutralBase, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();

        MutableBattleState neutralWith = sim.initialState(neutralCtx).toMutable();
        sim.effectApplier().applyPart(neutralCtx, neutralWith, selfSource(0), mindEyePart, new ArrayList<>());
        double neutralBoosted = sim.actionResolver()
                .resolve(neutralCtx, neutralWith, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertEquals(neutralWithout, neutralBoosted, 1e-6);
    }

    @Test
    void chargeBoostsDamageCritRateAndPopulatesDslCharging() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());
        BattleSimulator sim = new BattleSimulator();
        BattleContext ctx = customContext(BattleMode.NORMAL, catalog, EnemySetup.dummy(10_000, 10_000), List.of(), List.of());

        CompiledSkillPart chargePart = part(
                new EffectPrimitive.ChargeModifier("BuffCharge", ChargeModMode.BUFF_CHARGE),
                TargetType.SELF, List.of(), List.of(0.2, 0.3), List.of(0.2), EffectExitCond.COUNT, List.of(1));

        MutableBattleState baseState = sim.initialState(ctx).toMutable();
        assertFalse(DSL.evaluate("IsCharging()", DslStateAdapter.toDslState(ctx, baseState, 0)));
        double baseDmg = sim.actionResolver()
                .resolve(ctx, baseState, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();

        MutableBattleState chargedState = sim.initialState(ctx).toMutable();
        sim.effectApplier().applyPart(ctx, chargedState, selfSource(0), chargePart, new ArrayList<>());
        assertTrue(DSL.evaluate("IsCharging()", DslStateAdapter.toDslState(ctx, chargedState, 0)));
        assertTrue(DSL.evaluate("IsCharging()", DslStateAdapter.toDslState(ctx, chargedState.freeze(), 0)));

        ModifierSnapshot snap = sim.statusEngine().modifiersFor(
                ctx, chargedState, 0, new AttackProfile(-1, "Slash", List.of("Fire"), 1, true, -1));
        assertTrue(snap.charged());
        assertTrue(snap.critRateBonus() >= 20.0);

        double chargedDmg = sim.actionResolver()
                .resolve(ctx, chargedState, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertTrue(chargedDmg > baseDmg);
    }

    @Test
    void zoneBoostsMatchingElementOnlyAndPopulatesDslZone() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());
        BattleSimulator sim = new BattleSimulator();

        BattleContext fireCtx = customContextWithElement("Fire", catalog, EnemySetup.dummy(10_000, 10_000));
        BattleContext iceCtx = customContextWithElement("Ice", catalog, EnemySetup.dummy(10_000, 10_000));

        CompiledSkillPart fireZone = part(
                new EffectPrimitive.ZoneEffect("Zone", ZoneModMode.SET_ZONE, false),
                TargetType.FIELD, List.of("Fire"), List.of(1.65), List.of(), EffectExitCond.PLAYER_TURN_END, List.of(3));

        MutableBattleState fireBase = sim.initialState(fireCtx).toMutable();
        double fireWithout = sim.actionResolver()
                .resolve(fireCtx, fireBase, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();

        MutableBattleState fireWith = sim.initialState(fireCtx).toMutable();
        sim.effectApplier().applyPart(fireCtx, fireWith, selfSource(0), fireZone, new ArrayList<>());
        BattleDslState dsl = DslStateAdapter.toDslState(fireCtx, fireWith, 0);
        assertEquals("Fire", dsl.zone());
        assertTrue(DSL.evaluate("IsZone(Fire)", dsl));
        assertFalse(DSL.evaluate("IsZone(Ice)", dsl));
        assertEquals("Fire", DslStateAdapter.toDslState(fireCtx, fireWith.freeze(), 0).zone());

        double fireBoosted = sim.actionResolver()
                .resolve(fireCtx, fireWith, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertEquals(fireWithout * 1.65, fireBoosted, fireWithout * 1e-6);

        MutableBattleState iceBase = sim.initialState(iceCtx).toMutable();
        double iceWithout = sim.actionResolver()
                .resolve(iceCtx, iceBase, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        MutableBattleState iceWith = sim.initialState(iceCtx).toMutable();
        sim.effectApplier().applyPart(iceCtx, iceWith, selfSource(0), fireZone, new ArrayList<>());
        double iceBoosted = sim.actionResolver()
                .resolve(iceCtx, iceWith, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertEquals(iceWithout, iceBoosted, 1e-6);
    }

    // ------------------------------------------------------------------ P1-2

    @Test
    void initialStateAppliesScoreAttackRulesIntoStateAndBattle() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());
        BattleSimulator sim = new BattleSimulator();

        CompiledSkillPart startBuff = part(
                new EffectPrimitive.AttackModifier("AttackUp", AttackModMode.ATTACK_UP, false),
                TargetType.ALLY_ALL, List.of(), List.of(0.3), List.of(), EffectExitCond.ETERNAL, List.of(0));
        List<ScoreAttackRuleIr> rules = List.of(
                rule(1, "MaxDpRate", 20, List.of(), List.of()),
                rule(2, "MaxHpRate", 50, List.of(), List.of()),
                rule(3, "MaxDamageRate", 750, List.of(), List.of()),
                rule(4, "RefParamUp", 100, List.of(), List.of()),
                rule(5, "LimitMinOverDriveLv", 2, List.of(), List.of()),
                rule(6, "LimitSkillByUsedCount", 2, List.of(), List.of()),
                rule(7, "LimitHealSpByOverDrive", 5000, List.of(), List.of()),
                rule(8, "SkillPart", 0, List.of(EffectTiming.ON_BATTLE_START), List.of(startBuff)));

        CompiledSkill unlimitedSkill = dummySkill(500, 1, -1);
        BattleContext noRuleCtx = customContext(
                BattleMode.EX, catalog, EnemySetup.dummy(1000, 2000), List.of(unlimitedSkill), List.of());
        BattleContext ruleCtx = customContext(
                BattleMode.EX, catalog, EnemySetup.dummy(1000, 2000), List.of(unlimitedSkill), rules);

        BattleRuntimeState baseState = sim.initialState(noRuleCtx);
        BattleRuntimeState ruleState = sim.initialState(ruleCtx);

        assertEquals(1200.0, ruleState.enemyDp(), 1e-9);
        assertEquals(3000.0, ruleState.enemyHp(), 1e-9);
        assertTrue(ruleState.statusCount() >= 6, "ON_BATTLE_START SkillPart 应已施加增益");
        assertEquals(2, ruleState.skillUses()[0], "LimitSkillByUsedCount 应限制技能次数");

        // RefParamUp (+100 border) 应降低伤害
        double baseDmg = sim.actionResolver()
                .resolve(noRuleCtx, baseState.toMutable(), new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        double refDmg = sim.actionResolver()
                .resolve(ruleCtx, ruleState.toMutable(), new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertTrue(refDmg < baseDmg, "RefParamUp 提高敌方边界值后伤害应下降");

        // LimitMinOverDriveLv = 2 应拒绝 OD1
        MutableBattleState odReady = ruleState.toMutable();
        odReady.setOdGauge(300.0);
        assertThrows(IllegalArgumentException.class, () ->
                sim.stepTurn(ruleCtx, odReady.freeze(), new TurnDecision(1, List.of(), List.of(), 0)));

        // LimitHealSpByOverDrive = 5000 (50% 减少)：OD2 原回复 12 -> 6（加自然回复 2 + 初始 1 = 9）
        TurnResult od2 = sim.stepTurn(ruleCtx, odReady.freeze(), new TurnDecision(2, List.of(), List.of(), 0));
        assertEquals(9, od2.state().sp(0));
    }

    // ------------------------------------------------------------------ P1-3

    @Test
    void initialStateAndOdStartTriggerPassivesWithGuards() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());
        BattleSimulator sim = new BattleSimulator();

        CompiledPassive firstStart = passive(1, EffectTiming.ON_FIRST_BATTLE_START, "", 0, List.of(
                part(new EffectPrimitive.ModifySp("HealSp", com.hbr.planner.model.ir.SpModifyMode.HEAL, false),
                        TargetType.SELF, List.of(), List.of(3.0), List.of(), EffectExitCond.NONE, List.of())));
        CompiledPassive battleStart = passive(2, EffectTiming.ON_BATTLE_START, "", 0, List.of(
                part(new EffectPrimitive.ModifySp("HealSp", com.hbr.planner.model.ir.SpModifyMode.HEAL, false),
                        TargetType.SELF, List.of(), List.of(2.0), List.of(), EffectExitCond.NONE, List.of())));
        CompiledPassive lockedStart = passive(3, EffectTiming.ON_BATTLE_START, "", 3, List.of(
                part(new EffectPrimitive.ModifySp("HealSp", com.hbr.planner.model.ir.SpModifyMode.HEAL, false),
                        TargetType.SELF, List.of(), List.of(5.0), List.of(), EffectExitCond.NONE, List.of())));
        CompiledPassive odStartSp = passive(4, EffectTiming.ON_OVERDRIVE_START, "IsFront()", 0, List.of(
                part(new EffectPrimitive.ModifySp("HealSp", com.hbr.planner.model.ir.SpModifyMode.HEAL, false),
                        TargetType.SELF, List.of(), List.of(4.0), List.of(), EffectExitCond.NONE, List.of())));
        CompiledPassive odStartDoubleGuard = passive(5, EffectTiming.ON_OVERDRIVE_START, "", 0, List.of(
                part(new EffectPrimitive.AttackModifier("Overdrive_DamageUp", AttackModMode.DAMAGE_UP_BY_OVERDRIVE, false),
                        TargetType.SELF, List.of(), List.of(0.1), List.of(), EffectExitCond.OVER_DRIVE_END, List.of())));

        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 10, 10_000, 10_000);
        PartyMember m0 = base.party().get(0);
        PartyMember equipped = new PartyMember(
                m0.index(), m0.characterLabel(), m0.styleId(), m0.role(), "Fire", "Slash",
                m0.stats(), List.of(),
                List.of(firstStart, battleStart, lockedStart, odStartSp, odStartDoubleGuard),
                m0.equipment(), 1);
        List<PartyMember> party = new ArrayList<>(base.party());
        party.set(0, equipped);
        BattleContext ctx = new BattleContext(
                BattleMode.NORMAL, base.config(), party, base.enemy(), List.of(), catalog, 10);

        BattleRuntimeState init = sim.initialState(ctx);
        // 初始 1 + ON_FIRST_BATTLE_START(3) + ON_BATTLE_START(2) = 6; lockedStart(lb=3) 未触发
        assertEquals(6, init.sp(0));

        MutableBattleState odState = init.toMutable();
        odState.setOdGauge(100.0);
        TurnResult odResult = sim.stepTurn(ctx, odState.freeze(), new TurnDecision(1, List.of(), List.of(), 0));
        // 6 + 自然回 2 + OD1 回 5 + ON_OVERDRIVE_START(4) = 17
        assertEquals(17, odResult.state().sp(0));
        // DAMAGE_UP_BY_OVERDRIVE 仍被防双算跳过，不得进入状态池
        assertEquals(0, odResult.state().statusCount());
    }

    // ------------------------------------------------------------------ P1-4

    @Test
    void enemySetupNormalizesBreakRateToDecimalAndDummyDealsRealHpDamage() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledEnemy kaleido = data.enemies().stream()
                .filter(e -> e.label().equals("KaleidoOuroboros_scoreattack97_h_40"))
                .findFirst().orElseThrow();
        EnemySetup kaleidoSetup = EnemySetup.fromCompiled(kaleido);
        assertEquals(1.0, kaleidoSetup.baseBreakRate(), 1e-9);
        assertEquals(9.99, kaleidoSetup.maxBreakRate(), 1e-9);

        EnemySetup dummy = EnemySetup.dummy(0.0, 100_000.0);
        assertEquals(1.0, dummy.baseBreakRate(), 1e-9);
        assertEquals(3.0, dummy.maxBreakRate(), 1e-9);

        // 破盾前后的木桩伤害必须按 1.0x（而不是 100.0x）结算
        BattleSimulator sim = new BattleSimulator();
        BattleContext dpCtx = customContextWithElement("Fire", StatusCatalog.empty(), EnemySetup.dummy(100_000.0, 100_000.0));
        BattleContext hpCtx = customContextWithElement("Fire", StatusCatalog.empty(), EnemySetup.dummy(0.0, 100_000.0));
        double dpDmg = sim.actionResolver()
                .resolve(dpCtx, sim.initialState(dpCtx).toMutable(), new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        double hpDmg = sim.actionResolver()
                .resolve(hpCtx, sim.initialState(hpCtx).toMutable(), new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertEquals(dpDmg, hpDmg, dpDmg * 1e-6);

        // DSL 的 DamageRate() 读取百分比口径
        MutableBattleState st = sim.initialState(hpCtx).toMutable();
        st.setBreakRate(2.5);
        st.setBroken(true);
        assertTrue(DSL.evaluate("DamageRate()>=200.0", DslStateAdapter.toDslState(hpCtx, st, -1)));
    }

    // ------------------------------------------------------------------ P2-2

    @Test
    void funnelEffectAppliesChainTiersIntoStatusPoolAndBoostsDamageAndOd() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());
        BattleSimulator sim = new BattleSimulator();
        BattleContext ctx = customContextWithElement("Fire", catalog, EnemySetup.dummy(10_000, 10_000));

        MutableBattleState baseSt = sim.initialState(ctx).toMutable();
        double baseDmg = sim.actionResolver()
                .resolve(ctx, baseSt, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        double baseOd = baseSt.odGauge();

        double[][] tiers = {
                {0.50, 3}, // superChain
                {0.25, 3}, // bigChain
                {0.12, 2}, // midChain
                {0.06, 5}, // smallChain
        };
        for (double[] tier : tiers) {
            double ratio = tier[0];
            int hits = (int) tier[1];
            CompiledSkillPart funnel = part(
                    new EffectPrimitive.FunnelEffect("Funnel", false),
                    TargetType.SELF, List.of(), List.of((double) hits), List.of(ratio),
                    EffectExitCond.COUNT, List.of(1));
            MutableBattleState st = sim.initialState(ctx).toMutable();
            sim.effectApplier().applyPart(ctx, st, selfSource(0), funnel, new ArrayList<>());
            assertTrue(st.statusCount() > 0, "Funnel 必须进入状态池");

            ModifierSnapshot snap = sim.statusEngine().modifiersFor(
                    ctx, st, 0, new AttackProfile(-1, "Slash", List.of("Fire"), 1, true, -1));
            if (ratio == 0.50) assertEquals(hits, snap.superChain());
            else if (ratio == 0.25) assertEquals(hits, snap.bigChain());
            else if (ratio == 0.12) assertEquals(hits, snap.midChain());
            else assertEquals(hits, snap.smallChain());

            double dmg = sim.actionResolver()
                    .resolve(ctx, st, new ActionChoice(0, -1, -1), new ArrayList<>())
                    .totalDamage();
            assertTrue(dmg > baseDmg, "Funnel 必须提升伤害");
            assertTrue(st.odGauge() > baseOd, "Funnel 必须提升 OD 获取");
        }
    }

    // ------------------------------------------------------------------ P2-3

    @Test
    void resourceGaugeBuffUpdatesPerMemberGaugesHashAndDsl() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());
        BattleSimulator sim = new BattleSimulator();
        BattleContext ctx = customContextWithElement("Fire", catalog, EnemySetup.dummy(10_000, 10_000));

        BattleRuntimeState init = sim.initialState(ctx);
        MutableBattleState st = init.toMutable();

        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.ResourceGaugeBuff("Morale", "Morale"),
                        TargetType.SELF, List.of(), List.of(2.0), List.of(), EffectExitCond.ETERNAL, List.of()),
                new ArrayList<>());
        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.ResourceGaugeBuff("Motivation", "Motivation"),
                        TargetType.SELF, List.of(), List.of(), List.of(5.0), EffectExitCond.ETERNAL, List.of()),
                new ArrayList<>());
        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.ResourceGaugeBuff("FireMark", "FireMark"),
                        TargetType.SELF, List.of(), List.of(3.0), List.of(), EffectExitCond.ETERNAL, List.of()),
                new ArrayList<>());
        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.ResourceGaugeBuff("IceMark", "IceMark"),
                        TargetType.SELF, List.of(), List.of(4.0), List.of(), EffectExitCond.ETERNAL, List.of()),
                new ArrayList<>());
        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.ResourceGaugeBuff("Revenge", "Revenge"),
                        TargetType.SELF, List.of(), List.of(1.0), List.of(), EffectExitCond.ETERNAL, List.of()),
                new ArrayList<>());

        BattleRuntimeState updated = st.freeze();
        assertEquals(2, updated.morale(0));
        assertEquals(5, updated.motivation(0));
        assertEquals(3, updated.fireMark(0));
        assertEquals(4, updated.iceMark(0));
        assertEquals(1, updated.specialGauge(0));
        assertNotEquals(init.stateHash(), updated.stateHash());
        assertNotEquals(init, updated);

        BattleDslState dsl = DslStateAdapter.toDslState(ctx, updated, 0);
        assertTrue(DSL.evaluate("MoraleLevel()==2", dsl));
        assertTrue(DSL.evaluate("MotivationLevel()==5", dsl));
        assertTrue(DSL.evaluate("FireMarkLevel()==3", dsl));
        assertTrue(DSL.evaluate("IceMarkLevel()==4", dsl));
    }

    @Test
    void buffDebuffAmplifierScalesAppliedModifiersAndConsumesCount() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());
        BattleSimulator sim = new BattleSimulator();
        BattleContext ctx = customContextWithElement("Fire", catalog, EnemySetup.dummy(10_000, 10_000));
        MutableBattleState st = sim.initialState(ctx).toMutable();

        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.BuffDebuffAmplifier("GiveAttackBuffUp", AmplifierMode.GIVE_ATTACK_BUFF_UP),
                        TargetType.SELF, List.of(), List.of(0.2), List.of(), EffectExitCond.COUNT, List.of(1)),
                new ArrayList<>());
        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.AttackModifier("AttackUp", AttackModMode.ATTACK_UP, false),
                        TargetType.SELF, List.of(), List.of(0.5), List.of(), EffectExitCond.PLAYER_TURN_END, List.of(2)),
                new ArrayList<>());
        // 50% * (1 + 20%) = 60%
        ModifierSnapshot afterAtk = sim.statusEngine().modifiersFor(
                ctx, st, 0, new AttackProfile(-1, "Slash", List.of("Fire"), 1, false, -1));
        assertEquals(1, afterAtk.buffs().size());
        assertEquals(60.0, afterAtk.buffs().getFirst().maxPower(), 1e-6);

        // 下一次加攻不应再被已消耗的 COUNT 放大器放大
        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.AttackModifier("AttackUp", AttackModMode.ATTACK_UP, false),
                        TargetType.SELF, List.of(), List.of(0.5), List.of(), EffectExitCond.PLAYER_TURN_END, List.of(2)),
                new ArrayList<>());
        ModifierSnapshot afterSecond = sim.statusEngine().modifiersFor(
                ctx, st, 0, new AttackProfile(-1, "Slash", List.of("Fire"), 1, false, -1));
        assertEquals(60.0, afterSecond.buffs().get(0).maxPower(), 1e-6);
        assertEquals(50.0, afterSecond.buffs().get(1).maxPower(), 1e-6);

        // 减防放大器
        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.BuffDebuffAmplifier("GiveDefenseDebuffUp", AmplifierMode.GIVE_DEFENSE_DEBUFF_UP),
                        TargetType.SELF, List.of(), List.of(0.25), List.of(), EffectExitCond.COUNT, List.of(1)),
                new ArrayList<>());
        sim.effectApplier().applyPart(ctx, st, enemySource(0),
                part(new EffectPrimitive.DefenseModifier("DefenseDown", DefenseModMode.DEFENSE_DOWN, false),
                        TargetType.SINGLE, List.of(), List.of(0.4), List.of(), EffectExitCond.ENEMY_TURN_END, List.of(2)),
                new ArrayList<>());
        ModifierSnapshot afterDef = sim.statusEngine().modifiersFor(
                ctx, st, 0, new AttackProfile(-1, "Slash", List.of("Fire"), 1, false, -1));
        assertEquals(50.0, afterDef.debuffs().getFirst().maxPower(), 1e-6);

        // 通用减益放大器对脆弱生效
        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.BuffDebuffAmplifier("GiveDebuffUp", AmplifierMode.GIVE_DEBUFF_UP),
                        TargetType.SELF, List.of(), List.of(0.5), List.of(), EffectExitCond.COUNT, List.of(1)),
                new ArrayList<>());
        sim.effectApplier().applyPart(ctx, st, enemySource(0),
                part(new EffectPrimitive.WeaknessAndResistModifier("Fragile", ResistModMode.FRAGILE, false),
                        TargetType.SINGLE, List.of(), List.of(0.4), List.of(), EffectExitCond.ENEMY_TURN_END, List.of(2)),
                new ArrayList<>());
        ModifierSnapshot afterWeak = sim.statusEngine().modifiersFor(
                ctx, st, 0, new AttackProfile(-1, "Slash", List.of("Fire"), 1, false, -1));
        assertEquals(60.0, afterWeak.weaknesses().getFirst().maxPower(), 1e-6);
    }

    // ------------------------------------------------------------------ P2-4

    @Test
    void modifyEpAndAdditionalHitTriggerProduceObservableEffects() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());
        BattleSimulator sim = new BattleSimulator();
        BattleContext ctx = customContextWithElement("Fire", catalog, EnemySetup.dummy(10.0, 10_000.0));
        MutableBattleState st = sim.initialState(ctx).toMutable();

        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.ModifyEp("HealEp", EpModifyMode.HEAL),
                        TargetType.SELF, List.of(), List.of(4.0), List.of(), EffectExitCond.NONE, List.of()),
                new ArrayList<>());
        assertEquals(4, st.ep(0));

        // 超过 maxEp 截断
        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.ModifyEp("HealEp", EpModifyMode.HEAL),
                        TargetType.SELF, List.of(), List.of(20.0), List.of(), EffectExitCond.NONE, List.of()),
                new ArrayList<>());
        assertEquals(ctx.config().maxEp(), st.ep(0));

        // AdditionalHitOnBreaking 登记状态并在破盾回合触发事件日志
        sim.effectApplier().applyPart(ctx, st, selfSource(0),
                part(new EffectPrimitive.AdditionalHitTrigger("AdditionalHitOnBreaking", "Breaking"),
                        TargetType.SELF, List.of(), List.of(0.0), List.of(), EffectExitCond.ETERNAL, List.of()),
                new ArrayList<>());
        assertEquals(1, st.statusCount());

        TurnResult result = sim.stepTurn(ctx, st.freeze(), new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, -1, -1)), 0));
        assertTrue(result.state().broken());
        assertTrue(result.log().stream()
                .anyMatch(entry -> entry instanceof TurnEventLog event
                        && "ADDITIONAL_HIT_TRIGGER".equals(event.phase())));
    }

    // ------------------------------------------------------------------ Helpers

    private static EffectSource selfSource(int owner) {
        return new EffectSource(owner, 1, 1, owner, EffectTiming.NONE, false);
    }

    private static EffectSource enemySource(int owner) {
        return new EffectSource(owner, 1, 1, BattleRuntimeState.ENEMY_TARGET_INDEX, EffectTiming.NONE, false);
    }

    private static CompiledSkillPart part(
            EffectPrimitive primitive,
            TargetType target,
            List<String> elements,
            List<Double> power,
            List<Double> value,
            EffectExitCond exitCond,
            List<Integer> exitVal) {
        return new CompiledSkillPart(
                "test", primitive, target, "", elements, power, value, List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, exitCond, exitVal));
    }

    private static CompiledPassive passive(
            int id, EffectTiming timing, String cond, int reqLb, List<CompiledSkillPart> parts) {
        return new CompiledPassive(
                id, "p-" + id, new LocalizedText("", "", ""), new LocalizedText("", "", ""),
                timing, cond, 100, 0, reqLb, "", parts);
    }

    private static ScoreAttackRuleIr rule(
            int id, String type, int arg, List<EffectTiming> timings, List<CompiledSkillPart> parts) {
        return new ScoreAttackRuleIr(id, type, null, null, type, "Enemy", 0, 0, 0, arg, 0, timings, parts);
    }

    private static CompiledSkill dummySkill(int id, int cost, int uses) {
        return new CompiledSkill(
                id, "s-" + id, new LocalizedText("", "", ""), new LocalizedText("", "", ""),
                1, TargetType.SINGLE, ConsumeType.SP, cost, 10, 0, false, false,
                List.of(uses), null, "", "", "", List.of(), List.of(), List.of(), List.of());
    }

    private static EnemySetup enemyWithResistances(
            Map<String, Integer> rawRes, double baseBreakRate, double maxBreakRate) {
        return new EnemySetup(
                "enemy", 200, 1.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(rawRes, Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 10_000, "dp", false)),
                List.of(new EnemyBarIr("hp", 10_000, "hp", false)),
                null, baseBreakRate, maxBreakRate, 1, 100);
    }

    private static BattleContext customContextWithElement(
            String element, StatusCatalog catalog, EnemySetup enemy) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 10, 10_000, 10_000);
        PartyMember m0 = base.party().get(0);
        PartyMember updated = new PartyMember(
                m0.index(), m0.characterLabel(), m0.styleId(), m0.role(), element, "Slash",
                new MemberStats(400, 400, 200, 200, 200, 200, 10_000, 10_000),
                List.of(), List.of(), new EquipmentConfig(false, false, false, 1), 0);
        List<PartyMember> party = new ArrayList<>(base.party());
        party.set(0, updated);
        return new BattleContext(BattleMode.NORMAL, base.config(), party, enemy, List.of(), catalog, 10);
    }

    private static BattleContext customContext(
            BattleMode mode,
            StatusCatalog catalog,
            EnemySetup enemy,
            List<CompiledSkill> skills,
            List<ScoreAttackRuleIr> rules) {
        BattleContext base = BattleContext.dummy(mode, 10, 10_000, 10_000);
        PartyMember m0 = base.party().get(0);
        List<SkillLoadout> loadouts = skills.stream()
                .map(s -> new SkillLoadout(s, 10, s.useCountByRank().isEmpty() ? -1 : s.useCountByRank().getFirst()))
                .toList();
        PartyMember updated = new PartyMember(
                m0.index(), m0.characterLabel(), m0.styleId(), m0.role(), "Fire", "Slash",
                new MemberStats(400, 400, 200, 200, 200, 200, 10_000, 10_000),
                loadouts, List.of(), new EquipmentConfig(false, false, false, 1), 0);
        List<PartyMember> party = new ArrayList<>(base.party());
        party.set(0, updated);
        return new BattleContext(mode, base.config(), party, enemy, rules, catalog, 10);
    }
}
