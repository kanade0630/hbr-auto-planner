package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.model.ir.AttackVariant;
import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.PartMultipliers;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.ProbabilisticMode;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.SynchroConfig;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.spi.TurnFlow;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import com.hbr.planner.simulator.turn.DefaultTurnFlow;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ForkJoinPool;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

/**
 * Wave 2C 求解器契约测试：概率求值口径透传、鬼神与总攻击角色能力候选生成、0 SP 允许与转置键扩展。
 */
class Wave2CSolverContractTest {

    private static final int MTSUKISHIRO08_STYLE_ID = 1004208;
    private static final int STEZUKA03_STYLE_ID = 1010103;
    private static final int EMAB03_STYLE_ID = 1021102;
    private static final int EMAC03_STYLE_ID = 1021203;
    private static final int EMAD03_STYLE_ID = 1021303;

    @Test
    void solveOptionsProbabilisticModeConstructorsAndDefaults() {
        SolveOptions legacy11 = new SolveOptions(
                5, true, OptimizationObjective.MAX_SCORE, null,
                List.of(), true, 16, 1000L, 3, 40, 1.0);
        assertEquals(ProbabilisticMode.PESSIMISTIC, legacy11.probabilisticMode());
        assertEquals(IncomingDamageMode.AVERAGE, legacy11.incomingDamageMode());

        SolveOptions legacy13 = new SolveOptions(
                5, true, OptimizationObjective.MAX_SCORE, null,
                List.of(), true, 16, 1000L, 3, 40, 1.0, IncomingDamageMode.MAX_ROLL, true);
        assertEquals(ProbabilisticMode.PESSIMISTIC, legacy13.probabilisticMode());
        assertEquals(IncomingDamageMode.MAX_ROLL, legacy13.incomingDamageMode());
        assertTrue(legacy13.noBreakCheckEnabled());

        SolveOptions canonicalNull = new SolveOptions(
                5, true, OptimizationObjective.MAX_SCORE, null,
                List.of(), true, 16, 1000L, 3, 40, 1.0, null, false, null);
        assertEquals(ProbabilisticMode.PESSIMISTIC, canonicalNull.probabilisticMode());

        SolveOptions explicitOptimistic = new SolveOptions(
                5, true, OptimizationObjective.MAX_SCORE, null,
                List.of(), true, 16, 1000L, 3, 40, 1.0,
                IncomingDamageMode.AVERAGE, false, ProbabilisticMode.OPTIMISTIC);
        assertEquals(ProbabilisticMode.OPTIMISTIC, explicitOptimistic.probabilisticMode());

        SolveOptions defaults = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 4);
        assertEquals(ProbabilisticMode.PESSIMISTIC, defaults.probabilisticMode());
    }

    @Test
    void canonicalTranspositionKeyIncludesWave2CFieldsAndIgnoresOverrideInsertionOrder() {
        BattleContext context = buildContext(
                List.of(makeMember(0, "M0", 100001, List.of()),
                        makeMember(1, "M1", 100002, List.of()),
                        makeMember(2, "M2", 100003, List.of())),
                EnemySetup.dummy(10_000, 100_000));
        BattleRuntimeState base = new BattleSimulator().initialState(context);
        String baseKey = DecisionGenerator.canonicalTranspositionKey(base);

        MutableBattleState ogre = base.toMutable();
        ogre.setOgreMode(0, true);
        assertNotEquals(baseKey, DecisionGenerator.canonicalTranspositionKey(ogre.freeze()));

        MutableBattleState recoil = base.toMutable();
        recoil.setOgreRecoil(1, true);
        assertNotEquals(baseKey, DecisionGenerator.canonicalTranspositionKey(recoil.freeze()));

        MutableBattleState available = base.toMutable();
        available.setAllOutAttackAvailable(true);
        assertNotEquals(baseKey, DecisionGenerator.canonicalTranspositionKey(available.freeze()));

        MutableBattleState used = base.toMutable();
        used.setAllOutAttackUsed(true);
        assertNotEquals(baseKey, DecisionGenerator.canonicalTranspositionKey(used.freeze()));

        MutableBattleState countdown = base.toMutable();
        countdown.setEnemyCountdownTurn(0, 3);
        assertNotEquals(baseKey, DecisionGenerator.canonicalTranspositionKey(countdown.freeze()));

        MutableBattleState singleOverride = base.toMutable();
        singleOverride.setSkillFormOverride(0, 9001, 8001);
        assertNotEquals(baseKey, DecisionGenerator.canonicalTranspositionKey(singleOverride.freeze()));

        MutableBattleState orderA = base.toMutable();
        orderA.setSkillFormOverride(0, 9001, 8001);
        orderA.setSkillFormOverride(1, 9002, 8002);
        MutableBattleState orderB = base.toMutable();
        orderB.setSkillFormOverride(1, 9002, 8002);
        orderB.setSkillFormOverride(0, 9001, 8001);
        assertEquals(
                DecisionGenerator.canonicalTranspositionKey(orderA.freeze()),
                DecisionGenerator.canonicalTranspositionKey(orderB.freeze()),
                "技能形态覆盖插入顺序不同但内容相同时转置键必须一致");

        MutableBattleState differentValue = base.toMutable();
        differentValue.setSkillFormOverride(0, 9001, 8999);
        differentValue.setSkillFormOverride(1, 9002, 8002);
        assertNotEquals(
                DecisionGenerator.canonicalTranspositionKey(orderA.freeze()),
                DecisionGenerator.canonicalTranspositionKey(differentValue.freeze()),
                "技能形态覆盖目标技能不同必须产生不同转置键");
    }

    @Test
    void ogreModeFreeAndPinnedCandidatesAndLowSpSkillAllowance() {
        CompiledSkill lowCostSkill = simpleAttackSkill(950101, "低耗斩", 3);
        CompiledSkill burstSkill = simpleAttackSkill(950102, "高耗爆发", 14);
        List<PartyMember> party = List.of(
                makeMember(0, "STezuka", STEZUKA03_STYLE_ID, List.of(lowCostSkill, burstSkill)),
                makeMember(1, "M1", 100002, List.of(simpleAttackSkill(950103, "普攻技", 0))));
        BattleContext context = buildContext(party, EnemySetup.dummy(10_000, 1_000_000));
        BattleSimulator simulator = new BattleSimulator();
        SolveOptions options = new SolveOptions(
                3, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(), false, 16, 2000L, 3, 40, 1.0,
                IncomingDamageMode.AVERAGE, false, ProbabilisticMode.PESSIMISTIC);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);

        MutableBattleState mutable = simulator.initialState(context).toMutable();
        mutable.setSp(0, 3);
        BattleRuntimeState state = mutable.freeze();
        assertTrue(DecisionGenerator.isSpInfeasibleForBurst(context, recipe, options, state, 0, lowCostSkill),
                "前置条件：未处于鬼神状态时低耗非爆发技能应被爆发 SP 预留规则拦截");

        List<TurnDecision> freeDecisions = DecisionGenerator.generate(
                simulator, context, options, recipe, state, 200);
        assertTrue(freeDecisions.stream().anyMatch(d -> d.roleAbilityActivations().equals(List.of(0))),
                "自由模式下未处于鬼神/反噬的成员应生成鬼神激活候选");
        assertTrue(freeDecisions.stream().anyMatch(d -> d.roleAbilityActivations().isEmpty()),
                "自由模式应保留不激活角色能力的候选");
        assertTrue(freeDecisions.stream().anyMatch(d -> d.roleAbilityActivations().equals(List.of(0))
                        && d.actions().stream().anyMatch(a -> a.memberIndex() == 0 && a.skillId() == 950101)),
                "激活鬼神后的 postSwapState 应豁免爆发 SP 预留限制并生成低耗技能决策");
        assertFalse(freeDecisions.stream().anyMatch(d -> d.roleAbilityActivations().isEmpty()
                        && d.actions().stream().anyMatch(a -> a.memberIndex() == 0 && a.skillId() == 950101)),
                "未激活鬼神的候选仍应受爆发 SP 预留限制过滤低耗技能");

        MutableBattleState alreadyOgre = state.toMutable();
        alreadyOgre.setOgreMode(0, true);
        assertFalse(DecisionGenerator.generate(
                        simulator, context, options, recipe, alreadyOgre.freeze(), 200).stream()
                        .flatMap(d -> d.roleAbilityActivations().stream()).anyMatch(i -> i == 0),
                "已处于鬼神状态的成员不应再出现在自由激活候选中");

        MutableBattleState inRecoil = state.toMutable();
        inRecoil.setOgreRecoil(0, true);
        assertFalse(DecisionGenerator.generate(
                        simulator, context, options, recipe, inRecoil.freeze(), 200).stream()
                        .flatMap(d -> d.roleAbilityActivations().stream()).anyMatch(i -> i == 0),
                "处于鬼神反噬状态的成员不应出现在自由激活候选中");

        PinnedTurn validPin = new PinnedTurn(
                1, null, null, null, List.of(new PinnedAction(0, 950101, 0)), List.of(0));
        List<TurnDecision> pinnedDecisions = DecisionGenerator.generate(
                simulator, context, withPin(options, validPin), recipe, state, 50);
        assertFalse(pinnedDecisions.isEmpty());
        assertTrue(pinnedDecisions.stream().allMatch(d -> d.roleAbilityActivations().equals(List.of(0))));

        assertThrows(IllegalArgumentException.class, () -> DecisionGenerator.generate(
                simulator, context, withPin(options, pinWithActivation(0)), recipe, alreadyOgre.freeze(), 10));
        assertThrows(IllegalArgumentException.class, () -> DecisionGenerator.generate(
                simulator, context, withPin(options, pinWithActivation(0)), recipe, inRecoil.freeze(), 10));
        assertThrows(IllegalArgumentException.class, () -> DecisionGenerator.generate(
                simulator, context, withPin(options, pinWithActivation(5)), recipe, state, 10));
        assertThrows(IllegalArgumentException.class, () -> DecisionGenerator.generate(
                simulator, context, withPin(options, pinWithActivation(1)), recipe, state, 10));
    }

    @Test
    void allOutAttackCandidatesDeduplicateMultipleMembersAndRespectAvailability() {
        List<PartyMember> p5rParty = List.of(
                makeMember(0, "EmaB", EMAB03_STYLE_ID, List.of(simpleAttackSkill(951001, "斩A", 0))),
                makeMember(1, "EmaC", EMAC03_STYLE_ID, List.of(simpleAttackSkill(951002, "斩B", 0))),
                makeMember(2, "EmaD", EMAD03_STYLE_ID, List.of(simpleAttackSkill(951003, "斩C", 0))));
        BattleContext p5rContext = buildContext(p5rParty, EnemySetup.dummy(10_000, 1_000_000));
        BattleSimulator simulator = new BattleSimulator();
        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 5);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(p5rContext, options);

        BattleRuntimeState unavailable = simulator.initialState(p5rContext);
        assertTrue(DecisionGenerator.generate(simulator, p5rContext, options, recipe, unavailable, 200)
                .stream().allMatch(d -> d.roleAbilityActivations().isEmpty()),
                "总攻击不可用时自由模式不应生成激活候选");

        MutableBattleState availMutable = unavailable.toMutable();
        availMutable.setAllOutAttackAvailable(true);
        BattleRuntimeState available = availMutable.freeze();
        Set<List<Integer>> activationSets = DecisionGenerator.generate(
                        simulator, p5rContext, options, recipe, available, 200).stream()
                .map(TurnDecision::roleAbilityActivations)
                .collect(Collectors.toSet());
        assertTrue(activationSets.contains(List.of(0)), "存在多个 P5R 成员时仅首个可用成员进入激活候选");
        assertTrue(activationSets.contains(List.of()));
        assertTrue(activationSets.stream().allMatch(a -> a.isEmpty() || a.equals(List.of(0))),
                "自由模式 P5R 总攻击激活候选不得重复包含多个成员，实际=" + activationSets);

        availMutable.setAllOutAttackUsed(true);
        assertTrue(DecisionGenerator.generate(
                        simulator, p5rContext, options, recipe, availMutable.freeze(), 200)
                        .stream().allMatch(d -> d.roleAbilityActivations().isEmpty()),
                "总攻击已使用过后自由模式不应再生成激活候选");

        PinnedTurn pinned = new PinnedTurn(
                1, null, null, null, List.of(new PinnedAction(1, 951002, 0)), List.of(1));
        availMutable.setAllOutAttackUsed(false);
        List<TurnDecision> pinnedDecisions = DecisionGenerator.generate(
                simulator, p5rContext, withPin(options, pinned), recipe, availMutable.freeze(), 20);
        assertFalse(pinnedDecisions.isEmpty());
        assertTrue(pinnedDecisions.stream().allMatch(d -> d.roleAbilityActivations().equals(List.of(1))));

        assertThrows(IllegalArgumentException.class, () -> DecisionGenerator.generate(
                simulator, p5rContext, withPin(options, pinned), recipe, unavailable, 10));
        availMutable.setAllOutAttackUsed(true);
        assertThrows(IllegalArgumentException.class, () -> DecisionGenerator.generate(
                simulator, p5rContext, withPin(options, pinned), recipe, availMutable.freeze(), 10));

        // 多个不同类角色能力同时满足条件时，自由模式应给出全集、各单成员与空集的有界去重候选。
        List<PartyMember> mixedParty = List.of(
                makeMember(0, "Tsuki", MTSUKISHIRO08_STYLE_ID, List.of(simpleAttackSkill(952001, "月斩", 0))),
                makeMember(1, "Tezuka", STEZUKA03_STYLE_ID, List.of(simpleAttackSkill(952002, "鬼斩", 0))),
                makeMember(2, "Ema", EMAB03_STYLE_ID, List.of(simpleAttackSkill(952003, "P5斩", 0))));
        BattleContext mixedContext = buildContext(mixedParty, EnemySetup.dummy(10_000, 1_000_000));
        Stage1RecipeAnalyzer.RecipeProfile mixedRecipe = Stage1RecipeAnalyzer.analyze(mixedContext, options);
        MutableBattleState mixedMutable = simulator.initialState(mixedContext).toMutable();
        mixedMutable.setToken(0, 10);
        mixedMutable.setAllOutAttackAvailable(true);
        Set<List<Integer>> mixedActivations = DecisionGenerator.generate(
                        simulator, mixedContext, options, mixedRecipe, mixedMutable.freeze(), 500).stream()
                .map(TurnDecision::roleAbilityActivations)
                .collect(Collectors.toSet());
        Set<List<Integer>> expected = Set.of(
                List.of(0, 1, 2), List.of(0), List.of(1), List.of(2), List.of());
        assertEquals(expected, mixedActivations,
                "多个可激活能力并存时自由模式候选应为全集、单成员与空集且不重复");
    }

    @Test
    void beamSearchForwardsProbabilisticModeAndCompletesSmokeSolve() {
        List<ProbabilisticMode> observedModes = new CopyOnWriteArrayList<>();
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier effectApplier = new DefaultEffectApplier(statusEngine);
        DefaultActionResolver actionResolver = new DefaultActionResolver(statusEngine, effectApplier);
        DefaultTurnFlow delegateTurnFlow = new DefaultTurnFlow(statusEngine, actionResolver, effectApplier);
        TurnFlow recordingTurnFlow = (ctx, state, decision) -> {
            observedModes.add(ctx.probabilisticMode());
            TurnResult raw = delegateTurnFlow.step(ctx, state, decision);
            return raw;
        };
        BattleSimulator recordingSim = new BattleSimulator(
                statusEngine, effectApplier, actionResolver, recordingTurnFlow);
        BattleContext context = buildContext(
                List.of(makeMember(0, "M0", 100001, List.of(simpleAttackSkill(953001, "测试斩", 0)))),
                EnemySetup.dummy(10_000, 100_000));

        ForkJoinPool pool = new ForkJoinPool(2);
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver(recordingSim, pool)) {
            SolveOptions optimistic = new SolveOptions(
                    2, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                    List.of(), true, 8, 2000L, 2, 40, 1.0,
                    IncomingDamageMode.AVERAGE, false, ProbabilisticMode.OPTIMISTIC);
            SolveResult optimisticResult = solver.solve(new SolveRequest(context, optimistic, null, null));
            assertFalse(optimisticResult.cancelled());
            assertFalse(observedModes.isEmpty());
            assertTrue(observedModes.stream().allMatch(mode -> mode == ProbabilisticMode.OPTIMISTIC),
                    "搜索子步应统一使用 SolveOptions 指定的 OPTIMISTIC 口径");

            observedModes.clear();
            SolveOptions pessimistic = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 2);
            SolveResult pessimisticResult = solver.solve(new SolveRequest(context, pessimistic, null, null));
            assertFalse(pessimisticResult.cancelled());
            assertFalse(observedModes.isEmpty());
            assertTrue(observedModes.stream().allMatch(mode -> mode == ProbabilisticMode.PESSIMISTIC));
        } finally {
            pool.shutdown();
        }
    }

    private static SolveOptions withPin(SolveOptions base, PinnedTurn pin) {
        return new SolveOptions(
                base.targetTurns(), base.exactTurnCount(), base.objective(), base.mainDpsMemberIndex(),
                List.of(pin), base.survivalCheckEnabled(), base.beamWidth(), base.timeBudgetMillis(),
                base.topK(), base.scoreDifficulty(), base.scoreModifier(),
                base.incomingDamageMode(), base.noBreakCheckEnabled(), base.probabilisticMode());
    }

    private static PinnedTurn pinWithActivation(int memberIndex) {
        return new PinnedTurn(1, null, null, null, List.of(), List.of(memberIndex));
    }

    private static BattleContext buildContext(List<PartyMember> party, EnemySetup enemy) {
        return new BattleContext(
                BattleMode.NORMAL,
                defaultConfig(),
                party,
                enemy,
                List.of(),
                StatusCatalog.empty(),
                10,
                Map.of(),
                SynchroConfig.NONE,
                IncomingDamageMode.AVERAGE);
    }

    private static BattleConfigIr defaultConfig() {
        return new BattleConfigIr(
                1, 2, 20, 10, 10, 2.5,
                List.of(1.1, 1.2, 1.3),
                List.of(1.5, 2.5, 3.0, 3.5, 4.0),
                List.of(5, 12, 20),
                List.of(5, 12, 20, 20, 20),
                List.of(1, 2, 3),
                List.of(1, 2, 3, 3, 3),
                Map.of("big", 0.25, "small", 0.06, "medium", 0.12, "super_big", 0.5),
                0.015, 0.5, 50.0, 1e9, 2e9, 0.7, 1e7, 4.434e8, 0.02046);
    }

    private static PartyMember makeMember(
            int index, String label, int styleId, List<CompiledSkill> skills) {
        List<SkillLoadout> loadouts = skills.stream()
                .map(skill -> new SkillLoadout(skill, 10, -1))
                .toList();
        return new PartyMember(
                index, label, styleId, "Attacker", "Light", "Slash",
                new MemberStats(300, 300, 300, 300, 300, 300, 3000, 1000),
                loadouts, List.of(), new EquipmentConfig(false, false, false, 0),
                0, 0, "", List.of("Light"));
    }

    private static CompiledSkill simpleAttackSkill(int id, String name, int spCost) {
        TargetType targetType = TargetType.SINGLE;
        CompiledSkillPart attackPart = new CompiledSkillPart(
                "attack-" + id,
                new EffectPrimitive.SkillAttack("SkillAttack", AttackVariant.STANDARD),
                targetType,
                "Slash",
                List.of("Slash"),
                List.of(1.0),
                List.of(),
                List.of(),
                0,
                0,
                new PartMultipliers(1.0, 1.0, 1.0),
                new StatWeights(1, 0, 1, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        return new CompiledSkill(
                id,
                "skill-" + id,
                new LocalizedText(name, name, name),
                new LocalizedText("", "", ""),
                1,
                targetType,
                ConsumeType.SP,
                spCost,
                10,
                0,
                false,
                false,
                List.of(),
                null,
                "",
                "",
                "",
                List.of(),
                List.of(),
                List.of(attackPart),
                List.of());
    }
}
