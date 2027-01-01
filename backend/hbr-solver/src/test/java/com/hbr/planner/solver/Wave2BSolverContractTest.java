package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.PartMultipliers;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ForkJoinPool;
import org.junit.jupiter.api.Test;

/**
 * Wave 2B 求解器契约测试：受击伤害口径、零破盾校验、多敌目标选择、受控伤害值限制、4-6 人组合裁剪与转置键。
 */
class Wave2BSolverContractTest {

    private static final int FORCE_ONE_DAMAGE_STATUS_ID = 244000209;

    @Test
    void solveOptionsLegacyConstructorAndNullNormalization() {
        SolveOptions legacy = new SolveOptions(
                5, true, OptimizationObjective.MAX_SCORE, null,
                List.of(), true, 16, 1000L, 3, 40, 1.0);
        assertEquals(IncomingDamageMode.AVERAGE, legacy.incomingDamageMode());
        assertFalse(legacy.noBreakCheckEnabled());

        SolveOptions normalized = new SolveOptions(
                5, true, OptimizationObjective.MAX_SCORE, null,
                List.of(), true, 16, 1000L, 3, 40, 1.0, null, true);
        assertEquals(IncomingDamageMode.AVERAGE, normalized.incomingDamageMode());
        assertTrue(normalized.noBreakCheckEnabled());

        SolveOptions defaults = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 4);
        assertEquals(IncomingDamageMode.AVERAGE, defaults.incomingDamageMode());
        assertFalse(defaults.noBreakCheckEnabled());
    }

    @Test
    void survivalCheckEnforcesNoBreakConstraintWhenEnabled() {
        BattleContext context = buildContext(
                List.of(makeMember(0, "M0", 100001, "31A", List.of())),
                EnemySetup.dummy(10_000, 100_000),
                StatusCatalog.empty(),
                SynchroConfig.NONE);
        BattleRuntimeState initial = new BattleSimulator().initialState(context);

        MutableBattleState brokenDp = initial.toMutable();
        brokenDp.setDp(0, 0.0);
        brokenDp.setHp(0, 500.0);
        BattleRuntimeState brokenDpState = brokenDp.freeze();

        assertFalse(DecisionGenerator.isSurvivalViolated(brokenDpState), "旧单参重载应允许破盾但 HP 仍存活");
        assertFalse(DecisionGenerator.isSurvivalViolated(brokenDpState, false));
        assertTrue(DecisionGenerator.isSurvivalViolated(brokenDpState, true), "开启零破盾校验后 DP=0 应判违规");

        MutableBattleState ko = initial.toMutable();
        ko.setDp(0, 0.0);
        ko.setHp(0, 0.0);
        BattleRuntimeState koState = ko.freeze();
        assertTrue(DecisionGenerator.isSurvivalViolated(koState, false));
        assertTrue(DecisionGenerator.isSurvivalViolated(koState, true));
    }

    @Test
    void canonicalTranspositionKeyIncludesEnemyBreakDownTurnsAndChargeSteps() {
        BattleContext context = buildContext(
                List.of(makeMember(0, "M0", 100001, "31A", List.of())),
                EnemySetup.dummy(10_000, 100_000),
                StatusCatalog.empty(),
                SynchroConfig.NONE);
        BattleRuntimeState base = new BattleSimulator().initialState(context);
        String baseKey = DecisionGenerator.canonicalTranspositionKey(base);

        MutableBattleState downChanged = base.toMutable();
        downChanged.setEnemyBreakDownTurn(0, 2);
        assertNotEquals(baseKey, DecisionGenerator.canonicalTranspositionKey(downChanged.freeze()),
                "破盾倒地剩余回合变化必须产生不同的转置键");

        MutableBattleState chargeChanged = base.toMutable();
        chargeChanged.setEnemyChargeStep(0, 1);
        assertNotEquals(baseKey, DecisionGenerator.canonicalTranspositionKey(chargeChanged.freeze()),
                "敌方蓄力段数变化必须产生不同的转置键");
    }

    @Test
    void decisionGeneratorIncludesAliveSummonTargetsForSingleTargetEnemySkill() {
        CompiledSkill singleStrike = simpleAttackSkill(950001, "单体斩", 4, TargetType.SINGLE);
        List<PartyMember> party = List.of(
                makeMember(0, "M0", 100001, "31A", List.of(singleStrike)),
                makeMember(1, "M1", 100002, "31A", List.of()),
                makeMember(2, "M2", 100003, "31A", List.of()));
        EnemySetup summon = EnemySetup.dummy(5_000, 20_000);
        BattleContext context = new BattleContext(
                BattleMode.NORMAL,
                defaultConfig(),
                party,
                EnemySetup.dummy(10_000, 100_000),
                List.of(),
                StatusCatalog.empty(),
                10,
                Map.of("SummonA", summon),
                SynchroConfig.NONE,
                IncomingDamageMode.AVERAGE);
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        int summonedSlot = st.summonEnemy(summon);
        assertEquals(1, summonedSlot);
        BattleRuntimeState state = st.freeze();

        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 4);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, state, 20);

        boolean targetsSummon = decisions.stream()
                .flatMap(decision -> decision.actions().stream())
                .anyMatch(action -> action.skillId() == 950001
                        && action.targetIndex() == BattleRuntimeState.targetIndexForEnemySlot(1));
        assertTrue(targetsSummon, "场上存在存活召唤物时，单体敌方技能应生成指向召唤物槽位的候选决策");
    }

    @Test
    void decisionGeneratorIncludesControlledDamageLimiterCandidateOnlyWhenStatusActive() {
        CompiledSkill attack = simpleAttackSkill(950002, "连击斩", 4, TargetType.SINGLE);
        SpecialStatusIr forceOne = new SpecialStatusIr(
                FORCE_ONE_DAMAGE_STATUS_ID,
                209,
                "SpecialStatus.ForceOneDamageByHit",
                "ForceOneDamageByHit",
                "Positive",
                "Special",
                "",
                false,
                false,
                false,
                false,
                false,
                true);
        List<PartyMember> party = List.of(
                makeMember(0, "M0", 100001, "31A", List.of(attack)),
                makeMember(1, "M1", 100002, "31A", List.of()));
        BattleContext context = buildContext(
                party,
                EnemySetup.dummy(10_000, 100_000),
                StatusCatalog.from(List.of(forceOne)),
                SynchroConfig.NONE);
        BattleSimulator simulator = new BattleSimulator();
        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 4);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);

        // 未持有 ForceOneDamageByHit 状态时不应生成 damageLimiterOn=true 候选。
        BattleRuntimeState withoutStatus = simulator.initialState(context);
        List<TurnDecision> withoutDecisions = DecisionGenerator.generate(
                simulator, context, options, recipe, withoutStatus, 20);
        assertFalse(withoutDecisions.stream()
                        .flatMap(decision -> decision.actions().stream())
                        .anyMatch(ActionChoice::damageLimiterOn),
                "未持有伤害值限制状态时不应生成 damageLimiterOn=true 候选");

        // 持有状态时应补充受控的 damageLimiterOn=true 候选。
        MutableBattleState withStatus = withoutStatus.toMutable();
        withStatus.addStatus(FORCE_ONE_DAMAGE_STATUS_ID, 1.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END);
        List<TurnDecision> withDecisions = DecisionGenerator.generate(
                simulator, context, options, recipe, withStatus.freeze(), 20);
        assertTrue(withDecisions.stream()
                        .flatMap(decision -> decision.actions().stream())
                        .anyMatch(action -> action.skillId() == 950002 && action.damageLimiterOn()),
                "持有 ForceOneDamageByHit 状态且技能为攻击技时应生成 damageLimiterOn=true 候选");

        // 仅队友（m1）持有状态时，m0 也应生成受控的 damageLimiterOn=true 候选。
        MutableBattleState teammateWithStatus = withoutStatus.toMutable();
        teammateWithStatus.addStatus(FORCE_ONE_DAMAGE_STATUS_ID, 1.0, 2, 1, 1, false, EffectExitCond.PLAYER_TURN_END);
        List<TurnDecision> teammateDecisions = DecisionGenerator.generate(
                simulator, context, options, recipe, teammateWithStatus.freeze(), 20);
        assertTrue(teammateDecisions.stream()
                        .flatMap(decision -> decision.actions().stream())
                        .anyMatch(action -> action.memberIndex() == 0
                                && action.skillId() == 950002
                                && action.damageLimiterOn()),
                "队友持有 ForceOneDamageByHit 状态时也应为 m0 生成 damageLimiterOn=true 候选");
    }

    @Test
    void synchroBacklineSixMemberGenerationStaysBoundedAndPrioritizesActors() {
        List<PartyMember> party = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            int baseId = 960000 + i * 10;
            party.add(makeMember(i, "M" + i, 100000 + i, "31A", List.of(
                    simpleAttackSkill(baseId + 1, "技A" + i, 4, TargetType.SINGLE),
                    simpleAttackSkill(baseId + 2, "技B" + i, 5, TargetType.SINGLE),
                    simpleAttackSkill(baseId + 3, "技C" + i, 6, TargetType.SINGLE))));
        }
        BattleContext context = buildContext(
                party,
                EnemySetup.dummy(10_000, 100_000),
                StatusCatalog.empty(),
                new SynchroConfig("31A", SynchroConfig.MAX_GAUGE));
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        st.setSynchroBacklineActionUnlocked(true);
        BattleRuntimeState state = st.freeze();

        SolveOptions options = new SolveOptions(
                4, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(), true, 16, 2000L, 3, 40, 1.0, IncomingDamageMode.AVERAGE, false);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, state, 20);

        assertFalse(decisions.isEmpty());
        assertTrue(decisions.stream().anyMatch(d -> d.actions().size() >= 4),
                "后排解锁后应保留 4+ 人同回合行动候选");
        long noSwapCount = decisions.stream().filter(d -> d.swaps().isEmpty() && d.preOdLevel() == 0 && d.postOdLevel() == 0).count();
        assertTrue(noSwapCount <= 12, "单个换位桶的动作元组数量必须受 MAX_TUPLES_PER_SWAP=12 约束，实际=" + noSwapCount);
    }

    @Test
    void beamSearchForwardsIncomingDamageModeAndPrunesBrokenDpWhenNoBreakEnabled() {
        List<IncomingDamageMode> observedModes = new CopyOnWriteArrayList<>();
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier effectApplier = new DefaultEffectApplier(statusEngine);
        DefaultActionResolver actionResolver = new DefaultActionResolver(statusEngine, effectApplier);
        DefaultTurnFlow delegateTurnFlow = new DefaultTurnFlow(statusEngine, actionResolver, effectApplier);
        TurnFlow recordingTurnFlow = (ctx, state, decision) -> {
            observedModes.add(ctx.incomingDamageMode());
            TurnResult raw = delegateTurnFlow.step(ctx, state, decision);
            // 模拟我方 0 号成员破盾但 HP 仍存活，用于验证 noBreakCheckEnabled 剪枝效果。
            MutableBattleState mutated = raw.state().toMutable();
            mutated.setDp(0, 0.0);
            mutated.setHp(0, 500.0);
            return new TurnResult(mutated.freeze(), raw.log());
        };
        BattleSimulator recordingSim = new BattleSimulator(
                statusEngine, effectApplier, actionResolver, recordingTurnFlow);

        BattleContext context = buildContext(
                List.of(makeMember(0, "M0", 100001, "31A", List.of())),
                EnemySetup.dummy(10_000, 100_000),
                StatusCatalog.empty(),
                SynchroConfig.NONE,
                IncomingDamageMode.DISABLED);

        SolveOptions optionsNoBreak = new SolveOptions(
                2, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(), true, 8, 2000L, 2, 40, 1.0, IncomingDamageMode.MAX_ROLL, true);

        ForkJoinPool pool = new ForkJoinPool(2);
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver(recordingSim, pool)) {
            SolveResult result = solver.solve(new SolveRequest(context, optionsNoBreak, null, null));
            assertFalse(result.cancelled());
            assertFalse(observedModes.isEmpty());
            assertTrue(observedModes.stream().allMatch(mode -> mode == IncomingDamageMode.MAX_ROLL),
                    "搜索阶段应统一使用 SolveOptions.incomingDamageMode，实际=" + observedModes);
            // 由于所有子节点均触发 DP=0 且启用了 noBreakCheckEnabled，搜索不得推进到第 2 回合。
            assertTrue(result.evaluatedTurns() <= 1,
                    "开启 noBreakCheckEnabled 后 DP=0 的子节点应被剪枝，实际推进回合=" + result.evaluatedTurns());
        } finally {
            pool.shutdown();
        }
    }

    private static BattleContext buildContext(
            List<PartyMember> party,
            EnemySetup enemy,
            StatusCatalog statusCatalog,
            SynchroConfig synchro) {
        return buildContext(party, enemy, statusCatalog, synchro, IncomingDamageMode.AVERAGE);
    }

    private static BattleContext buildContext(
            List<PartyMember> party,
            EnemySetup enemy,
            StatusCatalog statusCatalog,
            SynchroConfig synchro,
            IncomingDamageMode incomingDamageMode) {
        return new BattleContext(
                BattleMode.NORMAL,
                defaultConfig(),
                party,
                enemy,
                List.of(),
                statusCatalog,
                10,
                Map.of(),
                synchro,
                incomingDamageMode);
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
            int index, String label, int styleId, String team, List<CompiledSkill> skills) {
        List<SkillLoadout> loadouts = skills.stream()
                .map(skill -> new SkillLoadout(skill, 10, -1))
                .toList();
        return new PartyMember(
                index, label, styleId, "Attacker", "Light", "Slash",
                new MemberStats(300, 300, 300, 300, 300, 300, 3000, 1000),
                loadouts, List.of(), new EquipmentConfig(false, false, false, 0),
                0, 10, team, List.of("Light"));
    }

    private static CompiledSkill simpleAttackSkill(
            int id, String name, int spCost, TargetType targetType) {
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
