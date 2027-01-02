package com.hbr.planner.simulator.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.BuffSkillInput;
import com.hbr.planner.core.damage.CritDamageConfig;
import com.hbr.planner.core.damage.DebuffSkillInput;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.AttackVariant;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.CostModifierIr;
import com.hbr.planner.model.ir.DefenseModMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.PartMultipliers;
import com.hbr.planner.model.ir.SkillFormMode;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** 行动解析器合法性与结算顺序测试。 */
class DefaultActionResolverTest {

    @Test
    void validateCoversFrontResourcesCountIntervalConditionAndNormalAttack() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, (c, s, src, p, l) -> {
        });
        MutableBattleState st = state();
        st.setOrder(0, 5);
        st.setOrder(5, 0);
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, 100, -1)).isPresent());
        st.setOrder(0, 0);
        st.setOrder(5, 5);
        st.setSp(0, 0);
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, 100, -1)).isPresent());
        st.setSp(0, 10);
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, 102, -1)).isEmpty());
        st.setSkillUse(0, 0, 0);
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, 100, -1)).isPresent());
        st.setSkillUse(0, 0, -1);
        st.setTurn(0);
        // 带 intervalTurn 的技能在战斗开始未释放过时冷却为 0，应允许直接释放；进入冷却后才拒绝。
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, 101, -1)).isEmpty());
        st.setSkillCooldown(0, 1, 3);
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, 101, -1)).isPresent());
        st.setSkillCooldown(0, 1, 0);
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, 101, -1)).isEmpty());
        st.setTurn(2);
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, 103, -1)).isPresent());
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, -1, -1)).isEmpty());
    }

    @Test
    void costModifierReducesCostAndAllowsSkill() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, (c, s, src, p, l) -> {
        });
        MutableBattleState st = state();
        st.setSp(0, 5);
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, 104, -1)).isEmpty());
    }

    @Test
    void normalAttackDoesNotConsumeSpCountOrCallStatusHook() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        MutableBattleState st = state();
        List<TurnLogEntry> log = new ArrayList<>();
        st.setSkillUse(0, 0, 3);
        int uses = st.skillUse(0, 0);
        int sp = st.sp(0);
        var outcome = resolver.resolve(ctx(), st, new ActionChoice(0, -1, -1), log);
        assertTrue(outcome.valid());
        assertEquals(sp, st.sp(0));
        assertEquals(uses, st.skillUse(0, 0));
        assertTrue(engine.events.contains("MODIFIERS"));
        assertFalse(engine.events.stream().anyMatch(event -> event.startsWith("ON_ATTACK")));
        assertTrue(outcome.totalDamage() > 0.0);
        assertEquals(outcome.totalDamage(), st.totalDamage(), 1e-9);
        assertEquals(outcome.totalDamage(), st.maxSingleDamage(), 1e-9);
        assertEquals(1, log.size());
    }

    @Test
    void normalAttackPassesEveryModifierIntoDamageResolution() {
        DefaultActionResolver baselineResolver = resolverWith(ModifierSnapshot.empty());
        double baseline = baselineResolver
                .resolve(ctx(), state(), new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();

        double passive = resolverWith(modifiers(0.5, 0.0, 0, 0, 0, 0, 1.0, 1.0, 0.0))
                .resolve(ctx(), state(), new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertTrue(passive > baseline);
        double white = resolverWith(modifiers(0.0, 0.5, 0, 0, 0, 0, 1.0, 1.0, 0.0))
                .resolve(ctx(), state(), new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertTrue(white > baseline);
        double token = resolverWith(modifiers(0.0, 0.0, 0, 0, 0, 0, 1.5, 1.0, 0.0))
                .resolve(ctx(), state(), new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertTrue(token > baseline);
        double special = resolverWith(modifiers(0.0, 0.0, 0, 0, 0, 0, 1.0, 1.5, 0.0))
                .resolve(ctx(), state(), new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertTrue(special > baseline);
        double chain = resolverWith(modifiers(0.0, 0.0, 1, 0, 0, 0, 1.0, 1.0, 0.0))
                .resolve(ctx(), state(), new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertTrue(chain > baseline);

        MutableBattleState odState = state();
        odState.setActiveOdLevel(1);
        double odDamage = resolverWith(ModifierSnapshot.empty())
                .resolve(ctx(), odState, new ActionChoice(0, -1, -1), new ArrayList<>())
                .totalDamage();
        assertTrue(odDamage > baseline);
    }

    @Test
    void odRiseBonusIsAlreadyPercentagePointsAndNotScaledAgain() {
        RecordingStatusEngine baselineEngine = new RecordingStatusEngine();
        MutableBattleState baselineState = state();
        new DefaultActionResolver(baselineEngine, new DefaultEffectApplier(baselineEngine))
                .resolve(ctx(), baselineState, new ActionChoice(0, -1, -1), new ArrayList<>());
        double baselineGain = baselineState.odGauge();

        RecordingStatusEngine engine = new RecordingStatusEngine();
        engine.modifiers = modifiers(0.0, 0.0, 0, 0, 0, 0, 1.0, 1.0, 15.0);
        MutableBattleState boosted = state();
        new DefaultActionResolver(engine, new DefaultEffectApplier(engine))
                .resolve(ctx(), boosted, new ActionChoice(0, -1, -1), new ArrayList<>());

        // 敌方 odRate=100 时，+15 个百分点会将每 Hit 2.50 提升到 floor(2.875)=2.87。
        assertEquals(2.87, boosted.odGauge(), 1e-6);
        assertTrue(boosted.odGauge() < baselineGain * 2.0);
    }

    @Test
    void activeSkillPassesWhiteTokenAndSpecialMultipliers() {
        double baseline = activeSkillDamage(ModifierSnapshot.empty());
        assertTrue(activeSkillDamage(modifiers(0.0, 0.5, 0, 0, 0, 0, 1.0, 1.0, 0.0)) > baseline);
        assertTrue(activeSkillDamage(modifiers(0.0, 0.0, 0, 0, 0, 0, 1.5, 1.0, 0.0)) > baseline);
        assertTrue(activeSkillDamage(modifiers(0.0, 0.0, 0, 0, 0, 0, 1.0, 1.5, 0.0)) > baseline);
    }

    private static ModifierSnapshot modifiers(
            double passiveAtk,
            double whiteBonus,
            int superChain,
            int bigChain,
            int midChain,
            int smallChain,
            double tokenMultiplier,
            double specialMultiplier,
            double odRiseBonus) {
        return new ModifierSnapshot(
                List.of(), passiveAtk, List.of(), 0.0, List.of(),
                com.hbr.planner.core.damage.CritDamageConfig.DEFAULT,
                false, 0.0, superChain, bigChain, midChain, smallChain, false, false,
                0.0, tokenMultiplier, specialMultiplier, whiteBonus, odRiseBonus, "");
    }

    @Test
    void activeSkillConsumesResourcesAndInvokesHookAndOrderIsPreAttackPost() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        MutableBattleState st = state();
        List<TurnLogEntry> log = new ArrayList<>();
        int uses = st.skillUse(0, 0);
        st.setSp(0, 10);
        var outcome = resolver.resolve(ctx(), st, new ActionChoice(0, 100, -1), log);
        assertTrue(outcome.valid());
        assertEquals(st.sp(0), 5);
        assertEquals(-1, st.skillUse(0, 0));
        assertTrue(engine.events.stream().anyMatch(event -> event.startsWith("MODIFIERS")));
        assertTrue(engine.events.stream().anyMatch(event -> event.startsWith("ON_ATTACK")));
        assertTrue(engine.events.get(0).startsWith("APPLY:DefenseDown"));
        assertTrue(engine.events.stream().anyMatch(event -> event.startsWith("APPLY:DefenseDown")));
        assertTrue(engine.events.stream().anyMatch(event -> event.startsWith("ON_ATTACK_SKILL_USED")));
    }

    @Test
    void realFixturesExerciseOrderAndShieldIgnore() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill tojo = data.skills().stream()
                .filter(skill -> skill.label().equals("TTojoSkill04")).findFirst().orElseThrow();
        CompiledSkill maikawa = data.skills().stream()
                .filter(skill -> skill.label().equals("MAikawaSkill54")).findFirst().orElseThrow();
        CompiledSkill alice = data.skills().stream()
                .filter(skill -> skill.label().equals("AliceBSkill51")).findFirst().orElseThrow();
        CompiledSkill tsukishiro = data.skills().stream()
                .filter(skill -> skill.label().equals("MTsukishiroSkill09")).findFirst().orElseThrow();
        assertNotNull(tojo);
        assertNotNull(maikawa);
        assertNotNull(alice);
        assertNotNull(tsukishiro);

        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        BattleContext fixtureCtx = fixtureContext(List.of(tojo, maikawa, alice, tsukishiro), engine);
        MutableBattleState st = new BattleSimulator().initialState(fixtureCtx).toMutable();
        st.setSp(0, 100);
        st.setSkillUse(0, 0, -1);
        var tojoOutcome = resolver.resolve(fixtureCtx, st, new ActionChoice(0, tojo.id(), -1), new ArrayList<>());
        assertTrue(tojoOutcome.valid());
        int defenseApply = indexOf(engine.events, "APPLY:DefenseDown");
        int modifiers = indexOf(engine.events, "MODIFIERS");
        assertTrue(defenseApply >= 0 && modifiers > defenseApply);

        MutableBattleState maikawaState = new BattleSimulator().initialState(fixtureCtx).toMutable();
        maikawaState.setSp(0, 30);
        maikawaState.setSkillUse(0, 1, -1);
        engine.events.clear();
        var maikawaOutcome = resolver.resolve(
                fixtureCtx, maikawaState, new ActionChoice(0, maikawa.id(), -1), new ArrayList<>());
        assertTrue(maikawaOutcome.valid());
        int maikawaDefense = indexOf(engine.events, "APPLY:DefenseDown");
        int maikawaModifiers = indexOf(engine.events, "MODIFIERS");
        int maikawaAttack = indexOf(engine.events, "ON_ATTACK_SKILL_USED");
        assertTrue(maikawaDefense >= 0 && maikawaModifiers > maikawaDefense && maikawaAttack > maikawaModifiers);

        EnemySetup shieldEnemy = new EnemySetup(
                "shield", 200, 1.0, 0, 0, 10.0,
                EnemySetup.dummy(1, 1).resistances(),
                List.of(new EnemyBarIr("dp", 10000, "dp", false)),
                List.of(new EnemyBarIr("hp", 10000, "hp", false)),
                new ElementShieldIr(0.99, 100, List.of("Fire")),
                100, 300, 1, 100);
        BattleContext shieldCtx = new BattleContext(
                BattleMode.NORMAL, fixtureCtx.config(), fixtureCtx.party(), shieldEnemy,
                List.of(), fixtureCtx.statusCatalog(), 20);
        MutableBattleState shieldState = new BattleSimulator().initialState(shieldCtx).toMutable();
        shieldState.setSkillUse(0, 3, -1);
        var tsukishiroOutcome = resolver.resolve(
                shieldCtx, shieldState, new ActionChoice(0, tsukishiro.id(), -1), new ArrayList<>());
        assertTrue(tsukishiroOutcome.valid());
        assertTrue(tsukishiroOutcome.totalDamage() > 0.0);
        assertEquals(1, shieldState.elementShieldRemaining());
    }

    @Test
    void aliceTenHitsAccumulateDamageAcrossDpToHp() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill alice = data.skills().stream()
                .filter(skill -> skill.label().equals("AliceBSkill51")).findFirst().orElseThrow();
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        BattleContext ctx = fixtureContext(List.of(alice), engine);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setSp(0, 100);
        st.setEnemyDp(100.0);
        st.setEnemyHp(1_000_000.0);
        st.setSkillUse(0, 0, -1);
        var outcome = resolver.resolve(ctx, st, new ActionChoice(0, alice.id(), -1), new ArrayList<>());
        assertTrue(outcome.valid());
        assertTrue(outcome.totalDamage() > 0.0);
        assertTrue(st.totalDamage() >= outcome.totalDamage());
        assertTrue(st.maxSingleDamage() >= outcome.totalDamage());
        assertTrue(outcome.dpBroken());
        assertTrue(st.broken());
        assertTrue(st.breakRate() > 1.0);
        assertEquals(1, outcome.log().dpDelta() < 0.0 ? 1 : 0);
    }

    @Test
    void multiHpEnemySwitchesOnlyOneBarOnLethalHit() {
        EnemySetup enemy = new EnemySetup(
                "multi-hp", 200, 1.0, 0, 0, 10.0,
                EnemySetup.dummy(1, 1).resistances(),
                List.of(),
                List.of(new EnemyBarIr("hp", 1, "a", false),
                        new EnemyBarIr("hp", 100, "b", false),
                        new EnemyBarIr("hp", 200, "c", false)),
                null, 100, 300, 1, 100);
        BattleContext base = ctx();
        BattleContext multiCtx = new BattleContext(
                base.mode(), base.config(), base.party(), enemy, List.of(), base.statusCatalog(), 20);
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        MutableBattleState st = new BattleSimulator().initialState(multiCtx).toMutable();
        var outcome = resolver.resolve(multiCtx, st, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertTrue(outcome.valid());
        assertEquals(1, st.barIndex());
        assertEquals(100.0, st.enemyHp());
        assertFalse(outcome.dpBroken());
        assertFalse(outcome.enemyDefeated());
    }

    @Test
    void ignoreElementShieldHonorsCondition() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill baseSkill = data.skills().stream()
                .filter(skill -> skill.label().equals("MTsukishiroSkill09")).findFirst().orElseThrow();
        CompiledSkillPart ignore = baseSkill.preEffects().stream()
                .filter(part -> part.primitive() instanceof EffectPrimitive.EnemyShieldAndSummon)
                .findFirst().orElseThrow();
        CompiledSkillPart conditional = new CompiledSkillPart(
                ignore.label(), ignore.primitive(), ignore.targetType(), ignore.weaponType(),
                ignore.elements(), ignore.power(), ignore.value(), ignore.strval(), ignore.dv(),
                ignore.diffForMax(), ignore.multipliers(), ignore.statWeights(), ignore.growth(),
                ignore.hits(), "Turn()<0", ignore.hitCondition(), ignore.targetCondition(),
                ignore.specialStatusLabels(), ignore.lifecycle());
        CompiledSkill guarded = withParts(baseSkill, List.of(conditional), baseSkill.attackParts(), List.of());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        BattleContext baseCtx = fixtureContext(List.of(guarded), engine);
        EnemySetup shieldEnemy = new EnemySetup(
                "shield", 200, 1.0, 0, 0, 10.0,
                EnemySetup.dummy(1, 1).resistances(),
                List.of(new EnemyBarIr("dp", 10000, "dp", false)),
                List.of(new EnemyBarIr("hp", 10000, "hp", false)),
                new ElementShieldIr(0.99, 100, List.of("Fire")),
                100, 300, 1, 100);
        BattleContext shieldCtx = new BattleContext(
                baseCtx.mode(), baseCtx.config(), baseCtx.party(), shieldEnemy,
                List.of(), baseCtx.statusCatalog(), 20);
        MutableBattleState st = new BattleSimulator().initialState(shieldCtx).toMutable();
        var outcome = resolver.resolve(shieldCtx, st, new ActionChoice(0, guarded.id(), -1), new ArrayList<>());
        assertTrue(outcome.valid());
        assertEquals(0, st.elementShieldRemaining());
        assertTrue(outcome.totalDamage() > 0.0);
    }

    @Test
    void modifiersPassCritBreakBonusAndDoNotDoubleFunnel() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        MutableBattleState baseline = state();
        baseline.setSkillUse(0, 0, 3);
        baseline.setSp(0, 10);
        var normal = resolver.resolve(ctx(), baseline, new ActionChoice(0, 100, -1), new ArrayList<>());

        MutableBattleState funnel = state();
        funnel.setSkillUse(0, 0, 3);
        funnel.setSp(0, 10);
        MutableBattleState funnelOnly = state();
        funnelOnly.setSkillUse(0, 0, 3);
        funnelOnly.setSp(0, 10);
        engine.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(),
                com.hbr.planner.core.damage.CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false,
                0.0, 1.0, 1.0, 0.0, 0.0, "");
        var funnelOnlyOutcome = resolver.resolve(
                ctx(), funnelOnly, new ActionChoice(0, 100, -1), new ArrayList<>());
        engine.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(),
                com.hbr.planner.core.damage.CritDamageConfig.DEFAULT,
                true, 0.0, 0, 0, 0, 0, false, false,
                0.0, 1.0, 1.0, 0.0, 0.0, "");
        var boosted = resolver.resolve(ctx(), funnel, new ActionChoice(0, 100, -1), new ArrayList<>());
        assertTrue(boosted.totalDamage() > normal.totalDamage());
        assertTrue(boosted.totalDamage() > funnelOnlyOutcome.totalDamage());
        assertEquals(funnelOnlyOutcome.totalDamage(), normal.totalDamage(), 1e-9);
        engine.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(),
                com.hbr.planner.core.damage.CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false,
                0.0, 1.0, 1.0, 0.0, 0.0, "");
        MutableBattleState breakBonus = state();
        breakBonus.setSkillUse(0, 0, 3);
        breakBonus.setSp(0, 10);
        engine.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(),
                com.hbr.planner.core.damage.CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false,
                0.05, 1.0, 1.0, 0.0, 0.0, "");
        var breakOutcome = resolver.resolve(
                ctx(), breakBonus, new ActionChoice(0, 100, -1), new ArrayList<>());
        assertTrue(breakBonus.breakRate() >= 0.0);
    }

    private static int indexOf(List<String> events, String prefix) {
        for (int index = 0; index < events.size(); index++) {
            if (events.get(index).startsWith(prefix)) {
                return index;
            }
        }
        return -1;
    }

    @Test
    void advSkillAllowsSpOverdraftDownToNegative() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        BattleContext ctx = ctxWithAdvSkill(17, true);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setSp(0, 9);
        st.setSkillUse(0, 0, -1);

        // 上级技能在 SP 未为负时即可施放，结算后允许 SP 透支为负数。
        assertTrue(resolver.validate(ctx, st, new ActionChoice(0, 200, -1)).isEmpty());
        var outcome = resolver.resolve(ctx, st, new ActionChoice(0, 200, -1), new ArrayList<>());
        assertTrue(outcome.valid());
        assertEquals(-8, st.sp(0));
    }

    @Test
    void advSkillRejectsCastWhenSpAlreadyNegative() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        BattleContext ctx = ctxWithAdvSkill(17, true);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setSkillUse(0, 0, -1);
        st.setSp(0, -1);

        assertTrue(resolver.validate(ctx, st, new ActionChoice(0, 200, -1)).isPresent());
    }

    @Test
    void normalSkillStillRequiresEnoughSp() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        BattleContext ctx = ctxWithAdvSkill(17, false);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setSkillUse(0, 0, -1);
        st.setSp(0, 9);

        // 非上级技能仍要求 SP 足以支付消耗。
        assertTrue(resolver.validate(ctx, st, new ActionChoice(0, 200, -1)).isPresent());
    }

    /** 构造仅含一个 SP 消耗技能的可控上下文，用于验证上级技能透支规则。 */
    private static BattleContext ctxWithAdvSkill(int cost, boolean advSkill) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 20, 1000, 1000);
        CompiledSkill skill = new CompiledSkill(
                200, "skill-200", new LocalizedText("", "", ""), new LocalizedText("", "", ""),
                1, TargetType.SINGLE, ConsumeType.SP, cost, 10, 0, false, advSkill,
                List.of(-1), null, "", "", "", List.of(), List.of(), List.of(), List.of());
        var member = base.party().get(0);
        var partyMember = new com.hbr.planner.simulator.PartyMember(
                member.index(), member.characterLabel(), member.styleId(), member.role(), "Fire",
                member.weaponType(), member.stats(),
                List.of(new com.hbr.planner.simulator.SkillLoadout(skill, 10, -1)),
                List.of(), member.equipment(), member.limitBreak());
        var party = new ArrayList<>(base.party());
        party.set(0, partyMember);
        return new BattleContext(
                BattleMode.NORMAL, base.config(), party, base.enemy(), List.of(), StatusCatalog.empty(), 20);
    }

    private static DefaultActionResolver resolverWith(ModifierSnapshot modifiers) {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        engine.modifiers = modifiers;
        return new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
    }

    private static double activeSkillDamage(ModifierSnapshot modifiers) {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        engine.modifiers = modifiers;
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        MutableBattleState st = state();
        st.setSp(0, 10);
        st.setSkillUse(0, 0, 3);
        return resolver.resolve(ctx(), st, new ActionChoice(0, 100, -1), new ArrayList<>()).totalDamage();
    }

    private static BattleContext fixtureContext(List<CompiledSkill> skills, StatusEngine engine) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 20, 100000, 100000);
        var member = base.party().get(0);
        var partyMember = new com.hbr.planner.simulator.PartyMember(
                member.index(), member.characterLabel(), member.styleId(), member.role(), "Fire",
                member.weaponType(), member.stats(),
        skills.stream().map(skill -> new com.hbr.planner.simulator.SkillLoadout(skill, 10, 2)).toList(),
                List.of(), member.equipment(), member.limitBreak());
        var party = new ArrayList<>(base.party());
        party.set(0, partyMember);
        return new BattleContext(
                BattleMode.NORMAL, base.config(), party, base.enemy(), List.of(),
                CompiledDataFixtures.statusCatalog(), 20);
    }

    private static BattleContext ctx() {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 20, 1000, 1000);
        List<CompiledSkill> skills = List.of(
                skill(100, 5, 0, "", 1, List.of()),
                skill(101, 0, 3, "", -1, List.of()),
                skill(102, 0, 0, "", -1, List.of()),
                skill(103, 0, 0, "Turn()<0", -1, List.of()),
                skill(104, 10, 0, "", 1, List.of(new CostModifierIr(2, "Turn()>=0"))));
        List<CompiledSkillPart> pre = List.of(part(
                new EffectPrimitive.DefenseModifier("DefenseDown",
                        com.hbr.planner.model.ir.DefenseModMode.DEFENSE_DOWN, false),
                TargetType.SINGLE, List.of(0.3), ""));
        List<CompiledSkillPart> attack = List.of(new CompiledSkillPart(
                "attack", new EffectPrimitive.SkillAttack("Attack",
                com.hbr.planner.model.ir.AttackVariant.STANDARD),
                TargetType.SINGLE, "Gun", List.of("Fire"), List.of(1000.0, 1500.0), List.of(), List.of(),
                0, 0, new PartMultipliers(1.0, 1.0, 1.0),
                new StatWeights(1, 0, 1, 0, 0, 0), List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of())));
        List<CompiledSkillPart> post = List.of(part(
                new EffectPrimitive.DefenseModifier("HealDown",
                        com.hbr.planner.model.ir.DefenseModMode.DEFENSE_DOWN, false),
                TargetType.SINGLE, List.of(0.2), ""));
        skills = List.of(
                withParts(skills.get(0), pre, attack, post),
                skills.get(1), skills.get(2), skills.get(3), skills.get(4));
        var member = base.party().get(0);
        var partyMember = new com.hbr.planner.simulator.PartyMember(
                member.index(), member.characterLabel(), member.styleId(), member.role(), "Fire",
                member.weaponType(), member.stats(),
                skills.stream().map(skill -> new com.hbr.planner.simulator.SkillLoadout(skill, 10, -1)).toList(),
                List.of(), member.equipment(), member.limitBreak());
        var party = new ArrayList<>(base.party());
        party.set(0, partyMember);
        return new BattleContext(
                BattleMode.NORMAL, base.config(), party, base.enemy(), List.of(), StatusCatalog.empty(), 20);
    }

    private static CompiledSkill skill(
            int id, int cost, int interval, String cond, int uses, List<CostModifierIr> modifiers) {
        return new CompiledSkill(id, "skill-" + id, new LocalizedText("", "", ""), new LocalizedText("", "", ""),
                1, TargetType.SINGLE, ConsumeType.SP, cost, 10, interval, false, false,
                List.of(uses), modifiers.isEmpty() ? null : modifiers.getFirst(), cond, "", "", List.of(),
                List.of(), List.of(), List.of());
    }

    private static CompiledSkill withParts(
            CompiledSkill skill, List<CompiledSkillPart> pre,
            List<CompiledSkillPart> attack, List<CompiledSkillPart> post) {
        return new CompiledSkill(skill.id(), skill.label(), skill.name(), skill.description(),
                skill.hitCount(), skill.targetType(), skill.consumeType(), skill.spCost(), skill.maxLevel(),
                skill.intervalTurn(), skill.restricted(), skill.advSkill(), skill.useCountByRank(),
                skill.costModifier(), skill.cond(), skill.iucCond(), skill.cardForm(), skill.skillHits(),
                pre, attack, post);
    }

    private static CompiledSkillPart part(
            EffectPrimitive primitive, TargetType target, List<Double> power, String condition) {
        return new CompiledSkillPart(
                "part", primitive, target, "", List.of(), power, List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), condition, "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.PLAYER_TURN_END, List.of(2)));
    }

    private static MutableBattleState state() {
        return new BattleSimulator().initialState(ctx()).toMutable();
    }

    @Test
    void explicitSelectedElementPrioritizesSwitchBranchAndReachesEffectSource() {
        CompiledSkill iceBranch = skillOf(901, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Ice"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        CompiledSkill darkBranch = skillOf(902, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Dark"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        CompiledSkillPart form = partOf("form",
                new EffectPrimitive.SkillFormControl("SkillSwitch", SkillFormMode.SKILL_SWITCH),
                TargetType.SINGLE, List.of(), List.of(), List.of(), null, "",
                List.of(iceBranch, darkBranch));
        CompiledSkill outer = skillOf(900, 0, 1, List.of(form), List.of(), List.of(markerPart()));
        BattleContext ctx = contextOf(
                BattleMode.NORMAL,
                List.of(outer),
                enemyOf(Map.of("ice", -100, "dark", 0), 100_000_000L, 100_000_000L, null),
                StatusCatalog.empty());

        RecordingStatusEngine engine = new RecordingStatusEngine();
        RecordingEffectApplier applier = new RecordingEffectApplier(new DefaultEffectApplier(engine));
        DefaultActionResolver resolver = new DefaultActionResolver(engine, applier);

        // 显式传入的 selectedElement 优先于弱点启发式。
        MutableBattleState explicitState = initialState(ctx);
        var explicit = resolver.resolve(
                ctx, explicitState, new ActionChoice(0, 900, -1, "Dark", false), new ArrayList<>());
        assertTrue(explicit.valid());
        assertTrue(applier.selectedElements.contains("Dark"));

        // 未匹配到任何分支时回退既有启发式，命中敌方弱冰分支。
        MutableBattleState fallbackState = initialState(ctx);
        var fallback = resolver.resolve(
                ctx, fallbackState, new ActionChoice(0, 900, -1, "Wind", false), new ArrayList<>());
        assertTrue(fallback.valid());
        assertTrue(applier.selectedElements.contains("Wind"));
        assertEquals(0.5, explicit.totalDamage() / fallback.totalDamage(), 1e-6);
    }

    @Test
    void reinforcedModeEntryValidationRejectsReentryAndOutOfRangeElement() {
        CompiledSkillPart gauge = partOf("gauge",
                new EffectPrimitive.ResourceGaugeBuff("ReinforcedMode", "ReinforcedMode"),
                TargetType.SELF, List.of("Fire", "Ice"), List.of(1.0), List.of(), null, "", List.of());
        CompiledSkill enter = skillOf(910, 0, 1, List.of(gauge), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(enter),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        DefaultActionResolver resolver = new DefaultActionResolver(
                new RecordingStatusEngine(), (c, s, src, p, l) -> {
                });
        MutableBattleState st = initialState(ctx);

        assertEquals(Optional.of("所选属性不在沉浸模式可选范围内: Dark"),
                resolver.validate(ctx, st, new ActionChoice(0, 910, -1, "Dark", false)));
        assertTrue(resolver.validate(ctx, st, new ActionChoice(0, 910, -1, "Fire", false)).isEmpty());
        st.setReinforcedMode(0, true, "Fire");
        assertEquals(Optional.of("当前已处于沉浸模式，无法再次进入"),
                resolver.validate(ctx, st, new ActionChoice(0, 910, -1, "", false)));
    }

    @Test
    void reinforcedModeWaivesSpExceptForBySpSkills() {
        CompiledSkill standard = skillOf(920, 10, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        CompiledSkill bySp = skillOf(921, 10, 1, List.of(), List.of(
                attackOf(AttackVariant.BY_SP, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(standard, bySp),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        MutableBattleState st = initialState(ctx);
        st.setSp(0, 0);
        st.setReinforcedMode(0, true, "Ice");

        assertTrue(resolver.validate(ctx, st, new ActionChoice(0, 920, -1)).isEmpty());
        assertTrue(resolver.validate(ctx, st, new ActionChoice(0, 921, -1)).isPresent());
        var outcome = resolver.resolve(ctx, st, new ActionChoice(0, 920, -1), new ArrayList<>());
        assertTrue(outcome.valid());
        assertEquals(0, st.sp(0));
    }

    @Test
    void reinforcedElementMergesIntoAttackElementsForWeaknessAndZone() {
        CompiledSkill skill = skillOf(930, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(skill),
                enemyOf(Map.of("ice", -100), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        engine.modifiers = snapshot(false, 0.0, 1.5, "Ice", 0.0);
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        MutableBattleState plainState = initialState(ctx);
        double plain = resolver.resolve(ctx, plainState, new ActionChoice(0, 930, -1), new ArrayList<>())
                .totalDamage();
        MutableBattleState reinforcedState = initialState(ctx);
        reinforcedState.setReinforcedMode(0, true, "Ice");
        double reinforced = resolver.resolve(
                ctx, reinforcedState, new ActionChoice(0, 930, -1), new ArrayList<>()).totalDamage();

        // 弱点倍率 2.0 与领域倍率 1.5 同时生效。
        assertEquals(3.0, reinforced / plain, 1e-6);
    }

    @Test
    void reinforcedElementKeepsNegativeWeaknessWhenEnemyResistsEveryElement() {
        CompiledSkill skill = skillOf(931, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        BattleContext neutralCtx = contextOf(
                BattleMode.NORMAL, List.of(skill),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        BattleContext resistingCtx = contextOf(
                BattleMode.NORMAL, List.of(skill),
                enemyOf(Map.of("fire", 50, "ice", 20), 100_000_000L, 100_000_000L, null),
                StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        MutableBattleState neutralState = initialState(neutralCtx);
        neutralState.setReinforcedMode(0, true, "Ice");
        double neutral = resolver.resolve(
                neutralCtx, neutralState, new ActionChoice(0, 931, -1), new ArrayList<>()).totalDamage();
        MutableBattleState resistingState = initialState(resistingCtx);
        resistingState.setReinforcedMode(0, true, "Ice");
        double resisting = resolver.resolve(
                resistingCtx, resistingState, new ActionChoice(0, 931, -1), new ArrayList<>()).totalDamage();

        // 最大的负弱点加成（-0.2）必须保留，而不是被钳制到 0.0。
        assertTrue(resisting < neutral);
        assertEquals(0.8, resisting / neutral, 1e-6);
    }

    @Test
    void reinforcedConditionSkillTakesFirstBranchAndClearsReinforcedState() {
        CompiledSkill branchA = skillOf(941, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        CompiledSkill branchB = skillOf(942, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(500.0, 1000.0), List.of(), 0.0)),
                List.of(extraTurnPart()));
        CompiledSkillPart form = partOf("form",
                new EffectPrimitive.SkillFormControl("SkillCondition", SkillFormMode.SKILL_CONDITION),
                TargetType.SINGLE, List.of(), List.of(), List.of(), null, "IsReinforcedMode()",
                List.of(branchA, branchB));
        CompiledSkill outer = skillOf(940, 10, 1, List.of(form), List.of(), List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(outer),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        MutableBattleState reinforcedState = initialState(ctx);
        reinforcedState.setSp(0, 10);
        reinforcedState.setReinforcedMode(0, true, "Fire");
        var reinforced = resolver.resolve(
                ctx, reinforcedState, new ActionChoice(0, 940, -1), new ArrayList<>());
        assertTrue(reinforced.valid());
        assertEquals(2975.0, reinforced.totalDamage(), 1e-6);
        assertEquals(0, reinforcedState.extraTurnMask());
        assertFalse(reinforcedState.reinforcedMode(0));
        assertEquals("", reinforcedState.reinforcedElement(0));
        assertEquals(10, reinforcedState.sp(0));

        MutableBattleState plainState = initialState(ctx);
        plainState.setSp(0, 10);
        var plain = resolver.resolve(ctx, plainState, new ActionChoice(0, 940, -1), new ArrayList<>());
        assertTrue(plain.valid());
        // 次分支 B 的 SP 消耗为 10，baseDiff=ceil(105+3*10)=135，overDiffPower 随之变化。
        assertEquals(1412.5, plain.totalDamage(), 1e-6);
        assertTrue((plainState.extraTurnMask() & 1) != 0);
        assertFalse(plainState.reinforcedMode(0));
        assertEquals(0, plainState.sp(0));
    }

    @Test
    void damageLimiterRequiresForceOneDamageStatusAndCapsEveryHitToOne() {
        CompiledSkill multiHit = skillOf(950, 0, 3, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(multiHit),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        MutableBattleState st = initialState(ctx);

        assertEquals(Optional.of("未持有伤害值限制能力，无法开启伤害限制"),
                resolver.validate(ctx, st, new ActionChoice(0, 950, -1, "", true)));

        st.addStatus(244000209, 1.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END);
        assertTrue(resolver.validate(ctx, st, new ActionChoice(0, 950, -1, "", true)).isEmpty());

        var limited = resolver.resolve(ctx, st, new ActionChoice(0, 950, -1, "", true), new ArrayList<>());
        assertTrue(limited.valid());
        assertEquals(3.0, limited.totalDamage(), 1e-9);
    }

    @Test
    void damageLimiterCanBeEnabledByAnyMemberWhenTeammateHoldsForceOneDamageStatus() {
        CompiledSkill multiHit = skillOf(951, 0, 3, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(multiHit),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        // 敌方持有该状态不应误解锁我方的伤害值限制开关。
        MutableBattleState enemyOnly = initialState(ctx);
        enemyOnly.addStatus(
                244000209, 1.0, 0, 0, BattleRuntimeState.ENEMY_TARGET_INDEX, false, EffectExitCond.ETERNAL);
        assertEquals(Optional.of("未持有伤害值限制能力，无法开启伤害限制"),
                resolver.validate(ctx, enemyOnly, new ActionChoice(0, 951, -1, "", true)));

        // 仅队友（m1）持有该状态时，m0 也应允许开启伤害值限制且每 Hit 压制为 1.0。
        MutableBattleState teammateOnly = initialState(ctx);
        teammateOnly.addStatus(244000209, 1.0, 0, 1, 1, false, EffectExitCond.ETERNAL);
        assertTrue(resolver.validate(ctx, teammateOnly, new ActionChoice(0, 951, -1, "", true)).isEmpty());

        var limited = resolver.resolve(ctx, teammateOnly, new ActionChoice(0, 951, -1, "", true), new ArrayList<>());
        assertTrue(limited.valid());
        assertEquals(3.0, limited.totalDamage(), 1e-9);
    }

    @Test
    void divineMightRejectsNonAttackSkills() {
        CompiledSkill support = skillOf(960, 0, 1, List.of(markerPart()), List.of(), List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(support),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        DefaultActionResolver resolver = new DefaultActionResolver(
                new RecordingStatusEngine(), (c, s, src, p, l) -> {
                });
        MutableBattleState st = initialState(ctx);
        st.setDivineMightMode(0, true);

        assertEquals(Optional.of("神威状态下仅可使用攻击技能"),
                resolver.validate(ctx, st, new ActionChoice(0, 960, -1)));
    }

    @Test
    void divineMightReplacesNormalAttackWithTwinSlashFromFallbackAndEquippedDefinition() {
        CompiledSkill filler = skillOf(999, 0, 1, List.of(), List.of(), List.of());
        CompiledSkill equippedDivine = new CompiledSkill(
                46004218, "MTsukishiroSkill09", new LocalizedText("", "", ""), new LocalizedText("", "", ""),
                3, TargetType.ALL, ConsumeType.SP, 0, 1, 0, false, false, List.of(-1), null, "", "", "",
                List.of(), List.of(), List.of(
                        attackOf(AttackVariant.PENETRATION_CRITICAL, List.of("Fire"),
                                List.of(10000.0, 20000.0), List.of(2.0, 0.0), 0.0)),
                List.of());
        EnemySetup enemy = enemyOf(Map.of(), 100_000_000L, 100_000_000L, null);
        BattleContext fallbackCtx = contextOf(BattleMode.NORMAL, List.of(filler), enemy, StatusCatalog.empty());
        BattleContext equippedCtx = contextOf(
                BattleMode.NORMAL, List.of(filler, equippedDivine), enemy, StatusCatalog.empty());

        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        MutableBattleState fallbackState = initialState(fallbackCtx);
        fallbackState.setDivineMightMode(0, true);
        fallbackState.setSp(0, 7);
        fallbackState.addStatus(244000209, 1.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END);
        int fallbackUses = fallbackState.skillUse(0, 0);
        var fallback = resolver.resolve(
                fallbackCtx, fallbackState, new ActionChoice(0, -1, -1, "", true), new ArrayList<>());
        assertTrue(fallback.valid());
        assertEquals("神威・裂斬 ×2", fallback.log().note());
        assertTrue(fallback.totalDamage() > 0.0);
        assertEquals(7, fallbackState.sp(0));
        assertEquals(fallbackUses, fallbackState.skillUse(0, 0));
        assertEquals(2, countEvents(engine.events, "ON_ATTACK_SKILL_USED"));

        // 开启伤害值限制后，神威裂斬 ×2（RecordingStatusEngine 不追加连击，共 6 hit）每 hit 伤害限制为 1。
        assertEquals(6.0, fallback.totalDamage(), 1e-9);
        RecordingStatusEngine plainEngine = new RecordingStatusEngine();
        DefaultActionResolver plainResolver = new DefaultActionResolver(
                plainEngine, new DefaultEffectApplier(plainEngine));
        MutableBattleState unrestrictedState = initialState(fallbackCtx);
        unrestrictedState.setDivineMightMode(0, true);
        unrestrictedState.setSp(0, 7);
        var unrestricted = plainResolver.resolve(
                fallbackCtx, unrestrictedState, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertTrue(unrestricted.totalDamage() > fallback.totalDamage(),
                "未开启伤害限制时，神威裂斬 ×2 应造成完整伤害");

        engine.events.clear();
        MutableBattleState equippedState = initialState(equippedCtx);
        equippedState.setDivineMightMode(0, true);
        equippedState.setSp(0, 7);
        int equippedUses0 = equippedState.skillUse(0, 0);
        int equippedUses1 = equippedState.skillUse(0, 1);
        var equipped = resolver.resolve(
                equippedCtx, equippedState, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertTrue(equipped.valid());
        assertEquals("神威・裂斬 ×2", equipped.log().note());
        assertTrue(equipped.totalDamage() > fallback.totalDamage());
        assertEquals(7, equippedState.sp(0));
        // 神威替换攻击不占用技能使用次数。
        assertEquals(equippedUses0, equippedState.skillUse(0, 0));
        assertEquals(equippedUses1, equippedState.skillUse(0, 1));
        assertEquals(2, countEvents(engine.events, "ON_ATTACK_SKILL_USED"));
    }

    @Test
    void divineMightWaivesAttackSkillSpExceptForBySp() {
        CompiledSkill standard = skillOf(965, 10, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        CompiledSkill bySp = skillOf(966, 10, 1, List.of(), List.of(
                attackOf(AttackVariant.BY_SP, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(standard, bySp),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        MutableBattleState st = initialState(ctx);
        st.setSp(0, 0);
        st.setDivineMightMode(0, true);

        assertTrue(resolver.validate(ctx, st, new ActionChoice(0, 965, -1)).isEmpty());
        assertTrue(resolver.validate(ctx, st, new ActionChoice(0, 966, -1)).isPresent());
        var outcome = resolver.resolve(ctx, st, new ActionChoice(0, 965, -1), new ArrayList<>());
        assertTrue(outcome.valid());
        assertEquals(0, st.sp(0));
    }

    @Test
    void divineMightAddsTwentyPercentOnlyToHpPhaseOfNormalVariants() {
        CompiledSkill standard = skillOf(970, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        CompiledSkill fixed = skillOf(971, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.FIXED_DAMAGE, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        CompiledSkill inscription = skillOf(972, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.INSCRIPTION_ATTACK, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(), 5.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(standard, fixed, inscription),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        // DP 阶段不受 [対HP+20%] 影响。
        MutableBattleState dpOff = initialState(ctx);
        MutableBattleState dpOn = initialState(ctx);
        dpOn.setDivineMightMode(0, true);
        double dpPhaseOff = resolver.resolve(ctx, dpOff, new ActionChoice(0, 970, -1), new ArrayList<>())
                .totalDamage();
        double dpPhaseOn = resolver.resolve(ctx, dpOn, new ActionChoice(0, 970, -1), new ArrayList<>())
                .totalDamage();
        assertEquals(dpPhaseOff, dpPhaseOn, 1e-6);

        // 破盾后的 HP 阶段享受 [対HP+20%]。
        MutableBattleState hpOff = initialState(ctx);
        hpOff.setEnemyDp(0.0);
        MutableBattleState hpOn = initialState(ctx);
        hpOn.setEnemyDp(0.0);
        hpOn.setDivineMightMode(0, true);
        double hpPhaseOff = resolver.resolve(ctx, hpOff, new ActionChoice(0, 970, -1), new ArrayList<>())
                .totalDamage();
        double hpPhaseOn = resolver.resolve(ctx, hpOn, new ActionChoice(0, 970, -1), new ArrayList<>())
                .totalDamage();
        assertEquals(1.2, hpPhaseOn / hpPhaseOff, 1e-6);

        // 固定伤害与刻印解放不享受该加成。
        assertEquals(
                resolveWithDivineMight(resolver, ctx, 971, false),
                resolveWithDivineMight(resolver, ctx, 971, true),
                1e-6);
        assertEquals(
                resolveWithDivineMight(resolver, ctx, 972, false),
                resolveWithDivineMight(resolver, ctx, 972, true),
                1e-6);
    }

    @Test
    void byTokenScalesWithTokenCountWithoutConsumingTokens() {
        CompiledSkill defaultRate = skillOf(980, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.BY_TOKEN, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        CompiledSkill customRate = skillOf(981, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.BY_TOKEN, List.of("Fire"), List.of(1000.0, 2000.0), List.of(0.5), 0.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(defaultRate, customRate),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        double base = resolveWithToken(resolver, ctx, 980, 0);
        double defaultToken = resolveWithToken(resolver, ctx, 980, 5);
        double customToken = resolveWithToken(resolver, ctx, 981, 5);

        assertEquals(1.8, defaultToken / base, 1e-6);
        assertEquals(3.5, customToken / base, 1e-6);

        MutableBattleState st = initialState(ctx);
        st.setToken(0, 5);
        resolver.resolve(ctx, st, new ActionChoice(0, 980, -1), new ArrayList<>());
        assertEquals(5, st.token(0));
    }

    @Test
    void penetrationCriticalForcesCritIgnoresNegativeResistAndAppliesWeaknessFloor() {
        CompiledSkill pen = skillOf(990, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.PENETRATION_CRITICAL, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        CompiledSkill penCustomFloor = skillOf(992, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.PENETRATION_CRITICAL, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(3.0), 0.0)),
                List.of());
        CompiledSkill plain = skillOf(991, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        List<CompiledSkill> skills = List.of(pen, penCustomFloor, plain);

        BattleContext weakCtx = contextOf(
                BattleMode.NORMAL, skills,
                enemyOf(Map.of("fire", -100), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        BattleContext neutralCtx = contextOf(
                BattleMode.NORMAL, skills,
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        BattleContext resistingCtx = contextOf(
                BattleMode.NORMAL, skills,
                enemyOf(Map.of("fire", 50), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        BattleContext veryWeakCtx = contextOf(
                BattleMode.NORMAL, skills,
                enemyOf(Map.of("fire", -200), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());

        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        // 强制暴击：弱点倍率已达下限时，贯穿暴击只多出暴击伤害区；
        // 暴击的 +50 差值还会抬高 overDiffPower（2000*0.0025*245），故比值高于 1.5。
        double weakPlain = resolveSkill(resolver, weakCtx, 991);
        double weakPen = resolveSkill(resolver, weakCtx, 990);
        assertEquals(4837.5 / 2975.0, weakPen / weakPlain, 1e-9);

        // 无视负抗性：抗性敌人的贯穿暴击伤害与无抗性敌人一致。
        double neutralPen = resolveSkill(resolver, neutralCtx, 990);
        double resistingPen = resolveSkill(resolver, resistingCtx, 990);
        assertEquals(neutralPen, resistingPen, 1e-6);

        // 弱点倍率低于默认下限 2.0 时抬升到下限。
        assertEquals(weakPen, neutralPen, 1e-6);

        // 弱点倍率高于下限时保持原值。
        double veryWeakPen = resolveSkill(resolver, veryWeakCtx, 990);
        assertEquals(1.5, veryWeakPen / neutralPen, 1e-6);

        // 自定义下限 value[0]=3.0 时抬升幅度更大。
        double customFloorPen = resolveSkill(resolver, weakCtx, 992);
        assertEquals(1.5, customFloorPen / weakPen, 1e-6);

        // 贯穿暴击必定命中弱点，心眼修正必定生效。
        RecordingStatusEngine mindEyeEngine = new RecordingStatusEngine();
        mindEyeEngine.modifiers = snapshot(true, 50.0, 1.0, "", 0.0);
        DefaultActionResolver mindEyeResolver = new DefaultActionResolver(
                mindEyeEngine, new DefaultEffectApplier(mindEyeEngine));
        double mindEyePen = resolveSkill(mindEyeResolver, neutralCtx, 990);
        assertEquals(1.5, mindEyePen / neutralPen, 1e-6);
    }

    @Test
    void takenDamageLimitCapsFinalDamageAndConsumesExactlyOneLayer() {
        CompiledSkill skill = skillOf(1000, 0, 1, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(skill),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());

        RecordingStatusEngine cappedEngine = new RecordingStatusEngine();
        cappedEngine.modifiers = snapshot(false, 0.0, 1.0, "", 100.0);
        DefaultActionResolver cappedResolver = new DefaultActionResolver(
                cappedEngine, new DefaultEffectApplier(cappedEngine));
        MutableBattleState cappedState = initialState(ctx);
        double dpBefore = cappedState.enemyDp();
        double hpBefore = cappedState.enemyHp();
        var capped = cappedResolver.resolve(
                ctx, cappedState, new ActionChoice(0, 1000, -1), new ArrayList<>());
        assertTrue(capped.valid());
        assertEquals(100.0, capped.totalDamage(), 1e-9);
        double totalLoss = (dpBefore - cappedState.enemyDp()) + (hpBefore - cappedState.enemyHp());
        assertTrue(totalLoss <= 100.0 + 1e-9);
        assertEquals(1, cappedEngine.consumeLimitCalls);

        RecordingStatusEngine looseEngine = new RecordingStatusEngine();
        looseEngine.modifiers = snapshot(false, 0.0, 1.0, "", 1e9);
        DefaultActionResolver looseResolver = new DefaultActionResolver(
                looseEngine, new DefaultEffectApplier(looseEngine));
        MutableBattleState looseState = initialState(ctx);
        var loose = looseResolver.resolve(
                ctx, looseState, new ActionChoice(0, 1000, -1), new ArrayList<>());
        assertTrue(loose.valid());
        assertTrue(loose.totalDamage() > 100.0);
        assertEquals(0, looseEngine.consumeLimitCalls);
    }

    @Test
    void enemyInscriptionAccumulatesNonRateAttacksAndRespectsCaps() {
        CompiledSkill standard = skillOf(1010, 0, 3, List.of(), List.of(
                attackOf(AttackVariant.STANDARD, List.of("Fire"), List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        CompiledSkill rateBased = skillOf(1011, 0, 3, List.of(), List.of(
                attackOf(AttackVariant.FIXED_HP_RATE_ATTACK, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(standard, rateBased),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        MutableBattleState st = initialState(ctx);
        addEnemyInscription(st);
        var outcome = resolver.resolve(ctx, st, new ActionChoice(0, 1010, -1), new ArrayList<>());
        assertTrue(outcome.valid());
        assertEquals(outcome.totalDamage(), st.enemyInscriptionDamage(), 1e-9);
        assertEquals(3, st.enemyInscriptionHits());

        // 累计值与命中数均受上限约束。
        st.setEnemyInscriptionDamage(2_000_000_000.0);
        st.setEnemyInscriptionHits(99);
        resolver.resolve(ctx, st, new ActionChoice(0, 1010, -1), new ArrayList<>());
        assertEquals(2_000_000_000.0, st.enemyInscriptionDamage(), 1e-3);
        assertEquals(100, st.enemyInscriptionHits());

        // 比例类攻击不参与累计。
        MutableBattleState rateState = initialState(ctx);
        addEnemyInscription(rateState);
        var rateOutcome = resolver.resolve(
                ctx, rateState, new ActionChoice(0, 1011, -1), new ArrayList<>());
        assertTrue(rateOutcome.valid());
        assertTrue(rateOutcome.totalDamage() > 0.0);
        assertEquals(0.0, rateState.enemyInscriptionDamage(), 1e-9);
        assertEquals(0, rateState.enemyInscriptionHits());
    }

    @Test
    void inscriptionAttackMissesWithoutAccumulatedDamageOrWhenBorderTooHigh() {
        CompiledSkill release = skillOf(1020, 0, 2, List.of(), List.of(
                attackOf(AttackVariant.INSCRIPTION_ATTACK, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(), 0.0)),
                List.of());
        BattleContext ctx = contextOf(
                BattleMode.NORMAL, List.of(release),
                enemyOf(Map.of(), 100_000_000L, 100_000_000L, null), StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        MutableBattleState emptyState = initialState(ctx);
        addEnemyInscription(emptyState);
        emptyState.setEnemyInscriptionDamage(0.0);
        double dpBefore = emptyState.enemyDp();
        var empty = resolver.resolve(ctx, emptyState, new ActionChoice(0, 1020, -1), new ArrayList<>());
        assertTrue(empty.valid());
        assertEquals(0.0, empty.totalDamage(), 1e-9);
        assertFalse(empty.dpBroken());
        assertEquals(dpBefore, emptyState.enemyDp(), 1e-9);
        assertEquals(0.0, emptyState.odGauge(), 1e-9);
        assertFalse(hasEnemyInscription(emptyState));
        assertEquals(0.0, emptyState.enemyInscriptionDamage(), 1e-9);
        assertEquals(0, emptyState.enemyInscriptionHits());

        MutableBattleState borderState = initialState(ctx);
        addEnemyInscription(borderState);
        borderState.setEnemyInscriptionDamage(1000.0);
        borderState.setParamBorderBonus(5000);
        var border = resolver.resolve(ctx, borderState, new ActionChoice(0, 1020, -1), new ArrayList<>());
        assertTrue(border.valid());
        assertEquals(0.0, border.totalDamage(), 1e-9);
        assertFalse(hasEnemyInscription(borderState));
        assertEquals(0.0, borderState.enemyInscriptionDamage(), 1e-9);
        assertEquals(0, borderState.enemyInscriptionHits());
    }

    @Test
    void inscriptionReleaseIgnoresElementShieldSplitsHitsAndClearsState() {
        CompiledSkill release = skillOf(1030, 0, 2, List.of(), List.of(
                attackOf(AttackVariant.INSCRIPTION_ATTACK, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(), 5.0)),
                List.of());
        EnemySetup shieldedEnemy = enemyOf(
                Map.of(), 100_000_000L, 100_000_000L, new ElementShieldIr(0.99, 100, List.of("Ice")));
        BattleContext ctx = contextOf(BattleMode.EX, List.of(release), shieldedEnemy, StatusCatalog.empty());

        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));
        MutableBattleState st = initialState(ctx);
        st.setEnemyDp(0.0);
        addEnemyInscription(st);
        st.setEnemyInscriptionDamage(50_000_000.0);
        st.setEnemyInscriptionHits(5);
        double breakRateBefore = st.breakRate();
        var released = resolver.resolve(ctx, st, new ActionChoice(0, 1030, -1), new ArrayList<>());

        assertTrue(released.valid());
        // 无视属性盾、不吃 EX 二次衰减、按命中数均分累计伤害。
        assertEquals(50_000_000.0, released.totalDamage(), 1e-3);
        assertEquals(1, st.elementShieldRemaining());
        assertEquals(breakRateBefore, st.breakRate(), 1e-9);
        assertFalse(hasEnemyInscription(st));
        assertEquals(0.0, st.enemyInscriptionDamage(), 1e-9);
        assertEquals(0, st.enemyInscriptionHits());

        // 开启伤害限制后每个 Hit 伤害被压制为 1.0。
        RecordingStatusEngine limitedEngine = new RecordingStatusEngine();
        DefaultActionResolver limitedResolver = new DefaultActionResolver(
                limitedEngine, new DefaultEffectApplier(limitedEngine));
        MutableBattleState limitedState = initialState(ctx);
        limitedState.setEnemyDp(0.0);
        limitedState.addStatus(244000209, 1.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END);
        addEnemyInscription(limitedState);
        limitedState.setEnemyInscriptionDamage(50_000_000.0);
        limitedState.setEnemyInscriptionHits(5);
        var limited = limitedResolver.resolve(
                ctx, limitedState, new ActionChoice(0, 1030, -1, "", true), new ArrayList<>());
        assertTrue(limited.valid());
        assertEquals(5.0, limited.totalDamage(), 1e-9);

        // 承伤上限封顶并扣层。
        RecordingStatusEngine cappedEngine = new RecordingStatusEngine();
        cappedEngine.modifiers = snapshot(false, 0.0, 1.0, "", 500.0);
        DefaultActionResolver cappedResolver = new DefaultActionResolver(
                cappedEngine, new DefaultEffectApplier(cappedEngine));
        MutableBattleState cappedState = initialState(ctx);
        cappedState.setEnemyDp(0.0);
        addEnemyInscription(cappedState);
        cappedState.setEnemyInscriptionDamage(50_000_000.0);
        cappedState.setEnemyInscriptionHits(5);
        var capped = cappedResolver.resolve(
                ctx, cappedState, new ActionChoice(0, 1030, -1), new ArrayList<>());
        assertTrue(capped.valid());
        assertEquals(500.0, capped.totalDamage(), 1e-9);
        assertEquals(1, cappedEngine.consumeLimitCalls);
        assertFalse(hasEnemyInscription(cappedState));
    }

    @Test
    void defeatingSummonsWhileBossLivesReportsEnemyDefeatedFalseAndClearsStatuses() {
        CompiledSkillPart aoeAttack = partOf(
                "aoe",
                new EffectPrimitive.SkillAttack("AttackSkill", AttackVariant.STANDARD),
                TargetType.ALL,
                List.of("Fire"),
                List.of(10_000.0, 20_000.0),
                List.of(2.0, 0.0),
                new PartMultipliers(1.0, 1.0, 0.0),
                "",
                List.of());
        CompiledSkill aoeSkill = new CompiledSkill(
                980, "aoe-kill-summons", new LocalizedText("", "", ""), new LocalizedText("", "", ""),
                1, TargetType.ALL, ConsumeType.SP, 0, 10, 0, false, false,
                List.of(-1), null, "", "", "", List.of(), List.of(), List.of(aoeAttack), List.of());

        EnemySetup boss = enemyOf(Map.of(), 0L, 100_000_000L, null);
        EnemySetup tentacle = new EnemySetup(
                "tentacle", 1, 1.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(),
                List.of(new EnemyBarIr("hp", 1L, "hp", false)),
                null, 1.0, 3.0, 1, 100);
        BattleContext baseCtx = contextOf(BattleMode.NORMAL, List.of(aoeSkill), boss, StatusCatalog.empty());
        BattleContext ctx = new BattleContext(
                baseCtx.mode(), baseCtx.config(), baseCtx.party(), baseCtx.enemy(),
                List.of(), baseCtx.statusCatalog(), baseCtx.maxTurns(), Map.of("tentacle", tentacle));
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        // 1. 主动 AoE 技能击杀槽位 1/2，主 Boss 仍存活。
        MutableBattleState aoeState = initialState(ctx);
        seedSummonsAndStatuses(aoeState, tentacle);
        var aoeOutcome = resolver.resolve(ctx, aoeState, new ActionChoice(0, 980, -1), new ArrayList<>());
        assertTrue(aoeOutcome.valid());
        assertTrue(aoeState.enemyAlive(0));
        assertFalse(aoeState.enemyAlive(1));
        assertFalse(aoeState.enemyAlive(2));
        assertFalse(aoeOutcome.enemyDefeated());
        assertEquals(0, countStatusesForTarget(aoeState, BattleRuntimeState.ENEMY_SLOT_1));
        assertEquals(0, countStatusesForTarget(aoeState, BattleRuntimeState.ENEMY_SLOT_2));
        assertEquals(1, countStatusesForTarget(aoeState, BattleRuntimeState.ENEMY_SLOT_0));
        // 再次召唤复用槽位 1/2 时应无任何残留状态。
        assertEquals(1, aoeState.summonEnemy(tentacle));
        assertEquals(2, aoeState.summonEnemy(tentacle));
        assertEquals(0, countStatusesForTarget(aoeState, BattleRuntimeState.ENEMY_SLOT_1));
        assertEquals(0, countStatusesForTarget(aoeState, BattleRuntimeState.ENEMY_SLOT_2));

        // 2. 神威・裂斬（AoE）击杀槽位 1/2，主 Boss 仍存活。
        MutableBattleState divineState = initialState(ctx);
        seedSummonsAndStatuses(divineState, tentacle);
        divineState.setDivineMightMode(0, true);
        var divineOutcome = resolver.resolve(ctx, divineState, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertTrue(divineOutcome.valid());
        assertEquals("神威・裂斬 ×2", divineOutcome.log().note());
        assertTrue(divineState.enemyAlive(0));
        assertFalse(divineState.enemyAlive(1));
        assertFalse(divineState.enemyAlive(2));
        assertFalse(divineOutcome.enemyDefeated());
        assertEquals(0, countStatusesForTarget(divineState, BattleRuntimeState.ENEMY_SLOT_1));
        assertEquals(0, countStatusesForTarget(divineState, BattleRuntimeState.ENEMY_SLOT_2));
        assertEquals(1, countStatusesForTarget(divineState, BattleRuntimeState.ENEMY_SLOT_0));

        // 3. 普通攻击单体击杀槽位 1，主 Boss 仍存活。
        MutableBattleState normalState = initialState(ctx);
        seedSummonsAndStatuses(normalState, tentacle);
        var normalOutcome = resolver.resolve(
                ctx, normalState, new ActionChoice(0, -1, BattleRuntimeState.ENEMY_SLOT_1), new ArrayList<>());
        assertTrue(normalOutcome.valid());
        assertTrue(normalState.enemyAlive(0));
        assertFalse(normalState.enemyAlive(1));
        assertTrue(normalState.enemyAlive(2));
        assertFalse(normalOutcome.enemyDefeated());
        assertEquals(0, countStatusesForTarget(normalState, BattleRuntimeState.ENEMY_SLOT_1));
        assertEquals(2, countStatusesForTarget(normalState, BattleRuntimeState.ENEMY_SLOT_2));
        assertEquals(1, countStatusesForTarget(normalState, BattleRuntimeState.ENEMY_SLOT_0));
    }

    @Test
    void defeatingBossSlotReportsEnemyDefeatedTrueForNormalActiveAndDivineMight() {
        CompiledSkill killSkill = skillOf(
                981, 0, 1, List.of(),
                List.of(attackOf(AttackVariant.STANDARD, List.of("Fire"),
                        List.of(10_000.0, 20_000.0), List.of(2.0, 0.0), 0.0)),
                List.of());
        EnemySetup weakBoss = new EnemySetup(
                "boss", 1, 1.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(),
                List.of(new EnemyBarIr("hp", 1L, "hp", false)),
                null, 1.0, 3.0, 1, 100);
        BattleContext ctx = contextOf(BattleMode.NORMAL, List.of(killSkill), weakBoss, StatusCatalog.empty());
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultActionResolver resolver = new DefaultActionResolver(engine, new DefaultEffectApplier(engine));

        // 普通攻击击杀主 Boss。
        MutableBattleState normalState = initialState(ctx);
        var normalOutcome = resolver.resolve(
                ctx, normalState, new ActionChoice(0, -1, BattleRuntimeState.ENEMY_SLOT_0), new ArrayList<>());
        assertTrue(normalOutcome.valid());
        assertFalse(normalState.enemyAlive(0));
        assertTrue(normalOutcome.enemyDefeated());

        // 主动技能击杀主 Boss。
        MutableBattleState activeState = initialState(ctx);
        var activeOutcome = resolver.resolve(
                ctx, activeState, new ActionChoice(0, 981, BattleRuntimeState.ENEMY_SLOT_0), new ArrayList<>());
        assertTrue(activeOutcome.valid());
        assertFalse(activeState.enemyAlive(0));
        assertTrue(activeOutcome.enemyDefeated());

        // 神威・裂斬击杀主 Boss。
        MutableBattleState divineState = initialState(ctx);
        divineState.setDivineMightMode(0, true);
        var divineOutcome = resolver.resolve(
                ctx, divineState, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertTrue(divineOutcome.valid());
        assertEquals("神威・裂斬 ×2", divineOutcome.log().note());
        assertFalse(divineState.enemyAlive(0));
        assertTrue(divineOutcome.enemyDefeated());
    }

    @Test
    void fragileJoinsDefenseDownZoneOnlyWhenHittingWeakness() {
        CompiledSkill fireSkill = skillOf(
                991, 0, 1, List.of(),
                List.of(attackOf(AttackVariant.STANDARD, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(1.0, 0.0), 0.0)),
                List.of());
        EnemySetup weakEnemy = new EnemySetup(
                "weak-boss", 100, 1.0, 0, 0, 100.0,
                EnemyResistancesIr.fromRaw(Map.of("fire", -50), Map.of(), false, List.of()),
                List.of(),
                List.of(new EnemyBarIr("hp", 100_000_000L, "hp", false)),
                null, 1.0, 3.0, 1, 100);
        EnemySetup neutralEnemy = new EnemySetup(
                "neutral-boss", 100, 1.0, 0, 0, 100.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(),
                List.of(new EnemyBarIr("hp", 100_000_000L, "hp", false)),
                null, 1.0, 3.0, 1, 100);

        DebuffSkillInput defDown = new DebuffSkillInput("def", 30.0, 30.0, 0.0, 0.0, 0.0, 0, 1, 1.0, 1);
        DebuffSkillInput fragile = new DebuffSkillInput("fragile", 40.0, 40.0, 0.0, 0.0, 0.0, 0, 1, 1.0, 1);
        ModifierSnapshot onlyDef = new ModifierSnapshot(
                List.of(), 0.0, List.of(defDown), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 0.0, 1.0, "", 0.0, List.of());
        ModifierSnapshot defAndFragile = new ModifierSnapshot(
                List.of(), 0.0, List.of(defDown), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 0.0, 1.0, "", 0.0, List.of(fragile));

        // 命中弱点敌人：减防乘区由 1.30 -> 1.70，弱点乘区保持 1.50
        RecordingStatusEngine weakEng = new RecordingStatusEngine();
        DefaultActionResolver weakRes = new DefaultActionResolver(weakEng, new DefaultEffectApplier(weakEng));
        BattleContext weakCtx = contextOf(BattleMode.NORMAL, List.of(fireSkill), weakEnemy, StatusCatalog.empty());
        weakEng.modifiers = onlyDef;
        double dmgOnlyDef = weakRes.resolve(weakCtx, initialState(weakCtx), new ActionChoice(0, 991, -1), new ArrayList<>()).totalDamage();
        weakEng.modifiers = defAndFragile;
        double dmgWithFragile = weakRes.resolve(weakCtx, initialState(weakCtx), new ActionChoice(0, 991, -1), new ArrayList<>()).totalDamage();
        assertEquals(1.70 / 1.30, dmgWithFragile / dmgOnlyDef, 1e-6, "脆弱应加算在减防乘区内");

        // 命中非弱点敌人：脆弱不生效
        RecordingStatusEngine neutEng = new RecordingStatusEngine();
        DefaultActionResolver neutRes = new DefaultActionResolver(neutEng, new DefaultEffectApplier(neutEng));
        BattleContext neutCtx = contextOf(BattleMode.NORMAL, List.of(fireSkill), neutralEnemy, StatusCatalog.empty());
        neutEng.modifiers = onlyDef;
        double nOnlyDef = neutRes.resolve(neutCtx, initialState(neutCtx), new ActionChoice(0, 991, -1), new ArrayList<>()).totalDamage();
        neutEng.modifiers = defAndFragile;
        double nWithFragile = neutRes.resolve(neutCtx, initialState(neutCtx), new ActionChoice(0, 991, -1), new ArrayList<>()).totalDamage();
        assertEquals(nOnlyDef, nWithFragile, 1e-6, "非弱点命中时脆弱不应生效");
    }

    @Test
    void mindEyeChargeAndZoneAddIntoAttackBuffZoneInsteadOfMultiplying() {
        CompiledSkill fireSkill = skillOf(
                992, 0, 1, List.of(),
                List.of(attackOf(AttackVariant.STANDARD, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(1.0, 0.0), 0.0)),
                List.of());
        EnemySetup weakEnemy = new EnemySetup(
                "weak-boss", 100, 1.0, 0, 0, 100.0,
                EnemyResistancesIr.fromRaw(Map.of("fire", -50), Map.of(), false, List.of()),
                List.of(),
                List.of(new EnemyBarIr("hp", 100_000_000L, "hp", false)),
                null, 1.0, 3.0, 1, 100);
        BuffSkillInput atk100 = new BuffSkillInput("atk100", 100.0, 0.0, 0.0, 0.0, 0, 1, 1.0, 1, false);
        RecordingStatusEngine eng = new RecordingStatusEngine();
        DefaultActionResolver res = new DefaultActionResolver(eng, new DefaultEffectApplier(eng));
        BattleContext ctx = contextOf(BattleMode.NORMAL, List.of(fireSkill), weakEnemy, StatusCatalog.empty());

        eng.modifiers = new ModifierSnapshot(
                List.of(atk100), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 0.0, 1.0, "", 0.0, List.of());
        double base = res.resolve(ctx, initialState(ctx), new ActionChoice(0, 992, -1), new ArrayList<>()).totalDamage();

        // 心眼 +60%：加攻乘区 2.0 -> 2.6（而非 2.0 * 1.6 = 3.2）
        eng.modifiers = new ModifierSnapshot(
                List.of(atk100), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, true, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 60.0, 0.0, 1.0, "", 0.0, List.of());
        double withMindEye = res.resolve(ctx, initialState(ctx), new ActionChoice(0, 992, -1), new ArrayList<>()).totalDamage();
        assertEquals(2.60 / 2.0, withMindEye / base, 1e-6);

        // 充能 +30%：加攻乘区 2.0 -> 2.3（而非 2.0 * 1.3 = 2.6）
        eng.modifiers = new ModifierSnapshot(
                List.of(atk100), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, true, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 30.0, 1.0, "", 0.0, List.of());
        double withCharge = res.resolve(ctx, initialState(ctx), new ActionChoice(0, 992, -1), new ArrayList<>()).totalDamage();
        assertEquals(2.30 / 2.0, withCharge / base, 1e-6);

        // 场地 1.65（+65%）：加攻乘区 2.0 -> 2.65（而非 2.0 * 1.65 = 3.3）
        eng.modifiers = new ModifierSnapshot(
                List.of(atk100), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                "FireZone", 0.0, 0.0, 1.65, "Fire", 0.0, List.of());
        double withZone = res.resolve(ctx, initialState(ctx), new ActionChoice(0, 992, -1), new ArrayList<>()).totalDamage();
        assertEquals(2.65 / 2.0, withZone / base, 1e-6);
    }

    @Test
    void weaknessAndResistUseCombinedMultiplierAndBlockOdOnResist() {
        CompiledSkill fireGunSkill = skillOf(
                993, 0, 1, List.of(),
                List.of(attackOf(AttackVariant.STANDARD, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(1.0, 0.0), 0.0)),
                List.of());
        // 50% 武器抗性（gun: +50）× 50% 元素弱点（fire: -50） => 0.5 * 1.5 = 0.75 < 1.0（RESIST）
        EnemySetup mixedResist = new EnemySetup(
                "mixed-boss", 100, 1.0, 0, 0, 100.0,
                EnemyResistancesIr.fromRaw(Map.of("gun", 50, "fire", -50), Map.of(), false, List.of()),
                List.of(),
                List.of(new EnemyBarIr("hp", 100_000_000L, "hp", false)),
                null, 1.0, 3.0, 1, 100);
        // 固有中性 + 主动 ResistDown 45% => 1.45 > 1.0（WEAK）
        EnemySetup neutral = new EnemySetup(
                "neutral-boss", 100, 1.0, 0, 0, 100.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(),
                List.of(new EnemyBarIr("hp", 100_000_000L, "hp", false)),
                null, 1.0, 3.0, 1, 100);

        DebuffSkillInput fragile = new DebuffSkillInput("fragile", 40.0, 40.0, 0.0, 0.0, 0.0, 0, 1, 1.0, 1);
        DebuffSkillInput resistDown = new DebuffSkillInput("resistDown", 45.0, 45.0, 0.0, 0.0, 0.0, 0, 1, 1.0, 1);

        RecordingStatusEngine mixEng = new RecordingStatusEngine();
        DefaultActionResolver mixRes = new DefaultActionResolver(mixEng, new DefaultEffectApplier(mixEng));
        BattleContext mixCtx = contextOf(BattleMode.NORMAL, List.of(fireGunSkill), mixedResist, StatusCatalog.empty());
        mixEng.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 0.0, 1.0, "", 0.0, List.of());
        MutableBattleState mixPlain = initialState(mixCtx);
        double plainDmg = mixRes.resolve(mixCtx, mixPlain, new ActionChoice(0, 993, -1), new ArrayList<>()).totalDamage();
        assertEquals(0.0, mixPlain.odGauge(), 1e-9, "被抵抗攻击不应产生 Hit OD");

        mixEng.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, true, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 60.0, 0.0, 1.0, "", 0.0, List.of(fragile));
        MutableBattleState mixBoost = initialState(mixCtx);
        double boostDmg = mixRes.resolve(mixCtx, mixBoost, new ActionChoice(0, 993, -1), new ArrayList<>()).totalDamage();
        assertEquals(plainDmg, boostDmg, 1e-6, "综合倍率 0.75 为抵抗时不应触发心眼或脆弱");

        // 固有中性 + ResistDown 45% => 命中弱点，触发心眼/脆弱并产 OD
        RecordingStatusEngine neuEng = new RecordingStatusEngine();
        DefaultActionResolver neuRes = new DefaultActionResolver(neuEng, new DefaultEffectApplier(neuEng));
        BattleContext neuCtx = contextOf(BattleMode.NORMAL, List.of(fireGunSkill), neutral, StatusCatalog.empty());
        neuEng.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(resistDown), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 0.0, 1.0, "", 0.0, List.of());
        MutableBattleState neuPlain = initialState(neuCtx);
        double nPlain = neuRes.resolve(neuCtx, neuPlain, new ActionChoice(0, 993, -1), new ArrayList<>()).totalDamage();
        assertTrue(neuPlain.odGauge() > 0.0, "ResistDown 抬升至 1.45 后应正常产生 Hit OD");

        neuEng.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(resistDown), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, true, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 60.0, 0.0, 1.0, "", 0.0, List.of(fragile));
        MutableBattleState neuBoost = initialState(neuCtx);
        double nBoost = neuRes.resolve(neuCtx, neuBoost, new ActionChoice(0, 993, -1), new ArrayList<>()).totalDamage();
        assertEquals(1.60 * 1.40, nBoost / nPlain, 1e-6, "ResistDown 抬升至弱点后心眼与脆弱应生效");
    }

    @Test
    void enemyWhiteDebuffCompetesWithCritMinusFifty() {
        CompiledSkill skill = skillOf(
                994, 0, 1, List.of(),
                List.of(attackOf(AttackVariant.STANDARD, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(1.0, 0.0), 0.0)),
                List.of());
        EnemySetup boss = new EnemySetup(
                "boss", 500, 1.0, 0, 0, 100.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(),
                List.of(new EnemyBarIr("hp", 100_000_000L, "hp", false)),
                null, 1.0, 3.0, 1, 100);
        RecordingStatusEngine eng = new RecordingStatusEngine();
        DefaultActionResolver res = new DefaultActionResolver(eng, new DefaultEffectApplier(eng));
        BattleContext ctx = contextOf(BattleMode.NORMAL, List.of(skill), boss, StatusCatalog.empty());

        eng.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                true, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 0.0, 1.0, "", 0.0, List.of(), 0.0, 0.0, 0.0);
        double critNoDebuff = res.resolve(ctx, initialState(ctx), new ActionChoice(0, 994, -1), new ArrayList<>()).totalDamage();

        // 灾厄(-20)在暴击时被暴击(-50)覆盖
        eng.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                true, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 0.0, 1.0, "", 0.0, List.of(), 20.0, 0.0, 0.0);
        double critDisaster = res.resolve(ctx, initialState(ctx), new ActionChoice(0, 994, -1), new ArrayList<>()).totalDamage();
        assertEquals(critNoDebuff, critDisaster, 1e-6);

        // 骇客(-100)覆盖暴击(-50)，净边界额外降低 50，伤害更高
        eng.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                true, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 0.0, 1.0, "", 0.0, List.of(), 100.0, 0.0, 0.0);
        double critHacking = res.resolve(ctx, initialState(ctx), new ActionChoice(0, 994, -1), new ArrayList<>()).totalDamage();
        assertTrue(critHacking > critNoDebuff, "骇客 -100 应优于暴击 -50");
    }

    @Test
    void superBreakAndSuperDownRaiseBreakCapAndClearOnBreakDownEnd() {
        CompiledSkill drSkill = skillOf(
                995, 0, 1, List.of(),
                List.of(attackOf(AttackVariant.STANDARD, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(1.0, 0.0), 10.0)),
                List.of());
        EnemySetup boss = new EnemySetup(
                "boss", 100, 1.0, 0, 0, 100.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 0L, "dp", false)),
                List.of(new EnemyBarIr("hp", 100_000_000L, "hp", false)),
                null, 1.0, 3.0, 1, 100);
        com.hbr.planner.model.ir.SpecialStatusIr superDownIr = new com.hbr.planner.model.ir.SpecialStatusIr(
                995001, 995001, "SpecialStatus.TestSuperBreakDown", "SuperBreakDown", "Debuff", "Break",
                "SuperBreakDown", false, false, false, false, false, false);
        RecordingStatusEngine eng = new RecordingStatusEngine();
        DefaultActionResolver res = new DefaultActionResolver(eng, new DefaultEffectApplier(eng));
        BattleContext ctx = contextOf(BattleMode.NORMAL, List.of(drSkill), boss,
                StatusCatalog.from(List.of(superDownIr)));

        // 强击破 +3.0 -> 上限 6.0
        eng.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 0.0, 1.0, "", 0.0, List.of(), 0.0, 3.0, 0.0);
        MutableBattleState stSb = initialState(ctx);
        stSb.setBroken(true);
        res.resolve(ctx, stSb, new ActionChoice(0, 995, -1), new ArrayList<>());
        assertEquals(6.0, stSb.breakRate(), 1e-9);

        // 强击破(+3.0) + 倒下回合内超倒下(+3.0) -> 叠加到 9.0
        eng.modifiers = new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(), CritDamageConfig.DEFAULT,
                false, 0.0, 0, 0, 0, 0, false, false, 0.0, 1.0, 1.0, 0.0, 0.0,
                null, 0.0, 0.0, 1.0, "", 0.0, List.of(), 0.0, 3.0, 3.0);
        MutableBattleState stBoth = initialState(ctx);
        stBoth.setBroken(true);
        stBoth.setEnemyBreakDownTurn(0, 1);
        res.resolve(ctx, stBoth, new ActionChoice(0, 995, -1), new ArrayList<>());
        assertEquals(9.0, stBoth.breakRate(), 1e-9);

        // 敌方回合末倒下归零时清除 SuperBreakDown 状态
        stBoth.addStatus(995001, 3.0, 2, 0, BattleRuntimeState.ENEMY_SLOT_0, false, EffectExitCond.NONE);
        com.hbr.planner.simulator.enemy.EnemyTurnExecutor.executeEnemyTurn(
                ctx, stBoth, eng, null, new DefaultEffectApplier(eng), TurnKind.NORMAL, new ArrayList<>());
        assertEquals(0, stBoth.enemyBreakDownTurn(0));
        assertEquals(0, countStatusesForTarget(stBoth, BattleRuntimeState.ENEMY_SLOT_0));
    }

    @Test
    void backlinePursuitTriggersInOptimisticModeAndStopsWhenSynchroBacklineUnlocked() {
        CompiledSkill atkSkill = skillOf(
                996, 0, 1, List.of(),
                List.of(attackOf(AttackVariant.STANDARD, List.of("Fire"),
                        List.of(1000.0, 2000.0), List.of(1.0, 0.0), 0.0)),
                List.of());
        PartyMember front = new PartyMember(
                0, "Front", 101, "Attacker", "Fire", "Stab", TEST_STATS,
                List.of(new SkillLoadout(atkSkill, 10, -1)), List.of(),
                new com.hbr.planner.core.damage.EquipmentConfig(false, false, false, 0), 0);
        PartyMember back1 = new PartyMember(
                1, "Back1", 102, "Attacker", "Fire", "Strike", TEST_STATS,
                List.of(), List.of(),
                new com.hbr.planner.core.damage.EquipmentConfig(false, false, false, 0), 0);
        PartyMember back2 = new PartyMember(
                2, "Back2", 103, "Attacker", "Fire", "Stab", TEST_STATS,
                List.of(), List.of(),
                new com.hbr.planner.core.damage.EquipmentConfig(false, false, false, 0), 0);
        // 斩追突：back3（Slash）克制 front（Stab），应优先被选中（5%克制）。
        PartyMember back3Counter = new PartyMember(
                3, "Back3", 104, "Attacker", "Fire", "Slash", TEST_STATS,
                List.of(), List.of(),
                new com.hbr.planner.core.damage.EquipmentConfig(false, false, false, 0), 0);
        EnemySetup boss = new EnemySetup(
                "boss", 100, 1.0, 0, 0, 100.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(),
                List.of(new EnemyBarIr("hp", 100_000_000L, "hp", false)),
                null, 1.0, 3.0, 1, 100);
        BattleContext dummy = BattleContext.dummy(BattleMode.NORMAL, 10, 0.0, 100_000_000.0);
        BattleContext optCtx = new BattleContext(
                BattleMode.NORMAL, dummy.config(), List.of(front, back1, back2, back3Counter), boss, List.of(),
                StatusCatalog.empty(), 10, Map.of(), com.hbr.planner.simulator.SynchroConfig.NONE,
                com.hbr.planner.simulator.IncomingDamageMode.AVERAGE,
                com.hbr.planner.simulator.ProbabilisticMode.OPTIMISTIC, List.of(),
                com.hbr.planner.simulator.ElementTranscendenceConfig.NONE);
        BattleContext pessCtx = new BattleContext(
                BattleMode.NORMAL, dummy.config(), List.of(front, back1, back2, back3Counter), boss, List.of(),
                StatusCatalog.empty(), 10, Map.of(), com.hbr.planner.simulator.SynchroConfig.NONE,
                com.hbr.planner.simulator.IncomingDamageMode.AVERAGE,
                com.hbr.planner.simulator.ProbabilisticMode.PESSIMISTIC, List.of(),
                com.hbr.planner.simulator.ElementTranscendenceConfig.NONE);
        RecordingStatusEngine eng = new RecordingStatusEngine();
        DefaultActionResolver res = new DefaultActionResolver(eng, new DefaultEffectApplier(eng));

        List<TurnLogEntry> optLog = new ArrayList<>();
        res.resolve(optCtx, initialState(optCtx), new ActionChoice(0, 996, -1), optLog);
        assertTrue(optLog.stream().anyMatch(e -> e instanceof com.hbr.planner.simulator.TurnEventLog ev
                && "BACKLINE_PURSUIT".equals(ev.phase())
                && ev.message().contains("成员 3")
                && ev.message().contains("5%克制")), "乐观模式应优先触发武器克制链后排追击: " + optLog);

        List<TurnLogEntry> pessLog = new ArrayList<>();
        res.resolve(pessCtx, initialState(pessCtx), new ActionChoice(0, 996, -1), pessLog);
        assertFalse(pessLog.stream().anyMatch(e -> e instanceof com.hbr.planner.simulator.TurnEventLog ev
                && "BACKLINE_PURSUIT".equals(ev.phase())), "悲观模式不应触发后排基础追击");

        MutableBattleState synchroUnlocked = initialState(optCtx);
        synchroUnlocked.setSynchroBacklineActionUnlocked(true);
        List<TurnLogEntry> lockedLog = new ArrayList<>();
        res.resolve(optCtx, synchroUnlocked, new ActionChoice(0, 996, -1), lockedLog);
        assertFalse(lockedLog.stream().anyMatch(e -> e instanceof com.hbr.planner.simulator.TurnEventLog ev
                && "BACKLINE_PURSUIT".equals(ev.phase())), "同步 1000% 后排行动状态下应停用追击");
    }

    private static void seedSummonsAndStatuses(MutableBattleState st, EnemySetup tentacle) {
        assertEquals(1, st.summonEnemy(tentacle));
        assertEquals(2, st.summonEnemy(tentacle));
        st.addStatus(200, 0.3, 2, 0, BattleRuntimeState.ENEMY_SLOT_0, false, EffectExitCond.ENEMY_TURN_END);
        st.addStatus(201, 0.3, 2, 0, BattleRuntimeState.ENEMY_SLOT_1, false, EffectExitCond.ENEMY_TURN_END);
        st.addStatus(244000223, 1.0, 2, 0, BattleRuntimeState.ENEMY_SLOT_1, false, EffectExitCond.NONE);
        st.addStatus(202, 0.3, 2, 0, BattleRuntimeState.ENEMY_SLOT_2, false, EffectExitCond.ENEMY_TURN_END);
        st.addStatus(244000223, 1.0, 2, 0, BattleRuntimeState.ENEMY_SLOT_2, false, EffectExitCond.NONE);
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

    private static final EffectLifecycleIr LIFECYCLE =
            new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of());

    private static final MemberStats TEST_STATS =
            new MemberStats(500, 500, 300, 300, 400, 300, 10_000, 10_000);

    private static CompiledSkillPart partOf(
            String label,
            EffectPrimitive primitive,
            TargetType targetType,
            List<String> elements,
            List<Double> power,
            List<Double> value,
            PartMultipliers multipliers,
            String cond,
            List<CompiledSkill> branches) {
        return new CompiledSkillPart(
                label, primitive, targetType, "Gun", elements, power, value, List.of(),
                0, 0, multipliers, new StatWeights(1, 0, 1, 0, 0, 0),
                List.of(), List.of(), cond, "", "", List.of(), LIFECYCLE, branches);
    }

    private static CompiledSkillPart attackOf(
            AttackVariant variant,
            List<String> elements,
            List<Double> power,
            List<Double> value,
            double dr) {
        return partOf("attack", new EffectPrimitive.SkillAttack("AttackSkill", variant),
                TargetType.SINGLE, elements, power, value, new PartMultipliers(1.0, 1.0, dr), "", List.of());
    }

    private static CompiledSkillPart markerPart() {
        return partOf("marker",
                new EffectPrimitive.DefenseModifier("DefenseUp", DefenseModMode.DEFENSE_UP, false),
                TargetType.SELF, List.of(), List.of(0.0), List.of(), null, "", List.of());
    }

    private static CompiledSkillPart extraTurnPart() {
        return partOf("extraTurn",
                new EffectPrimitive.AdditionalTurnEffect(
                        "AdditionalTurn",
                        com.hbr.planner.model.ir.ExtraTurnMode.ADDITIONAL_TURN,
                        false),
                TargetType.SELF, List.of(), List.of(1.0), List.of(), null, "", List.of());
    }

    private static CompiledSkill skillOf(
            int id,
            int spCost,
            int hitCount,
            List<CompiledSkillPart> pre,
            List<CompiledSkillPart> attack,
            List<CompiledSkillPart> post) {
        return new CompiledSkill(id, "skill-" + id, new LocalizedText("", "", ""), new LocalizedText("", "", ""),
                hitCount, TargetType.SINGLE, ConsumeType.SP, spCost, 10, 0, false, false,
                List.of(-1), null, "", "", "", List.of(), pre, attack, post);
    }

    private static EnemySetup enemyOf(
            Map<String, Integer> rawResistances, long dp, long hp, ElementShieldIr shield) {
        return new EnemySetup(
                "target", 200, 1.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(rawResistances, Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", dp, "dp", false)),
                List.of(new EnemyBarIr("hp", hp, "hp", false)),
                shield, 1.0, 3.0, 1, 100);
    }

    private static BattleContext contextOf(
            BattleMode mode, List<CompiledSkill> skills, EnemySetup enemy, StatusCatalog catalog) {
        BattleContext base = BattleContext.dummy(mode, 20, 1_000_000, 1_000_000);
        PartyMember member = base.party().get(0);
        PartyMember equipped = new PartyMember(
                member.index(), member.characterLabel(), member.styleId(), member.role(),
                "Fire", "Gun", TEST_STATS,
                skills.stream().map(skill -> new SkillLoadout(skill, 1, -1)).toList(),
                List.of(), member.equipment(), member.limitBreak());
        List<PartyMember> party = new ArrayList<>(base.party());
        party.set(0, equipped);
        return new BattleContext(mode, base.config(), party, enemy, List.of(), catalog, 20);
    }

    private static MutableBattleState initialState(BattleContext ctx) {
        return new BattleSimulator().initialState(ctx).toMutable();
    }

    private static ModifierSnapshot snapshot(
            boolean mindEye,
            double mindEyeBonus,
            double zoneMultiplier,
            String zoneElement,
            double takenDamageLimit) {
        return new ModifierSnapshot(
                List.of(), 0.0, List.of(), 0.0, List.of(),
                CritDamageConfig.DEFAULT, false, 0.0, 0, 0, 0, 0, mindEye, false,
                0.0, 1.0, 1.0, 0.0, 0.0, "",
                mindEyeBonus, 0.0, zoneMultiplier, zoneElement, takenDamageLimit);
    }

    private static double resolveSkill(DefaultActionResolver resolver, BattleContext ctx, int skillId) {
        MutableBattleState st = initialState(ctx);
        st.setSp(0, 0);
        var outcome = resolver.resolve(ctx, st, new ActionChoice(0, skillId, -1), new ArrayList<>());
        assertTrue(outcome.valid());
        return outcome.totalDamage();
    }

    private static double resolveWithToken(
            DefaultActionResolver resolver, BattleContext ctx, int skillId, int token) {
        MutableBattleState st = initialState(ctx);
        st.setSp(0, 0);
        st.setToken(0, token);
        var outcome = resolver.resolve(ctx, st, new ActionChoice(0, skillId, -1), new ArrayList<>());
        assertTrue(outcome.valid());
        return outcome.totalDamage();
    }

    private static double resolveWithDivineMight(
            DefaultActionResolver resolver, BattleContext ctx, int skillId, boolean divineMight) {
        MutableBattleState st = initialState(ctx);
        st.setSp(0, 0);
        st.setEnemyDp(0.0);
        if (divineMight) {
            st.setDivineMightMode(0, true);
        }
        if (skillId == 972) {
            st.setEnemyInscriptionDamage(1000.0);
        }
        var outcome = resolver.resolve(ctx, st, new ActionChoice(0, skillId, -1), new ArrayList<>());
        assertTrue(outcome.valid());
        return outcome.totalDamage();
    }

    private static void addEnemyInscription(MutableBattleState st) {
        st.addStatus(244000223, 1.0, 2, 0, BattleRuntimeState.ENEMY_TARGET_INDEX, false, EffectExitCond.NONE);
    }

    private static boolean hasEnemyInscription(MutableBattleState st) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) == BattleRuntimeState.ENEMY_TARGET_INDEX
                    && st.statusId(index) == 244000223) {
                return true;
            }
        }
        return false;
    }

    private static long countEvents(List<String> events, String prefix) {
        return events.stream().filter(event -> event.startsWith(prefix)).count();
    }

    private static final class RecordingEffectApplier implements EffectApplier {
        private final EffectApplier delegate;
        private final List<String> selectedElements = new ArrayList<>();

        private RecordingEffectApplier(EffectApplier delegate) {
            this.delegate = delegate;
        }

        @Override
        public void applyPart(
                BattleContext ctx,
                MutableBattleState st,
                EffectSource source,
                CompiledSkillPart part,
                List<TurnLogEntry> log) {
            selectedElements.add(source.selectedElement());
            delegate.applyPart(ctx, st, source, part, log);
        }
    }

    private static final class RecordingStatusEngine implements StatusEngine {
        private final List<String> events = new ArrayList<>();
        private ModifierSnapshot modifiers = ModifierSnapshot.empty();
        private int consumeLimitCalls;

        @Override
        public void apply(BattleContext ctx, MutableBattleState st, StatusApplication application) {
            events.add("APPLY:" + application.limitCategory());
        }

        @Override
        public ModifierSnapshot modifiersFor(
                BattleContext ctx, MutableBattleState st, int attackerIndex, AttackProfile profile) {
            events.add("MODIFIERS");
            return modifiers;
        }

        @Override
        public void onAttackSkillUsed(
                BattleContext ctx, MutableBattleState st, int attackerIndex, AttackProfile profile) {
            events.add("ON_ATTACK_SKILL_USED");
        }

        @Override
        public void onPlayerTurnEnd(BattleContext ctx, MutableBattleState st, TurnKind turnKind, int actorMask) {
        }

        @Override
        public void onEnemyTurnEnd(BattleContext ctx, MutableBattleState st) {
        }

        @Override
        public int dispel(
                BattleContext ctx, MutableBattleState st, int targetIndex,
                boolean buffs, boolean debuffs, int maxCount) {
            return 0;
        }

        @Override
        public boolean consumeTakenDamageLimit(
                BattleContext ctx, MutableBattleState st, int enemyTargetIndex) {
            consumeLimitCalls++;
            return true;
        }
    }
}
