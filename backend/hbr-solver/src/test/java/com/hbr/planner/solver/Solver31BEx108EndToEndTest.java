package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.OptimizationObjective;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnResult;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * End-to-end integration test for the exact 31B preset vs #108 EX (GrowlHorse_scoreattack108_EX).
 */
class Solver31BEx108EndToEndTest {

    @Test
    void exact31BPresetVsScoreAttack108ExWithAndWithoutRefParamRule() {
        CompiledMasterData data = SolverGoldenTestSupport.loadMasterData();
        Map<Integer, CompiledStyle> stylesById = new HashMap<>();
        for (CompiledStyle style : data.styles()) {
            stylesById.putIfAbsent(style.id(), style);
        }
        Map<Integer, CompiledSkill> skillsById = new HashMap<>();
        for (CompiledSkill skill : data.skills()) {
            skillsById.putIfAbsent(skill.id(), skill);
        }
        Map<Integer, CompiledPassive> passivesById = new HashMap<>();
        for (CompiledPassive passive : data.passives()) {
            passivesById.putIfAbsent(passive.id(), passive);
        }

        List<PartyMember> party = List.of(
                member(0, 1005605, 4, 10,
                        List.of(46515601, 46405601, 46005619, 46005661, 46005607, 46005614, 46005602, 46450002),
                        new MemberStats(719, 737, 676, 756, 888, 707, 6636, 1974),
                        new EquipmentConfig(true, true, false, 1),
                        stylesById, skillsById, passivesById),
                member(1, 1002508, 1, 10,
                        List.of(46002515, 46002516, 46002561, 46512501, 46002514, 46300003, 46300007),
                        new MemberStats(636, 643, 589, 654, 819, 697, 6336, 1974),
                        new EquipmentConfig(true, true, false, 1),
                        stylesById, skillsById, passivesById),
                member(2, 1002606, 2, 10,
                        List.of(46512601, 46002610, 46002609, 46002611, 46002661, 46300007, 46450002),
                        new MemberStats(690, 791, 715, 690, 690, 661, 6342, 1977),
                        new EquipmentConfig(true, true, false, 1),
                        stylesById, skillsById, passivesById),
                member(3, 1002406, 3, 10,
                        List.of(46002411, 46002412, 46002461, 46002414, 46300007, 46300003),
                        new MemberStats(633, 631, 575, 664, 757, 614, 7228, 1912),
                        new EquipmentConfig(true, true, false, 1),
                        stylesById, skillsById, passivesById),
                member(4, 1002208, 1, 10,
                        List.of(46002211, 46002214, 46002215, 46512201, 46402201, 46450002, 46300003, 46300007),
                        new MemberStats(782, 657, 841, 737, 659, 632, 7347, 1980),
                        new EquipmentConfig(true, true, true, 8),
                        stylesById, skillsById, passivesById),
                member(5, 1002107, 4, 10,
                        List.of(46402101, 46002110, 46002111, 46002112, 46002106, 46002125, 46002113, 46002108, 46402102),
                        new MemberStats(690, 709, 713, 779, 757, 623, 7124, 1967),
                        new EquipmentConfig(true, true, false, 1),
                        stylesById, skillsById, passivesById));

        CompiledEnemy enemy = data.enemies().stream()
                .filter(e -> "GrowlHorse_scoreattack108_EX".equals(e.label()))
                .findFirst()
                .orElseThrow();
        ScoreAttackRuleIr rule10810 = data.scoreAttacks().stream()
                .flatMap(sa -> sa.rules().stream())
                .filter(r -> "scoreAttackRule_EX_10810".equals(r.label()))
                .findFirst()
                .orElseThrow();

        BattleContext contextWithRule = new BattleContext(
                BattleMode.EX,
                data.battleConfig(),
                party,
                EnemySetup.fromCompiled(enemy),
                List.of(rule10810),
                StatusCatalog.from(data.specialStatuses()),
                5);
        BattleContext contextNoRule = new BattleContext(
                BattleMode.EX,
                data.battleConfig(),
                party,
                EnemySetup.fromCompiled(enemy),
                List.of(),
                StatusCatalog.from(data.specialStatuses()),
                5);

        SolveOptions options = new SolveOptions(
                5, true, OptimizationObjective.MAX_SCORE, 4,
                List.of(), true, 48, 3000L, 5, 40, 1.0);

        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            // (a) WITH scoreAttackRule_EX_10810 (RefParamUp +200 -> border=1000).
            SolveResult withRuleResult = solver.solve(new SolveRequest(contextWithRule, options, null, null));
            assertFalse(withRuleResult.cancelled(), "With-rule 31B #108 EX solve should not be cancelled");
            assertFalse(withRuleResult.candidates().isEmpty(), "With-rule solve should return candidates");
            SolveCandidate withRuleTop = withRuleResult.candidates().getFirst();
            SolverGoldenTestSupport.ReplayOutcome withRuleReplay =
                    SolverGoldenTestSupport.replay(contextWithRule, withRuleTop);
            assertEquals(withRuleTop.totalDamage(), withRuleReplay.finalState().totalDamage(), 1e-4);
            printRotation("WITH rule10810 (border=1000)", withRuleResult, withRuleTop, skillsById);

            assertEquals(200, withRuleTop.turnResults().getFirst().state().paramBorderBonus(),
                    "RefParamUp +200 rule must apply");
            // border=1000 下全队（含 IMinase08 con=841 < 1000）均未破防线；白虎双动与梢指定技能士气修复后，
            // 束搜索在预算内合法选择高连 OD 路径，不强制换入 m4 施放切换技。
            assertCommonRotationChecks(withRuleTop, "WITH rule10810", false);
            assertTrue(withRuleTop.decisions().size() > withRuleReplay.finalState().turn(),
                    "Rotation should include free OD/EXTRA sub-turns (steps > battle turns)");
            assertTrue(withRuleTop.estimatedScore() >= 200_000.0,
                    "5-turn EX rotation with free OD/EXTRA sub-turns must keep turnCoeff=2.0 (>= 200,000), got: "
                            + withRuleTop.estimatedScore());

            // (b) WITHOUT scoreAttackRule_EX_10810 (border=800, IMinase08 con=841 > 800).
            SolveResult noRuleResult = solver.solve(new SolveRequest(contextNoRule, options, null, null));
            assertFalse(noRuleResult.cancelled(), "No-rule 31B #108 EX solve should not be cancelled");
            assertFalse(noRuleResult.candidates().isEmpty(), "No-rule solve should return candidates");
            SolveCandidate noRuleTop = noRuleResult.candidates().getFirst();
            SolverGoldenTestSupport.ReplayOutcome noRuleReplay =
                    SolverGoldenTestSupport.replay(contextNoRule, noRuleTop);
            assertEquals(noRuleTop.totalDamage(), noRuleReplay.finalState().totalDamage(), 1e-4);
            printRotation("WITHOUT rule10810 (border=800)", noRuleResult, noRuleTop, skillsById);

            assertCommonRotationChecks(noRuleTop, "WITHOUT rule10810", true);
            assertTrue(noRuleTop.totalDamage() > 1_000_000.0,
                    "Expected border=800 totalDamage > 1,000,000, got: " + noRuleTop.totalDamage());
            assertTrue(noRuleTop.estimatedScore() > 200_000.0,
                    "Expected border=800 5-turn EX estimatedScore > 200,000, got: " + noRuleTop.estimatedScore());
        }
    }

    private static void assertCommonRotationChecks(
            SolveCandidate top, String label, boolean requireSlot4SwitchedSkill) {
        boolean hasMultiSkillTurn = top.decisions().stream()
                .anyMatch(d -> d.actions().stream().filter(a -> a.skillId() != -1).count() >= 2);
        boolean slot4SwappedIn = top.decisions().stream().anyMatch(d -> !d.swaps().isEmpty());
        boolean castSwitchedSkill = top.decisions().stream()
                .flatMap(d -> d.actions().stream())
                .anyMatch(a -> a.memberIndex() == 4 && (a.skillId() == 46002211 || a.skillId() == 46002215));
        int maxActiveStatuses = top.turnResults().stream()
                .mapToInt(r -> countActiveNonPassiveStatuses(r.state()))
                .max().orElse(0);

        assertTrue(hasMultiSkillTurn, label + ": expected multiple skills cast per turn");
        assertTrue(maxActiveStatuses >= 2, label + ": expected buffs/debuffs stacked, got " + maxActiveStatuses);
        assertTrue(slot4SwappedIn, label + ": expected backline member 1002208 (slot 4) to swap in");
        if (requireSlot4SwitchedSkill) {
            assertTrue(castSwitchedSkill, label + ": expected slot 4 (1002208) to cast 46002211 or 46002215");
        }
    }

    private static void printRotation(
            String title,
            SolveResult result,
            SolveCandidate top,
            Map<Integer, CompiledSkill> skillsById
    ) {
        System.out.println();
        System.out.printf(Locale.ROOT,
                "=== 31B vs #108 EX %s ===%n"
                        + "elapsedMs=%d nodes=%d steps=%d finalTurn=%d totalDamage=%.2f maxSingle=%.2f score=%.2f paramBorderBonus=%d%n",
                title, result.elapsedMillis(), result.nodesExpanded(), top.decisions().size(),
                top.turnResults().isEmpty() ? 0 : top.turnResults().getLast().state().turn(),
                top.totalDamage(), top.maxSingleDamage(), top.estimatedScore(),
                top.turnResults().isEmpty() ? 0 : top.turnResults().getFirst().state().paramBorderBonus());
        for (int i = 0; i < top.decisions().size(); i++) {
            TurnDecision d = top.decisions().get(i);
            TurnResult r = top.turnResults().get(i);
            BattleRuntimeState st = r.state();
            double turnDmg = r.log().stream()
                    .filter(e -> e instanceof ActionLog)
                    .mapToDouble(e -> ((ActionLog) e).damage())
                    .sum();
            StringBuilder actionsText = new StringBuilder();
            for (ActionChoice a : d.actions()) {
                String label = a.skillId() == -1 ? "NORMAL"
                        : skillsById.get(a.skillId()).label() + "(" + a.skillId() + ")";
                actionsText.append(String.format(Locale.ROOT, "[m%d:%s->%d] ",
                        a.memberIndex(), label, a.targetIndex()));
            }
            System.out.printf(Locale.ROOT,
                    "Step %d (T%d.%d %s) preOD=%d postOD=%d swaps=%s %s| turnDmg=%.1f totalDmg=%.1f od=%.1f%% break=%.3f statuses=%d%n",
                    i, st.turn(), st.subTurn(), st.turnKind(),
                    d.preOdLevel(), d.postOdLevel(), d.swaps(), actionsText,
                    turnDmg, st.totalDamage(), st.odGauge(), st.breakRate(),
                    countActiveNonPassiveStatuses(st));
        }
    }

    private static int countActiveNonPassiveStatuses(BattleRuntimeState state) {
        int count = 0;
        boolean[] passives = state.statusIsPassive();
        int[] remainings = state.statusRemainings();
        for (int i = 0; i < state.statusCount(); i++) {
            if (!passives[i] && remainings[i] != 0) {
                count++;
            }
        }
        return count;
    }

    private static PartyMember member(
            int index,
            int styleId,
            int limitBreak,
            int skillLevel,
            List<Integer> skillIds,
            MemberStats stats,
            EquipmentConfig equipment,
            Map<Integer, CompiledStyle> stylesById,
            Map<Integer, CompiledSkill> skillsById,
            Map<Integer, CompiledPassive> passivesById
    ) {
        CompiledStyle style = stylesById.get(styleId);
        if (style == null) {
            throw new IllegalArgumentException("Missing style: " + styleId);
        }
        String element = style.elements().isEmpty() ? "None" : style.elements().getFirst();
        List<SkillLoadout> skills = new ArrayList<>();
        for (int id : skillIds) {
            CompiledSkill skill = skillsById.get(id);
            if (skill == null) {
                throw new IllegalArgumentException("Missing skill: " + id);
            }
            int uses = -1;
            if (skill.useCountByRank() != null && !skill.useCountByRank().isEmpty()) {
                int rankIdx = Math.min(limitBreak, skill.useCountByRank().size() - 1);
                Integer val = skill.useCountByRank().get(Math.max(0, rankIdx));
                uses = (val == null || val < 0) ? -1 : val;
            }
            skills.add(new SkillLoadout(skill, Math.min(skillLevel, Math.max(1, skill.maxLevel())), uses));
        }
        List<CompiledPassive> passives = new ArrayList<>();
        for (int pid : style.passiveIds()) {
            CompiledPassive passive = passivesById.get(pid);
            if (passive != null) {
                passives.add(passive);
            }
        }
        return new PartyMember(
                index, style.characterLabel(), styleId, style.role(), element, style.weaponType(),
                stats, skills, passives, equipment, limitBreak);
    }
}
