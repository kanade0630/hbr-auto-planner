package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.EffectExitCond;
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
import com.hbr.planner.simulator.TurnDecision;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Wave 2 P2-1 tests: SkillFormControl branch awareness in Stage1RecipeAnalyzer and DecisionGenerator.
 */
class SkillFormControlSolverTest {

    @Test
    void stage1RecipeAnalyzerClassifiesSkillFormControlBranches() {
        BattleContext context = buildContextWithFormSkills();
        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_SCORE, 10);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);

        // IMinase08 (index 2): 46002211 (IMinaseSkill06), 46002214 (IMinaseSkill07), 46002215 (IMinaseSkill55)
        Stage1RecipeAnalyzer.SkillProfile s06 = recipe.member(2).findSkill(46002211);
        assertTrue(s06.attack(), "46002211 IMinaseSkill06 branches contain SkillAttack");
        assertTrue(s06.extraTurn(), "46002211 IMinaseSkill06 branches contain AdditionalTurnEffect");
        assertTrue(s06.damageScore() > 0.0, "46002211 damageScore should reflect branch attacks");

        Stage1RecipeAnalyzer.SkillProfile s55 = recipe.member(2).findSkill(46002215);
        assertTrue(s55.attack(), "46002215 IMinaseSkill55 branches contain SkillAttack");
        assertTrue(s55.burst(), "46002215 IMinaseSkill55 is an SP 15 burst skill");
        assertTrue(s55.buff(), "46002215 IMinaseSkill55 branches grant CriticalDamageUp");
        assertTrue(s55.damageScore() > 0.0, "46002215 damageScore should reflect 8-hit branch");

        // AMizuhara05 (index 3): 46005607 (AMizuharaSkill52)
        Stage1RecipeAnalyzer.SkillProfile m52 = recipe.member(3).findSkill(46005607);
        assertTrue(m52.attack(), "46005607 AMizuharaSkill52 branches contain SkillAttack");
        assertTrue(m52.debuff(), "46005607 AMizuharaSkill52 branches apply DefenseDown");
        assertTrue(m52.buff(), "46005607 AMizuharaSkill52 branches apply Funnel");
        assertTrue(m52.damageScore() > 0.0, "46005607 damageScore should reflect 5-hit branch");

        // AMizuhara07 (index 4): 46005619 (AMizuharaSkill06)
        Stage1RecipeAnalyzer.SkillProfile m06 = recipe.member(4).findSkill(46005619);
        assertTrue(m06.attack(), "46005619 AMizuharaSkill06 branches contain SkillAttack");
        assertTrue(m06.od(), "46005619 AMizuharaSkill06 branches grant ModifyOverDrive(POINT_UP)");
    }

    @Test
    void stage1SelectsIMinase08AsMainDpsWithSkillFormControlLoadout() {
        BattleContext context = buildContextWithFormSkills();
        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_SCORE, 10);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);

        assertEquals(2, recipe.mainDpsMemberIndex(),
                "IMinase08 (雙星女武神, 1002208) at index 2 must be recognized as main DPS");
        assertTrue(recipe.member(2).hasBurst(),
                "IMinase08 must have hasBurst=true via 46002215 branch inspection");
        assertTrue(recipe.estimatedBurstSpCost() >= 15.0,
                "Estimated burst SP cost should include 46002215 (15 SP)");
    }

    @Test
    void decisionGeneratorDoesNotMisclassifySkillFormControlAttacksAsPureSupportOrRedundant() {
        BattleContext context = buildContextWithFormSkills();
        BattleRuntimeState initial = new BattleSimulator().initialState(context);

        assertFalse(DecisionGenerator.isPureSupportAction(context, new ActionChoice(2, 46002211, -1)),
                "46002211 has attack branches, must not be pure support");
        assertFalse(DecisionGenerator.isPureSupportAction(context, new ActionChoice(2, 46002215, -1)),
                "46002215 has attack branches, must not be pure support");
        assertFalse(DecisionGenerator.isPureSupportAction(context, new ActionChoice(3, 46005607, -1)),
                "46005607 has attack branches, must not be pure support");
        assertFalse(DecisionGenerator.isPureSupportAction(context, new ActionChoice(4, 46005619, 4)),
                "46005619 has attack branches, must not be pure support");

        CompiledSkill m52 = findSkill(context, 3, 46005607);
        CompiledSkill s55 = findSkill(context, 2, 46002215);
        MutableBattleState withDefDown = initial.toMutable();
        var defDown = context.statusCatalog().findByType("DefenseDown").getFirst();
        withDefDown.addStatus(defDown.id(), 0.3, -1, 3, -1, false, EffectExitCond.ETERNAL);

        assertFalse(DecisionGenerator.isRedundantEternalOrZone(context, withDefDown.freeze(), m52),
                "46005607 has attack branches and must not be pruned as redundant eternal debuff");
        assertFalse(DecisionGenerator.isRedundantEternalOrZone(initial, m52));
        assertFalse(DecisionGenerator.isWastedOneCountBuff(initial, s55, 1),
                "46002215 has attack branches and must not be pruned as wasted one-count buff");
    }

    @Test
    void decisionGeneratorEstimatesOdGainFromSkillFormControlBranches() {
        BattleContext context = buildContextWithFormSkills();
        BattleRuntimeState initial = new BattleSimulator().initialState(context);
        // 46005619 branches grant 0.50 (first cast) and 0.25 (repeat cast) OD; conservative estimate = 25%.
        int odGain = DecisionGenerator.estimateActionOdGain(
                context, initial, List.of(new ActionChoice(4, 46005619, 4)));
        assertEquals(25, odGain,
                "Conservative OD estimate for 46005619 (0.50 / 0.25 branches) should be 25%");

        // With 75% OD gauge and 46005619 cast, post-OD 1 should be offered.
        MutableBattleState ready = initial.toMutable();
        ready.setOdGauge(75.0);
        for (int i = 0; i < context.partySize(); i++) {
            ready.setSp(i, 16);
        }
        // Swap AMizuhara07 (idx 4) into front row for direct check.
        ready.swapOrder(1, 4);
        BattleRuntimeState readyState = ready.freeze();
        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_SCORE, 10);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        List<TurnDecision> decisions = DecisionGenerator.generate(
                new BattleSimulator(), context, options, recipe, readyState, 80);
        assertTrue(decisions.stream().anyMatch(d -> d.postOdLevel() > 0
                        && d.actions().stream().anyMatch(a -> a.skillId() == 46005619)),
                "Expected post-OD decision when 75% gauge + 46005619 (+25% min branch OD) >= 100%");
    }

    private static CompiledSkill findSkill(BattleContext context, int memberIndex, int skillId) {
        return context.party().get(memberIndex).skills().stream()
                .map(SkillLoadout::skill)
                .filter(s -> s.id() == skillId)
                .findFirst()
                .orElseThrow();
    }

    private static BattleContext buildContextWithFormSkills() {
        CompiledMasterData data = SolverGoldenTestSupport.loadMasterData();
        Map<Integer, CompiledSkill> skillsById = new HashMap<>();
        for (CompiledSkill skill : data.skills()) {
            skillsById.putIfAbsent(skill.id(), skill);
        }
        List<PartyMember> party = List.of(
                makeMember(0, "EAoi", 1002107, "Admiral", "None", "Strike", 650, 650, 760,
                        List.of(skill(skillsById, 46002110, 10, 6), skill(skillsById, 46002111, 10, 4),
                                skill(skillsById, 46002112, 10, -1))),
                makeMember(1, "SHiguchi", 1002404, "Buffer", "None", "Stab", 620, 640, 790,
                        List.of(skill(skillsById, 46002409, 10, 6), skill(skillsById, 46002408, 10, 6))),
                makeMember(2, "IMinase", 1002208, "Attacker", "Ice", "Stab", 880, 860, 640,
                        List.of(skill(skillsById, 46002211, 10, 6), skill(skillsById, 46002214, 1, 2),
                                skill(skillsById, 46002215, 10, 4))),
                makeMember(3, "AMizuhara", 1005605, "Debuffer", "Dark", "Strike", 700, 700, 760,
                        List.of(skill(skillsById, 46005607, 10, 6))),
                makeMember(4, "AMizuhara", 1005607, "Debuffer", "None", "Strike", 680, 680, 750,
                        List.of(skill(skillsById, 46005619, 10, 6))),
                makeMember(5, "KHiiragi", 1002505, "Buffer", "None", "Slash", 640, 650, 780,
                        List.of(skill(skillsById, 46002508, 10, 6), skill(skillsById, 46002509, 10, 4))));

        CompiledEnemy compiledEnemy = data.enemies().stream()
                .filter(e -> "BigotryGateOoze_scoreattack105_EX".equals(e.label()))
                .findFirst()
                .orElseThrow();
        return new BattleContext(
                BattleMode.EX,
                data.battleConfig(),
                party,
                EnemySetup.fromCompiled(compiledEnemy),
                List.of(),
                StatusCatalog.from(data.specialStatuses()),
                10);
    }

    private static PartyMember makeMember(
            int index, String label, int styleId, String role, String element, String weapon,
            int str, int dex, int wis, List<SkillLoadout> skills) {
        return new PartyMember(
                index, label, styleId, role, element, weapon,
                new MemberStats(str, dex, 600, 600, wis, 650, 5000, 2000),
                skills,
                List.of(),
                new EquipmentConfig(true, false, true, 3),
                3);
    }

    private static SkillLoadout skill(Map<Integer, CompiledSkill> skillsById, int id, int level, int uses) {
        CompiledSkill skill = skillsById.get(id);
        if (skill == null) {
            throw new IllegalArgumentException("Missing skill: " + id);
        }
        return new SkillLoadout(skill, level, uses);
    }
}
