package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.SynchroConfig;
import com.hbr.planner.simulator.TurnDecision;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * P3 求解器机制测试：后排 4+ 行动、固定行动扩展字段、神威角色能力与沉浸模式选属性。
 */
class SolverP3MechanicsTest {

    private static final int MTSUKISHIRO08_STYLE_ID = 1004208;
    private static final int FORCE_ONE_DAMAGE_STATUS_ID = 244000209;

    @Test
    void backlineSynchroMemberGeneratesFourActorTurnAndAcceptsPinnedFourActionsWithoutSwap() {
        CompiledSkill attack = simpleAttackSkill(910001, "测试斩击", 0, List.of("Slash"), TargetType.SINGLE);
        List<PartyMember> party = List.of(
                makeMember(0, "M0", 100001, "30G", "Light", "Slash", List.of(attack)),
                makeMember(1, "M1", 100002, "30G", "Light", "Slash", List.of(attack)),
                makeMember(2, "M2", 100003, "30G", "Light", "Slash", List.of(attack)),
                makeMember(3, "M3", 100004, "30G", "Light", "Slash", List.of(attack)));
        BattleContext context = buildContext(
                party,
                EnemySetup.dummy(10_000, 1_000_000),
                StatusCatalog.empty(),
                new SynchroConfig("30G", SynchroConfig.MAX_GAUGE));
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        st.setSynchroGauge(SynchroConfig.MAX_GAUGE);
        st.setSynchroBacklineActionUnlocked(true);
        BattleRuntimeState state = st.freeze();

        SolveOptions freeOptions = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 5);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, freeOptions);
        List<TurnDecision> generated = DecisionGenerator.generate(
                simulator, context, freeOptions, recipe, state, 20);

        assertTrue(generated.stream().anyMatch(d -> d.actions().size() == 4
                        && d.actions().stream().anyMatch(a -> a.memberIndex() == 3)),
                "满同步解锁后排行动时应生成包含后排成员的 4 人行动决策: " + generated);

        PinnedTurn pinned = new PinnedTurn(
                1,
                0,
                0,
                null,
                List.of(
                        new PinnedAction(0, 910001, -1),
                        new PinnedAction(1, 910001, -1),
                        new PinnedAction(2, 910001, -1),
                        new PinnedAction(3, 910001, -1)),
                List.of());
        SolveOptions pinnedOptions = new SolveOptions(
                5, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(pinned), false, 16, 2000L, 3, 40, 1.0);
        List<TurnDecision> pinnedDecisions = DecisionGenerator.generate(
                simulator, context, pinnedOptions, recipe, state, 10);

        assertEquals(1, pinnedDecisions.size(), "固定 4 人行动应生成唯一合法决策");
        TurnDecision decision = pinnedDecisions.getFirst();
        assertTrue(decision.swaps().isEmpty(), "满同步解锁后排行动时不应对后排成员换位");
        assertEquals(4, decision.actions().size(), "固定决策应包含全部 4 个行动");
    }

    @Test
    void pinnedActionPreservesTargetIndexSelectedElementAndDamageLimiter() {
        CompiledSkill reinforced = reinforcedModeSkill(920001, "沉浸测试", List.of("Thunder", "Light", "Dark"));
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
                makeMember(0, "M0", 100001, "", "Light", "Slash", List.of(reinforced)),
                makeMember(1, "M1", 100002, "", "Light", "Slash", List.of()));
        BattleContext context = buildContext(
                party,
                EnemySetup.dummy(10_000, 1_000_000),
                StatusCatalog.from(List.of(forceOne)),
                SynchroConfig.NONE);
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        st.addStatus(FORCE_ONE_DAMAGE_STATUS_ID, 1.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END);
        BattleRuntimeState state = st.freeze();

        PinnedAction pinnedAction = new PinnedAction(0, 920001, -2, " Light ", true);
        assertEquals("Light", pinnedAction.selectedElement(), "selectedElement 应去除首尾空白");
        assertEquals(-2, pinnedAction.targetIndex());
        assertTrue(pinnedAction.damageLimiterOn());

        PinnedTurn pin = new PinnedTurn(1, 0, 0, null, List.of(pinnedAction), List.of());
        SolveOptions options = new SolveOptions(
                5, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(pin), false, 16, 2000L, 3, 40, 1.0);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, state, 10);

        assertEquals(1, decisions.size());
        ActionChoice actual = decisions.getFirst().actions().getFirst();
        assertEquals(0, actual.memberIndex());
        assertEquals(920001, actual.skillId());
        assertEquals(-2, actual.targetIndex());
        assertEquals("Light", actual.selectedElement());
        assertTrue(actual.damageLimiterOn());

        // 校验非法参数
        assertThrows(IllegalArgumentException.class, () -> new PinnedAction(0, 920001, -4));
        assertThrows(IllegalArgumentException.class,
                () -> new PinnedTurn(1, 0, 0, null, List.of(), List.of(0, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> new PinnedTurn(1, 0, 0, null, List.of(), List.of(-1)));
    }

    @Test
    void divineMightRoleAbilityEnablesZeroSpAttackAndSupportsPinnedActivations() {
        CompiledSkill attack = simpleAttackSkill(930001, "神威斩击", 12, List.of("Slash"), TargetType.SINGLE);
        List<PartyMember> party = List.of(
                makeMember(0, "MTsukishiro", MTSUKISHIRO08_STYLE_ID, "", "Light", "Slash", List.of(attack)),
                makeMember(1, "M1", 100002, "", "Light", "Slash", List.of()));
        BattleContext context = buildContext(
                party,
                EnemySetup.dummy(10_000, 1_000_000),
                StatusCatalog.empty(),
                SynchroConfig.NONE);
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        st.setSp(0, 0);
        st.setToken(0, 10);
        BattleRuntimeState state = st.freeze();

        SolveOptions freeOptions = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 5);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, freeOptions);
        List<TurnDecision> generated = DecisionGenerator.generate(
                simulator, context, freeOptions, recipe, state, 20);

        assertTrue(generated.stream().anyMatch(d -> d.roleAbilityActivations().equals(List.of(0))
                        && d.actions().stream().anyMatch(a -> a.memberIndex() == 0 && a.skillId() == 930001)),
                "Token 达到 10 时应生成激活神威并在 0 SP 下释放攻击技能的决策: " + generated);

        PinnedTurn pinned = new PinnedTurn(
                1,
                0,
                0,
                null,
                List.of(new PinnedAction(0, 930001, -1)),
                List.of(0));
        SolveOptions pinnedOptions = new SolveOptions(
                5, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(pinned), false, 16, 2000L, 3, 40, 1.0);
        List<TurnDecision> pinnedDecisions = DecisionGenerator.generate(
                simulator, context, pinnedOptions, recipe, state, 10);

        assertEquals(1, pinnedDecisions.size());
        assertEquals(List.of(0), pinnedDecisions.getFirst().roleAbilityActivations());
        assertEquals(930001, pinnedDecisions.getFirst().actions().getFirst().skillId());
    }

    @Test
    void reinforcedModeSelectsHighestWeaknessBonusElement() {
        CompiledSkill reinforced = reinforcedModeSkill(940001, "属性沉浸", List.of("Thunder", "Light", "Dark"));
        EnemyResistancesIr lightWeak = EnemyResistancesIr.fromRaw(
                Map.of("Thunder", 0, "Light", -100, "Dark", 50),
                Map.of(),
                false,
                List.of());
        EnemySetup enemy = new EnemySetup(
                "light-weak-boss",
                100,
                1.0,
                100,
                100,
                0.0,
                lightWeak,
                List.of(new EnemyBarIr("dp", 10_000, "dp", false)),
                List.of(new EnemyBarIr("hp", 1_000_000, "hp", false)),
                null,
                1.0,
                3.0,
                1,
                0);
        List<PartyMember> party = List.of(
                makeMember(0, "M0", 100001, "", "Light", "Slash", List.of(reinforced)),
                makeMember(1, "M1", 100002, "", "Light", "Slash", List.of()));
        BattleContext context = buildContext(party, enemy, StatusCatalog.empty(), SynchroConfig.NONE);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState state = simulator.initialState(context);

        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 5);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, state, 20);

        assertTrue(decisions.stream()
                        .flatMap(d -> d.actions().stream())
                        .anyMatch(a -> a.skillId() == 940001 && "Light".equals(a.selectedElement())),
                "沉浸模式面对光弱敌方时应选择 Light 属性: " + decisions);
    }

    @Test
    void heuristicScorerDistinguishesPostBreakProgressGaugesMoraleAndNewStatusWeights() {
        SpecialStatusIr ampIr = new SpecialStatusIr(
                950001, 950001, "SpecialStatus.GiveAttackBuffUp", "GiveAttackBuffUp", "Buff", "Special",
                "GiveAttackBuffUp", false, false, false, false, false, false);
        SpecialStatusIr disasterIr = new SpecialStatusIr(
                950002, 950002, "SpecialStatus.Disaster", "Disaster", "Debuff", "Special",
                "Disaster", false, false, false, false, false, false);
        List<PartyMember> party = List.of(
                makeMember(0, "M0", 100001, "31A", "Fire", "Slash", List.of()),
                makeMember(1, "M1", 100002, "31A", "Fire", "Slash", List.of()));
        BattleContext context = buildContext(
                party,
                EnemySetup.dummy(10_000, 1_000_000),
                StatusCatalog.from(List.of(ampIr, disasterIr)),
                new SynchroConfig("31A", 0.0));
        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_TOTAL_DAMAGE, 5);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        BattleSimulator simulator = new BattleSimulator();

        MutableBattleState lowBreak = simulator.initialState(context).toMutable();
        lowBreak.setBroken(true);
        lowBreak.setEnemyBreakRate(0, 2.0);
        MutableBattleState highBreak = simulator.initialState(context).toMutable();
        highBreak.setBroken(true);
        highBreak.setEnemyBreakRate(0, 9.0);
        assertTrue(HeuristicScorer.scoreIntermediate(context, options, recipe, highBreak.freeze())
                        > HeuristicScorer.scoreIntermediate(context, options, recipe, lowBreak.freeze()),
                "破盾后破坏率 9.0 的评分应高于 2.0");

        MutableBattleState gaugeAndMorale = simulator.initialState(context).toMutable();
        gaugeAndMorale.setSynchroGauge(800.0);
        gaugeAndMorale.setMorale(0, 10);
        gaugeAndMorale.addStatus(950001, 0.3, 2, 0, 0, false, EffectExitCond.COUNT);
        gaugeAndMorale.addStatus(950002, 1.0, 2, 0, BattleRuntimeState.ENEMY_TARGET_INDEX, false, EffectExitCond.COUNT);
        assertTrue(HeuristicScorer.scoreIntermediate(context, options, recipe, gaugeAndMorale.freeze())
                        > HeuristicScorer.scoreIntermediate(context, options, recipe, simulator.initialState(context)),
                "同步率/士气/加深/灾厄应提高中间态评分");
    }

    private static PartyMember makeMember(
            int index,
            String label,
            int styleId,
            String team,
            String element,
            String weaponType,
            List<CompiledSkill> skills) {
        MemberStats stats = new MemberStats(500, 500, 400, 400, 400, 400, 10_000, 10_000);
        EquipmentConfig equipment = new EquipmentConfig(false, false, false, 0);
        List<SkillLoadout> loadouts = skills.stream()
                .map(skill -> new SkillLoadout(skill, 10, -1))
                .toList();
        return new PartyMember(
                index,
                label,
                styleId,
                "Attacker",
                element,
                weaponType,
                stats,
                loadouts,
                List.of(),
                equipment,
                4,
                0,
                team,
                List.of(element));
    }

    private static CompiledSkill simpleAttackSkill(
            int id,
            String name,
            int spCost,
            List<String> elements,
            TargetType targetType) {
        CompiledSkillPart attackPart = new CompiledSkillPart(
                "attack-" + id,
                new EffectPrimitive.SkillAttack("SkillAttack", AttackVariant.STANDARD),
                targetType,
                "Slash",
                elements,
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

    private static CompiledSkill reinforcedModeSkill(int id, String name, List<String> elements) {
        CompiledSkillPart gaugePart = new CompiledSkillPart(
                "reinforced-" + id,
                new EffectPrimitive.ResourceGaugeBuff("ResourceGaugeBuff", "ReinforcedMode"),
                TargetType.SELF,
                "",
                elements,
                List.of(),
                List.of(),
                List.of(),
                0,
                0,
                new PartMultipliers(1.0, 1.0, 1.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.PLAYER_TURN_END, List.of(2)));
        return new CompiledSkill(
                id,
                "skill-" + id,
                new LocalizedText(name, name, name),
                new LocalizedText("", "", ""),
                0,
                TargetType.SELF,
                ConsumeType.SP,
                0,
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
                List.of(gaugePart),
                List.of(),
                List.of());
    }

    private static BattleContext buildContext(
            List<PartyMember> party,
            EnemySetup enemy,
            StatusCatalog statusCatalog,
            SynchroConfig synchro) {
        BattleConfigIr config = new BattleConfigIr(
                1,
                2,
                20,
                10,
                10,
                2.5,
                List.of(1.1, 1.2, 1.3),
                List.of(1.5, 2.5, 3.0, 3.5, 4.0),
                List.of(5, 12, 20),
                List.of(5, 12, 20, 20, 20),
                List.of(1, 2, 3),
                List.of(1, 2, 3, 3, 3),
                Map.of("big", 0.25, "small", 0.06, "medium", 0.12, "super_big", 0.5),
                0.015,
                0.5,
                50.0,
                1e9,
                2e9,
                0.7,
                1e7,
                4.434e8,
                0.02046);
        return new BattleContext(
                BattleMode.EX,
                config,
                party,
                enemy,
                List.of(),
                statusCatalog,
                10,
                Map.of(),
                synchro);
    }
}
