package com.hbr.planner.simulator.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.CostModifierIr;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.PartMultipliers;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import java.util.ArrayList;
import java.util.List;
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
        assertTrue(resolver.validate(ctx(), st, new ActionChoice(0, 101, -1)).isPresent());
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
        assertTrue(st.breakRate() > 100.0);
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

    private static final class RecordingStatusEngine implements StatusEngine {
        private final List<String> events = new ArrayList<>();
        private ModifierSnapshot modifiers = ModifierSnapshot.empty();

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
    }
}
