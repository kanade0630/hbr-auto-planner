package com.hbr.planner.solver;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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
import com.hbr.planner.simulator.TurnResult;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Regression tests for P0-1..P0-4 solver search bugs and P3-2 realistic 6-member EX MAX_SCORE.
 */
class SolverP0RegressionTest {

    private static final double TOLERANCE = 1e-6;

    @Test
    void p0_1_skillsRankedAheadOfNormalAndMultiMemberCombosGenerated() {
        BattleContext context = build31BExContext(0, 1, 2, 3, 4, 5);
        SolveOptions options = SolveOptions.defaults(OptimizationObjective.MAX_SCORE, 10);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        for (int member = 0; member < context.partySize(); member++) {
            st.setSp(member, 16);
        }
        BattleRuntimeState state = st.freeze();

        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, state, 30);

        assertFalse(decisions.isEmpty(), "Should generate legal decisions");
        boolean hasTwoSkillTurn = decisions.stream()
                .anyMatch(d -> d.actions().stream().filter(a -> a.skillId() != -1).count() >= 2);
        boolean hasThreeSkillTurn = decisions.stream()
                .anyMatch(d -> d.actions().stream().filter(a -> a.skillId() != -1).count() == 3);
        boolean hasAllNormalTurn = decisions.stream()
                .anyMatch(d -> d.actions().stream().allMatch(a -> a.skillId() == -1));

        assertTrue(hasTwoSkillTurn,
                "Expected at least one decision with >= 2 actors casting real skills, got: " + decisions);
        assertTrue(hasThreeSkillTurn,
                "Expected at least one decision with all 3 front actors casting real skills, got: " + decisions);
        assertTrue(hasAllNormalTurn,
                "Expected all-normal SP/OD-saving decision to remain available");
    }

    @Test
    void p0_2_allySingleTargetsMainDpsAndWithoutSelfNeverTargetsSelf() {
        // Order: slot 0 = IMinase04 (main DPS, idx 0), slot 1 = EAoi07 (idx 1), slot 2 = SHiguchi04 (idx 2)
        BattleContext context = build31BExContext(0, 1, 2, 3, 4, 5);
        SolveOptions options = new SolveOptions(
                10, true, OptimizationObjective.MAX_SCORE, 0,
                List.of(), true, 24, 4000L, 5, 40, 1.0);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        for (int member = 0; member < context.partySize(); member++) {
            st.setSp(member, 16);
        }

        // Request enough decisions for round-robin across swap buckets to emit secondary skills
        // for both SHiguchi04 (46002409 ALLY_SINGLE) and EAoi07 (46002110 ALLY_SINGLE_WITHOUT_SELF).
        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, st.freeze(), 80);

        boolean sawAllySingle = false;
        boolean sawAllySingleWithoutSelf = false;
        for (TurnDecision decision : decisions) {
            for (ActionChoice action : decision.actions()) {
                if (action.skillId() == 46002409) { // SHiguchiSkill52: ALLY_SINGLE
                    sawAllySingle = true;
                    assertEquals(0, action.targetIndex(),
                            "ALLY_SINGLE (SHiguchiSkill52) must target mainDps (0), not self (2)");
                }
                if (action.skillId() == 46002110) { // EAoiSkill06: ALLY_SINGLE_WITHOUT_SELF
                    sawAllySingleWithoutSelf = true;
                    assertNotEquals(action.memberIndex(), action.targetIndex(),
                            "ALLY_SINGLE_WITHOUT_SELF (EAoiSkill06) must NEVER target self");
                    assertEquals(0, action.targetIndex(),
                            "ALLY_SINGLE_WITHOUT_SELF should target mainDps (0) when != self");
                }
            }
        }
        assertTrue(sawAllySingle,
                "Expected ALLY_SINGLE skill (46002409) in generated decisions");
        assertTrue(sawAllySingleWithoutSelf,
                "Expected ALLY_SINGLE_WITHOUT_SELF skill (46002110) in generated decisions");

        // Now set mainDps = EAoi07 (index 1) so ALLY_SINGLE_WITHOUT_SELF caster IS mainDps.
        SolveOptions selfIsDpsOptions = new SolveOptions(
                10, true, OptimizationObjective.MAX_SCORE, 1,
                List.of(), true, 24, 4000L, 5, 40, 1.0);
        Stage1RecipeAnalyzer.RecipeProfile selfIsDpsRecipe =
                Stage1RecipeAnalyzer.analyze(context, selfIsDpsOptions);
        List<TurnDecision> selfIsDpsDecisions = DecisionGenerator.generate(
                simulator, context, selfIsDpsOptions, selfIsDpsRecipe, st.freeze(), 80);
        boolean sawWithoutSelfWhenCasterIsDps = false;
        for (TurnDecision decision : selfIsDpsDecisions) {
            for (ActionChoice action : decision.actions()) {
                if (action.skillId() == 46002110) {
                    sawWithoutSelfWhenCasterIsDps = true;
                    assertNotEquals(1, action.targetIndex(),
                            "ALLY_SINGLE_WITHOUT_SELF must NEVER target self even when caster == mainDps");
                    if (decision.swaps().isEmpty()) {
                        assertEquals(0, action.targetIndex(),
                                "When caster == mainDps with no swaps, ALLY_SINGLE_WITHOUT_SELF should target best other front ally (0)");
                    } else {
                        int[] orderAfter = st.freeze().order();
                        for (var swap : decision.swaps()) {
                            int tmp = orderAfter[swap.posA()];
                            orderAfter[swap.posA()] = orderAfter[swap.posB()];
                            orderAfter[swap.posB()] = tmp;
                        }
                        int target = action.targetIndex();
                        assertTrue(orderAfter[0] == target || orderAfter[1] == target || orderAfter[2] == target,
                                "Swapped ALLY_SINGLE_WITHOUT_SELF target must be in post-swap front row");
                    }
                }
            }
        }
        assertTrue(sawWithoutSelfWhenCasterIsDps,
                "Expected ALLY_SINGLE_WITHOUT_SELF skill (46002110) when caster == mainDps");
    }

    @Test
    void p0_3_heuristicScorerRewardsBuffDebuffZoneSetupAboveSpHoarding() {
        BattleContext context = build31BExContext(0, 1, 2, 3, 4, 5);
        SolveOptions exScoreOptions = new SolveOptions(
                10, true, OptimizationObjective.MAX_SCORE, 0,
                List.of(), true, 24, 4000L, 5, 40, 1.0);
        SolveOptions totalDmgOptions = new SolveOptions(
                10, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(), true, 24, 4000L, 5, 40, 1.0);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, exScoreOptions);
        BattleRuntimeState initial = new BattleSimulator().initialState(context);

        // Idle hoarding state: turn 1, 0 damage, SP still 12 across party, no buffs/debuffs.
        MutableBattleState hoard = initial.toMutable();
        hoard.setTurn(1);
        for (int member = 0; member < context.partySize(); member++) {
            hoard.setSp(member, 12);
        }
        BattleRuntimeState hoardState = hoard.freeze();

        // Setup state: spent SP (12 -> 3 on 2 supports), stacked AttackUp + CritDmgUp + DefenseDown + Zone.
        MutableBattleState setup = initial.toMutable();
        setup.setTurn(1);
        for (int member = 0; member < context.partySize(); member++) {
            setup.setSp(member, 12);
        }
        setup.setSp(1, 2);
        setup.setSp(2, 3);
        int atkUpId = statusId(context, "AttackUp");
        int critDmgId = statusId(context, "CriticalDamageUp");
        int defDownId = statusId(context, "DefenseDown");
        int zoneId = statusId(context, "Zone");
        setup.addStatus(atkUpId, 0.75, 2, 2, 0, false, EffectExitCond.COUNT);
        setup.addStatus(critDmgId, 0.50, 2, 2, 0, false, EffectExitCond.COUNT);
        setup.addStatus(defDownId, 0.30, 2, 1, -1, false, EffectExitCond.ENEMY_TURN_END);
        setup.addStatus(zoneId, 0.50, 3, 1, -1, false, EffectExitCond.ETERNAL);
        BattleRuntimeState setupState = setup.freeze();

        double hoardEx = HeuristicScorer.scoreIntermediate(context, exScoreOptions, recipe, hoardState);
        double setupEx = HeuristicScorer.scoreIntermediate(context, exScoreOptions, recipe, setupState);
        assertTrue(setupEx > hoardEx,
                "EX MAX_SCORE setup (buffs+debuff+zone) must outscore SP hoarding: setup="
                        + setupEx + ", hoard=" + hoardEx);

        double hoardDmg = HeuristicScorer.scoreIntermediate(context, totalDmgOptions, recipe, hoardState);
        double setupDmg = HeuristicScorer.scoreIntermediate(context, totalDmgOptions, recipe, setupState);
        assertTrue(setupDmg > hoardDmg,
                "MAX_TOTAL_DAMAGE setup (buffs+debuff+zone) must outscore SP hoarding: setup="
                        + setupDmg + ", hoard=" + hoardDmg);

        // Single high-value buff delta must be proportional to expected burst, not tiny 0.015.
        MutableBattleState singleBuff = hoard.freeze().toMutable();
        singleBuff.addStatus(atkUpId, 0.75, 2, 2, 0, false, EffectExitCond.COUNT);
        double singleBuffDelta =
                HeuristicScorer.scoreIntermediate(context, totalDmgOptions, recipe, singleBuff.freeze())
                        - hoardDmg;
        assertTrue(singleBuffDelta > 100.0,
                "Single AttackUp buff potential must be meaningful, got delta=" + singleBuffDelta);
    }

    @Test
    void p0_4_swapQuotaFairnessExploresBacklineMainDpsAndKeyBuffers() {
        // Place main DPS (IMinase04, idx 0) in backline slot 4!
        // Front: EAoi07(1), SHiguchi04(2), KHiiragi05(3); Back: IMinase04(0), SMinase04(4), Byakko04(5)
        BattleContext context = build31BExContext(0, 1, 2, 3, 4, 5);
        SolveOptions options = new SolveOptions(
                10, true, OptimizationObjective.MAX_SCORE, 0,
                List.of(), true, 24, 4000L, 5, 40, 1.0);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        // Put member 0 (main DPS) in backline slot 4 by swapping slot 0 and slot 4.
        st.swapOrder(0, 4);
        for (int member = 0; member < context.partySize(); member++) {
            st.setSp(member, 16);
        }
        BattleRuntimeState state = st.freeze();

        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, state, 20);

        boolean hasNoSwap = decisions.stream().anyMatch(d -> d.swaps().isEmpty());
        boolean hasMainDpsSwapIn = decisions.stream().anyMatch(d -> {
            int[] order = state.order();
            for (var swap : d.swaps()) {
                int tmp = order[swap.posA()];
                order[swap.posA()] = order[swap.posB()];
                order[swap.posB()] = tmp;
            }
            return order[0] == 0 || order[1] == 0 || order[2] == 0;
        });
        boolean hasOtherBacklineSwap = decisions.stream().anyMatch(d -> !d.swaps().isEmpty() && d.swaps().stream()
                .anyMatch(s -> state.order(s.posB()) != 0 && state.order(s.posA()) != 0));

        assertTrue(hasNoSwap, "Should keep non-swap decisions");
        assertTrue(hasMainDpsSwapIn,
                "Swap quota starvation: backline main DPS (0) must be swapped in within maxDecisions=20");
        assertTrue(hasOtherBacklineSwap,
                "Swap quota fairness: other backline members (buffers/sub-DPS) should also be explored");
    }

    @Test
    void p0_4_postOdChoicesGeneratedWhenEstimatedOdReachesHundredPercent() {
        BattleContext context = build31BExContext(0, 1, 2, 3, 4, 5);
        SolveOptions options = new SolveOptions(
                10, true, OptimizationObjective.MAX_SCORE, 0,
                List.of(), true, 24, 4000L, 5, 40, 1.0);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        for (int member = 0; member < context.partySize(); member++) {
            st.setSp(member, 16);
        }
        // Gauge is 100%, so post-OD 1 is clearly affordable after actions.
        st.setOdGauge(100.0);
        BattleRuntimeState readyState = st.freeze();

        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, readyState, 40);
        boolean hasPostOd = decisions.stream().anyMatch(d -> d.postOdLevel() > 0);
        assertTrue(hasPostOd, "Expected post-OD decisions when OD gauge >= 100%");
        for (TurnDecision decision : decisions) {
            if (decision.postOdLevel() > 0) {
                TurnResult result = simulator.stepTurn(context, readyState, decision);
                assertTrue(result.state().pendingOdCount() > 0 || result.state().activeOdLevel() > 0,
                        "Post-OD decision must replay legally and activate/queue OD");
            }
        }

        // With 0% OD gauge and 0 SP (only normal/0-SP skills, none granting >= 100% OD),
        // no post-OD decision should be emitted.
        MutableBattleState lowOdNoSp = simulator.initialState(context).toMutable();
        lowOdNoSp.setOdGauge(0.0);
        for (int member = 0; member < context.partySize(); member++) {
            lowOdNoSp.setSp(member, 0);
        }
        BattleRuntimeState lowState = lowOdNoSp.freeze();
        List<TurnDecision> lowDecisions = DecisionGenerator.generate(
                simulator, context, options, recipe, lowState, 40);
        assertTrue(lowDecisions.stream().noneMatch(d -> d.postOdLevel() > 0),
                "Should not emit post-OD decisions when estimated OD gauge < 100%");

        // With 0% OD gauge and SP=16, EAoiSkill54 (46002111) grants +100% OD gauge itself,
        // so post-OD decisions that cast EAoiSkill54 ARE legal and should replay cleanly.
        st.setOdGauge(0.0);
        BattleRuntimeState odSkillState = st.freeze();
        List<TurnDecision> odSkillDecisions = DecisionGenerator.generate(
                simulator, context, options, recipe, odSkillState, 40);
        for (TurnDecision decision : odSkillDecisions) {
            if (decision.postOdLevel() > 0) {
                assertTrue(decision.actions().stream().anyMatch(a -> a.skillId() == 46002111),
                        "From 0% OD gauge, post-OD should only trigger on OD-granting actions: " + decision);
                TurnResult result = simulator.stepTurn(context, odSkillState, decision);
                assertTrue(result.state().pendingOdCount() > 0 || result.state().activeOdLevel() > 0);
            }
        }
    }

    @Test
    void p3_2_realisticSixMember31BExMaxScoreUsesMultiSkillBuffsSwapsAndBeatsNormalBaseline() {
        // Put IMinase04 (main DPS, idx 0) in front, SHiguchi04 (idx 2) in back so swap-in is beneficial.
        BattleContext context = build31BExContext(0, 1, 2, 3, 4, 5);
        // Start with a sub-optimal front order: Byakko(5), EAoi(1), KHiiragi(4); back: IMinase(0), SHiguchi(2), SMinase(3)
        BattleContext reorderedContext = build31BExContext(5, 1, 4, 0, 2, 3);
        int mainDpsIdx = 3; // IMinase04 sits at index 3 (backline initially)

        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState normalState = simulator.initialState(reorderedContext);
        for (int turn = 0; turn < 8; turn++) {
            List<ActionChoice> normals = List.of(
                    new ActionChoice(normalState.order(0), -1, BattleRuntimeState.ENEMY_TARGET_INDEX),
                    new ActionChoice(normalState.order(1), -1, BattleRuntimeState.ENEMY_TARGET_INDEX),
                    new ActionChoice(normalState.order(2), -1, BattleRuntimeState.ENEMY_TARGET_INDEX));
            normalState = simulator.stepTurn(
                    reorderedContext, normalState, new TurnDecision(0, List.of(), normals, 0)).state();
        }
        double normalBaselineDamage = normalState.totalDamage();

        SolveOptions options = new SolveOptions(
                8, true, OptimizationObjective.MAX_SCORE, mainDpsIdx,
                List.of(), true, 24, 4500L, 5, 40, 1.0);
        try (BeamSearchRotationSolver solver = new BeamSearchRotationSolver()) {
            SolveResult result = solver.solve(new SolveRequest(reorderedContext, options, null, null));
            assertFalse(result.cancelled(), "31B EX solve should not be cancelled");
            assertFalse(result.candidates().isEmpty(), "31B EX solve should return candidates");

            SolveCandidate top = result.candidates().getFirst();
            SolverGoldenTestSupport.ReplayOutcome replay =
                    SolverGoldenTestSupport.replay(reorderedContext, top);
            assertEquals(top.totalDamage(), replay.finalState().totalDamage(), TOLERANCE);

            boolean hasMultiSkillTurn = top.decisions().stream()
                    .anyMatch(d -> d.actions().stream().filter(a -> a.skillId() != -1).count() >= 2);
            boolean hasSwap = top.decisions().stream().anyMatch(d -> !d.swaps().isEmpty());
            int maxActiveStatuses = top.turnResults().stream()
                    .mapToInt(r -> countActiveNonPassiveStatuses(r.state()))
                    .max().orElse(0);

            System.out.printf(
                    "=== P3-2 31B EX MAX_SCORE === elapsedMs=%d nodes=%d normalDmg=%.1f solverDmg=%.1f score=%.1f maxStatuses=%d swaps=%b multiSkill=%b%n",
                    result.elapsedMillis(), result.nodesExpanded(), normalBaselineDamage,
                    top.totalDamage(), top.estimatedScore(), maxActiveStatuses, hasSwap, hasMultiSkillTurn);

            assertTrue(hasMultiSkillTurn,
                    "Expected multiple characters to cast skills in the same turn");
            assertTrue(maxActiveStatuses >= 2,
                    "Expected buffs/debuffs to be actively stacked (maxActiveStatuses >= 2), got: " + maxActiveStatuses);
            assertTrue(hasSwap,
                    "Expected backline members (e.g. main DPS IMinase04 / buffer SHiguchi04) to swap in");
            assertTrue(top.totalDamage() > Math.max(10_000.0, normalBaselineDamage * 5.0),
                    "Expected solver damage to vastly beat all-normal baseline: solver="
                            + top.totalDamage() + ", normal=" + normalBaselineDamage);
        }
    }

    @Test
    void pinnedBurstBeforeSupportPreservesExplicitActionOrder() {
        BattleContext context = build31BExContext(0, 1, 2, 3, 4, 5);
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        for (int member = 0; member < context.partySize(); member++) {
            st.setSp(member, 16);
        }
        PinnedTurn pin = new PinnedTurn(
                1, 0, 0, List.of(0, 1, 2),
                List.of(
                        new PinnedAction(0, 46002207, -1), // burst first
                        new PinnedAction(1, 46002112, 1),  // pure support second
                        new PinnedAction(2, 46002409, 0))); // pure support third
        SolveOptions options = new SolveOptions(
                1, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(pin), true, 8, 2000L, 2, 40, 1.0);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);

        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, st.freeze(), 10);
        assertFalse(decisions.isEmpty());
        assertEquals(List.of(0, 1, 2),
                decisions.getFirst().actions().stream().map(ActionChoice::memberIndex).toList(),
                "Pinned burst-before-support order must be preserved verbatim");
        assertEquals(List.of(46002207, 46002112, 46002409),
                decisions.getFirst().actions().stream().map(ActionChoice::skillId).toList());
    }

    @Test
    void pinnedPostOdWithHitBasedOdGainFrom95PercentSucceeds() {
        BattleContext context = build31BExContext(0, 1, 2, 3, 4, 5);
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(context).toMutable();
        for (int member = 0; member < context.partySize(); member++) {
            st.setSp(member, 16);
        }
        st.setOdGauge(95.0);
        PinnedTurn pin = new PinnedTurn(
                1, 0, 1, List.of(0, 1, 2),
                List.of(
                        new PinnedAction(0, 46002207, -1), // multi-hit attack pushes OD >= 100%
                        new PinnedAction(1, -1, -1),
                        new PinnedAction(2, -1, -1)));
        SolveOptions options = new SolveOptions(
                1, true, OptimizationObjective.MAX_TOTAL_DAMAGE, 0,
                List.of(pin), true, 8, 2000L, 2, 40, 1.0);
        Stage1RecipeAnalyzer.RecipeProfile recipe = Stage1RecipeAnalyzer.analyze(context, options);

        List<TurnDecision> decisions = DecisionGenerator.generate(
                simulator, context, options, recipe, st.freeze(), 10);
        assertFalse(decisions.isEmpty(), "Pinned post-OD payable via hit-based OD gain must succeed");
        TurnDecision first = decisions.getFirst();
        assertEquals(1, first.postOdLevel());
        TurnResult replayed = simulator.stepTurn(context, st.freeze(), first);
        assertTrue(replayed.state().pendingOdCount() > 0 || replayed.state().activeOdLevel() > 0);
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

    private static int statusId(BattleContext context, String type) {
        return context.statusCatalog().findByType(type).stream()
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Missing status type: " + type))
                .id();
    }

    private static BattleContext build31BExContext(int... rosterOrder) {
        CompiledMasterData data = SolverGoldenTestSupport.loadMasterData();
        Map<Integer, CompiledSkill> skillsById = new HashMap<>();
        for (CompiledSkill skill : data.skills()) {
            skillsById.putIfAbsent(skill.id(), skill);
        }

        // 6 distinct 31B members with real multi-skill loadouts:
        // 0: IMinase04 (Attacker, Fire/Stab, self buff+funnel + burst ALL)
        // 1: EAoi07    (Admiral, Strike, ALLY_SINGLE_WITHOUT_SELF + OD+MindEye + SP0 CommandBuff)
        // 2: SHiguchi04 (Buffer, Stab, ALLY_SINGLE mega buff + ALLY_ALL atk up)
        // 3: SMinase04 (Attacker, Ice/Slash, def-down attack + burst)
        // 4: KHiiragi05 (Buffer, Slash, ALLY_SINGLE crit buff + ALLY_ALL OD)
        // 5: Byakko04  (Blaster, Thunder/Stab, def-down ALL + high-power SINGLE)
        List<PartyMember> templates = List.of(
                makeMember(0, "IMinase", 1002204, "Attacker", "Fire", "Stab", 860, 840, 620,
                        List.of(skill(skillsById, 46002206, 10, 4), skill(skillsById, 46002207, 10, 4))),
                makeMember(1, "EAoi", 1002107, "Admiral", "None", "Strike", 650, 650, 760,
                        List.of(skill(skillsById, 46002110, 10, 6), skill(skillsById, 46002111, 10, 4),
                                skill(skillsById, 46002112, 10, -1))),
                makeMember(2, "SHiguchi", 1002404, "Buffer", "None", "Stab", 620, 640, 790,
                        List.of(skill(skillsById, 46002409, 10, 6), skill(skillsById, 46002408, 10, 6))),
                makeMember(3, "SMinase", 1002304, "Attacker", "Ice", "Slash", 810, 790, 640,
                        List.of(skill(skillsById, 46002304, 10, 6), skill(skillsById, 46002307, 10, 4))),
                makeMember(4, "KHiiragi", 1002505, "Buffer", "None", "Slash", 640, 650, 780,
                        List.of(skill(skillsById, 46002508, 10, 6), skill(skillsById, 46002509, 10, 4))),
                makeMember(5, "Byakko", 1002604, "Blaster", "Thunder", "Stab", 780, 770, 650,
                        List.of(skill(skillsById, 46002606, 10, 6), skill(skillsById, 46002607, 10, 4))));

        List<PartyMember> party = new java.util.ArrayList<>(6);
        for (int pos = 0; pos < rosterOrder.length; pos++) {
            PartyMember t = templates.get(rosterOrder[pos]);
            party.add(new PartyMember(
                    pos, t.characterLabel(), t.styleId(), t.role(), t.element(), t.weaponType(),
                    t.stats(), t.skills(), t.passives(), t.equipment(), t.limitBreak()));
        }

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
