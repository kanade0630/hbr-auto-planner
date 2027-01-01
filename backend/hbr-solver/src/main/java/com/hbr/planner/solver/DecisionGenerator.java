package com.hbr.planner.solver;

import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.SwapOp;
import com.hbr.planner.simulator.SynchroConfig;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.action.DefaultActionResolver;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 生成经过合法性校验、受固定回合约束且经过对称性裁剪的回合决策。
 */
public final class DecisionGenerator {

    private static final int MAX_ACTIONS_PER_MEMBER = 4;
    private static final int MAX_TUPLES_PER_SWAP = 12;
    /** 后排解锁导致单回合可行动人数超过 3 人时，参与二次组合扩展的优先成员上限。 */
    private static final int MAX_BACKLINE_EXPANSION_MEMBERS = 3;
    /** 伤害值限制（ForceOneDamageByHit）状态编号，需与模拟器保持一致。 */
    private static final int FORCE_ONE_DAMAGE_STATUS_ID = 244000209;
    /** 具备神威角色能力的样式编号（MTsukishiro08）。 */
    private static final int MTSUKISHIRO08_STYLE_ID = 1004208;
    /** 具备鬼神角色能力的样式编号（STezuka03）。 */
    private static final int STEZUKA03_STYLE_ID = 1010103;
    /** 具备 P5R 总攻击角色能力的样式编号（EmaB03 / EmaC03 / EmaD03）。 */
    private static final int EMAB03_STYLE_ID = 1021102;
    private static final int EMAC03_STYLE_ID = 1021203;
    private static final int EMAD03_STYLE_ID = 1021303;
    /** 激活神威角色能力所需的 Token 数量。 */
    private static final int DIVINE_MIGHT_REQUIRED_TOKEN = 10;

    private DecisionGenerator() {
    }

    /**
     * 生成当前状态的候选决策，数量受 {@code maxDecisions} 限制。
     */
    public static List<TurnDecision> generate(
            BattleSimulator simulator,
            BattleContext context,
            SolveOptions options,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            BattleRuntimeState state,
            int maxDecisions
    ) {
        int turnNumber = state.turn() + 1;
        PinnedTurn pin = findPin(options, turnNumber, state.subTurn());
        int maxOd = maxOdLevel(context);
        List<List<SwapOp>> swapSequences = generateSwapSequences(
                context, options, recipe, state, pin, maxOd);
        List<Integer> preChoices = odChoicesForPre(context, state, pin, maxOd);
        List<List<Integer>> roleActivationChoices = roleActivationChoices(context, state, pin);
        boolean canUnlockBacklineWithPreOd = context.synchro().isActive()
                && state.synchroGauge() >= SynchroConfig.MAX_GAUGE - 1e-9
                && !state.synchroBacklineActionUnlocked()
                && state.turnKind() != TurnKind.OD;
        // 每个换位与角色能力激活组合维持一个独立桶，避免前置 OD 或非空角色能力激活把桶容量占满而饿死后续候选。
        List<List<TurnDecision>> buckets = new ArrayList<>(Math.max(1, swapSequences.size()));
        Set<TurnDecision> seen = new HashSet<>();

        for (List<SwapOp> swaps : swapSequences) {
            List<SwapOp> immutableSwaps = List.copyOf(swaps);
            int[] frontAfterSwap = applySwaps(state.order(), immutableSwaps);
            for (List<Integer> roleActivations : roleActivationChoices) {
                List<TurnDecision> bucket = new ArrayList<>();
                if (!canUnlockBacklineWithPreOd) {
                    MutableBattleState postSwapState = preparePostSwapState(
                            context, state, immutableSwaps, 0, roleActivations);
                    List<List<ActionChoice>> tuples = generateActionTuplesList(
                            simulator, context, options, recipe, state, postSwapState, immutableSwaps,
                            frontAfterSwap, pin, 0, roleActivations);
                    for (List<ActionChoice> actions : tuples) {
                        List<ActionChoice> immutableActions = List.copyOf(actions);
                        int estimatedOdGain = estimateActionOdGain(context, state, immutableActions);
                        for (int preOd : preChoices) {
                            appendDecisionsForPreOd(
                                    simulator, context, state, pin, maxOd, immutableSwaps, immutableActions,
                                    estimatedOdGain, preOd, roleActivations, seen, bucket, maxDecisions);
                            if (bucket.size() >= maxDecisions) {
                                break;
                            }
                        }
                        if (bucket.size() >= maxDecisions) {
                            break;
                        }
                    }
                } else {
                    // 满同步且前置 OD 可解锁后排时，按 preOd 是否大于 0 分别缓存并复用换位后状态与行动元组。
                    MutableBattleState postSwapNoUnlock = null;
                    MutableBattleState postSwapUnlocked = null;
                    List<List<ActionChoice>> tuplesNoUnlock = null;
                    List<List<ActionChoice>> tuplesUnlocked = null;
                    for (int preOd : preChoices) {
                        List<List<ActionChoice>> tuples;
                        if (preOd > 0) {
                            if (tuplesUnlocked == null) {
                                postSwapUnlocked = preparePostSwapState(
                                        context, state, immutableSwaps, 1, roleActivations);
                                tuplesUnlocked = generateActionTuplesList(
                                        simulator, context, options, recipe, state, postSwapUnlocked,
                                        immutableSwaps, frontAfterSwap, pin, 1, roleActivations);
                            }
                            tuples = tuplesUnlocked;
                        } else {
                            if (tuplesNoUnlock == null) {
                                postSwapNoUnlock = preparePostSwapState(
                                        context, state, immutableSwaps, 0, roleActivations);
                                tuplesNoUnlock = generateActionTuplesList(
                                        simulator, context, options, recipe, state, postSwapNoUnlock,
                                        immutableSwaps, frontAfterSwap, pin, 0, roleActivations);
                            }
                            tuples = tuplesNoUnlock;
                        }
                        for (List<ActionChoice> actions : tuples) {
                            List<ActionChoice> immutableActions = List.copyOf(actions);
                            int estimatedOdGain = estimateActionOdGain(context, state, immutableActions);
                            appendDecisionsForPreOd(
                                    simulator, context, state, pin, maxOd, immutableSwaps, immutableActions,
                                    estimatedOdGain, preOd, roleActivations, seen, bucket, maxDecisions);
                            if (bucket.size() >= maxDecisions) {
                                break;
                            }
                        }
                        if (bucket.size() >= maxDecisions) {
                            break;
                        }
                    }
                }
                if (!bucket.isEmpty()) {
                    buckets.add(bucket);
                }
            }
        }

        List<TurnDecision> decisions = new ArrayList<>(Math.min(maxDecisions, Math.max(1, buckets.size())));
        int round = 0;
        boolean added;
        do {
            added = false;
            for (List<TurnDecision> bucket : buckets) {
                if (round < bucket.size()) {
                    decisions.add(bucket.get(round));
                    added = true;
                    if (decisions.size() >= maxDecisions) {
                        return decisions;
                    }
                }
            }
            round++;
        } while (added);

        if (pin != null && decisions.isEmpty()) {
            String turnLabel = pin.resolvedSubTurn() > 0
                    ? pin.turn() + "." + pin.resolvedSubTurn()
                    : String.valueOf(pin.turn());
            throw new IllegalArgumentException("固定回合约束无法合法满足：第 " + turnLabel + " 回合");
        }
        return decisions;
    }

    private static void appendDecisionsForPreOd(
            BattleSimulator simulator,
            BattleContext context,
            BattleRuntimeState state,
            PinnedTurn pin,
            int maxOd,
            List<SwapOp> immutableSwaps,
            List<ActionChoice> immutableActions,
            int estimatedOdGain,
            int preOd,
            List<Integer> roleActivations,
            Set<TurnDecision> seen,
            List<TurnDecision> bucket,
            int maxDecisions
    ) {
        double gaugeAfterPre = state.odGauge() - preOd * 100.0;
        if (gaugeAfterPre < -1e-9) {
            if (pin != null && pin.preOdLevel() != null) {
                throw new IllegalArgumentException("固定回合的前置 OD 等级需要超过当前超越槽余量");
            }
            return;
        }
        double maxGauge = maxOd * 100.0;
        double effectiveGaugeAfterPre = Math.min(gaugeAfterPre, maxGauge);
        List<Integer> postChoices = odChoicesForPost(
                context, state, pin, maxOd, effectiveGaugeAfterPre + estimatedOdGain);
        for (int postOd : postChoices) {
            if (!isDecisionStructureLegal(context, state, immutableSwaps, immutableActions, preOd, postOd, maxOd)) {
                continue;
            }
            TurnDecision decision = new TurnDecision(
                    preOd,
                    immutableSwaps,
                    immutableActions,
                    postOd,
                    roleActivations);
            if (pin != null && pin.postOdLevel() != null && postOd > 0
                    && Math.max(0.0, effectiveGaugeAfterPre) + estimatedOdGain + 1e-9
                    < postOd * 100.0) {
                // 使用模拟器直接校验固定后置 OD，避免启发式估算低估命中或条件 OD 回复。
                try {
                    simulator.stepTurn(context, state, decision);
                } catch (IllegalArgumentException exception) {
                    throw new IllegalArgumentException(
                            "固定回合的后置 OD 等级无法支付: " + postOd, exception);
                }
            }
            if (seen.add(decision)) {
                bucket.add(decision);
            }
            if (bucket.size() >= maxDecisions) {
                break;
            }
        }
    }

    private static List<List<ActionChoice>> generateActionTuplesList(
            BattleSimulator simulator,
            BattleContext context,
            SolveOptions options,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            BattleRuntimeState state,
            MutableBattleState postSwapState,
            List<SwapOp> swaps,
            int[] frontOrder,
            PinnedTurn pin,
            int preOd,
            List<Integer> roleActivations
    ) {
        Map<Integer, PinnedAction> pinnedByMember = new LinkedHashMap<>();
        if (pin != null && pin.actions() != null) {
            for (PinnedAction action : pin.actions()) {
                pinnedByMember.put(action.memberIndex(), action);
            }
        }

        int frontCount = Math.min(BattleRuntimeState.FRONT_SLOTS, context.partySize());
        List<Integer> optionalMembers = new ArrayList<>();
        for (int pos = 0; pos < frontCount; pos++) {
            int memberIndex = frontOrder[pos];
            if (memberIndex < 0 || memberIndex >= context.partySize()) {
                continue;
            }
            if (!pinnedByMember.containsKey(memberIndex)) {
                optionalMembers.add(memberIndex);
            }
        }
        // 将满同步解锁后可从后排行动的成员加入可选行动列表，以支持 4+ 人行动回合。
        for (int pos = frontCount; pos < context.partySize(); pos++) {
            int memberIndex = frontOrder[pos];
            if (memberIndex < 0 || memberIndex >= context.partySize()) {
                continue;
            }
            if (!pinnedByMember.containsKey(memberIndex)
                    && DefaultActionResolver.canActFromBackline(context, postSwapState, memberIndex)) {
                optionalMembers.add(memberIndex);
            }
        }

        List<ActionChoice> mandatory = new ArrayList<>();
        for (PinnedAction action : pinnedByMember.values()) {
            if (!isFrontMember(frontOrder, action.memberIndex(), context.partySize())
                    && !DefaultActionResolver.canActFromBackline(context, postSwapState, action.memberIndex())) {
                return List.of();
            }
            mandatory.add(new ActionChoice(
                    action.memberIndex(),
                    action.skillId(),
                    action.targetIndex(),
                    action.selectedElement(),
                    action.damageLimiterOn()));
        }
        // 可选行动已在候选生成时针对同一状态校验，此处统一预校验固定行动以避免逐元组重复校验。
        for (ActionChoice choice : mandatory) {
            if (simulator.actionResolver().validate(context, postSwapState, choice).isPresent()) {
                return List.of();
            }
        }

        List<List<ActionChoice>> tuples = new ArrayList<>();
        Set<List<ActionChoice>> seen = new HashSet<>();
        boolean hasPinnedActions = !mandatory.isEmpty();

        // 基于换位、前置 OD 解锁与角色能力激活后的状态预计算各可选成员的候选行动。
        Map<Integer, List<ActionChoice>> choicesByMember = new LinkedHashMap<>();
        for (int memberIndex : optionalMembers) {
            choicesByMember.put(memberIndex, candidateActionsForMember(
                    simulator, context, options, recipe, state, postSwapState, memberIndex, frontOrder));
        }

        List<ActionChoice> normalTuple = new ArrayList<>(mandatory);
        for (int memberIndex : optionalMembers) {
            normalTuple.add(normalAction(memberIndex));
        }

        if (!optionalMembers.isEmpty()) {
            // 1. All-top-skills: every member casts its highest-ranked real skill (true 2/3-actor skill turn).
            List<ActionChoice> allTop = new ArrayList<>(mandatory);
            for (int memberIndex : optionalMembers) {
                List<ActionChoice> choices = choicesByMember.get(memberIndex);
                allTop.add(choices.isEmpty()
                        ? normalAction(memberIndex)
                        : choices.getFirst());
            }
            addTuple(tuples, seen, hasPinnedActions ? allTop
                    : orderActionsSupportFirst(allTop, context, recipe), context, hasPinnedActions);

            // 2. Coordinated support + debuff + burst: supports cast buff/zone/OD, others cast debuff/burst.
            List<ActionChoice> coordinated = new ArrayList<>(mandatory);
            for (int memberIndex : optionalMembers) {
                List<ActionChoice> choices = choicesByMember.get(memberIndex);
                if (memberIndex == recipe.mainDpsMemberIndex()) {
                    coordinated.add(pickBurstOrTop(choices, memberIndex, recipe));
                } else {
                    coordinated.add(pickSupportOrTop(context, choices, memberIndex));
                }
            }
            addTuple(tuples, seen, hasPinnedActions ? coordinated
                    : orderActionsSupportFirst(coordinated, context, recipe), context, hasPinnedActions);

            // 3. Support + support + normal (main DPS saves SP while supports/debuffers stack setup).
            List<ActionChoice> setupSave = new ArrayList<>(mandatory);
            for (int memberIndex : optionalMembers) {
                if (memberIndex == recipe.mainDpsMemberIndex()) {
                    setupSave.add(normalAction(memberIndex));
                } else {
                    List<ActionChoice> choices = choicesByMember.get(memberIndex);
                    ActionChoice skill = choices.stream()
                            .filter(c -> c.skillId() != -1)
                            .findFirst()
                            .orElse(normalAction(memberIndex));
                    setupSave.add(skill);
                }
            }
            addTuple(tuples, seen, hasPinnedActions ? setupSave
                    : orderActionsSupportFirst(setupSave, context, recipe), context, hasPinnedActions);

            // 4. All-normal tuple: retained early for SP/OD saving even under tight maxDecisions budgets.
            addTuple(tuples, seen, normalTuple, context, hasPinnedActions);

            // 5. Secondary skill variants on top of allTop (keeps 2-3 actors casting real skills).
            // 当满同步后排解锁导致可选行动人数超过 3 人时，按主输出与核心辅助优先级裁剪组合扩展规模。
            boolean pruneBacklineExpansion = optionalMembers.size() > BattleRuntimeState.FRONT_SLOTS;
            List<Integer> expansionMembers = pruneBacklineExpansion
                    ? prioritizeExpansionMembers(optionalMembers, recipe)
                    : optionalMembers;
            int maxSecondaryMembers = pruneBacklineExpansion
                    ? Math.min(MAX_BACKLINE_EXPANSION_MEMBERS, expansionMembers.size())
                    : expansionMembers.size();
            for (int mIdx = 0; mIdx < maxSecondaryMembers; mIdx++) {
                if (tuples.size() >= MAX_TUPLES_PER_SWAP - 2) {
                    break;
                }
                int memberIndex = expansionMembers.get(mIdx);
                List<ActionChoice> choices = choicesByMember.get(memberIndex);
                int choiceLimit = pruneBacklineExpansion
                        ? Math.min(3, choices.size())
                        : choices.size();
                for (int index = 1; index < choiceLimit; index++) {
                    ActionChoice alt = choices.get(index);
                    if (alt.skillId() == -1) {
                        continue;
                    }
                    List<ActionChoice> variant = replaceMemberAction(allTop, memberIndex, alt);
                    addTuple(tuples, seen, hasPinnedActions ? variant
                            : orderActionsSupportFirst(variant, context, recipe), context, hasPinnedActions);
                    if (tuples.size() >= MAX_TUPLES_PER_SWAP - 2) {
                        break;
                    }
                }
            }

            // 6. 2-actor skill variants (drop one member to normal attack for partial SP saving).
            if (optionalMembers.size() >= 2) {
                for (int memberIndex : expansionMembers) {
                    if (tuples.size() >= MAX_TUPLES_PER_SWAP - 1) {
                        break;
                    }
                    List<ActionChoice> variant = replaceMemberAction(allTop, memberIndex, normalAction(memberIndex));
                    addTuple(tuples, seen, hasPinnedActions ? variant
                            : orderActionsSupportFirst(variant, context, recipe), context, hasPinnedActions);
                }
            }

            // 7. Single-skill variants when budget still permits.
            if (tuples.size() < MAX_TUPLES_PER_SWAP) {
                for (int mIdx = 0; mIdx < maxSecondaryMembers; mIdx++) {
                    int memberIndex = expansionMembers.get(mIdx);
                    List<ActionChoice> choices = choicesByMember.get(memberIndex);
                    for (int index = 0; index < Math.min(2, choices.size()); index++) {
                        ActionChoice alt = choices.get(index);
                        if (alt.skillId() == -1) {
                            continue;
                        }
                        List<ActionChoice> variant = replaceMemberAction(normalTuple, memberIndex, alt);
                        addTuple(tuples, seen, hasPinnedActions ? variant
                                : orderActionsSupportFirst(variant, context, recipe), context, hasPinnedActions);
                        if (tuples.size() >= MAX_TUPLES_PER_SWAP) {
                            return tuples;
                        }
                    }
                }
            }
        } else {
            addTuple(tuples, seen, normalTuple, context, hasPinnedActions);
        }
        return tuples;
    }

    private static void addTuple(
            List<List<ActionChoice>> tuples,
            Set<List<ActionChoice>> seen,
            List<ActionChoice> candidate,
            BattleContext context,
            boolean preserveOrder
    ) {
        List<ActionChoice> canonical = preserveOrder
                ? List.copyOf(candidate)
                : canonicalizeSupportOrder(candidate, context);
        if (seen.add(canonical)) {
            tuples.add(canonical);
        }
    }

    private static ActionChoice normalAction(int memberIndex) {
        return new ActionChoice(memberIndex, -1, BattleRuntimeState.ENEMY_TARGET_INDEX);
    }

    private static List<ActionChoice> replaceMemberAction(
            List<ActionChoice> base,
            int memberIndex,
            ActionChoice replacement
    ) {
        List<ActionChoice> variant = new ArrayList<>(base.size());
        for (ActionChoice action : base) {
            variant.add(action.memberIndex() == memberIndex ? replacement : action);
        }
        return variant;
    }

    private static ActionChoice pickBurstOrTop(
            List<ActionChoice> choices,
            int memberIndex,
            Stage1RecipeAnalyzer.RecipeProfile recipe
    ) {
        return choices.stream()
                .filter(c -> c.skillId() != -1 && recipe.member(memberIndex).findSkill(c.skillId()).burst())
                .findFirst()
                .orElse(choices.isEmpty() ? normalAction(memberIndex) : choices.getFirst());
    }

    private static ActionChoice pickSupportOrTop(
            BattleContext context,
            List<ActionChoice> choices,
            int memberIndex
    ) {
        return choices.stream()
                .filter(choice -> isPureSupportAction(context, choice))
                .findFirst()
                .orElse(choices.isEmpty() ? normalAction(memberIndex) : choices.getFirst());
    }

    private static List<ActionChoice> orderActionsSupportFirst(
            List<ActionChoice> actions,
            BattleContext context,
            Stage1RecipeAnalyzer.RecipeProfile recipe
    ) {
        List<ActionChoice> ordered = new ArrayList<>(actions);
        ordered.sort(Comparator
                .comparingInt((ActionChoice a) -> actionPhasePriority(a, context, recipe))
                .thenComparingInt(ActionChoice::memberIndex)
                .thenComparingInt(ActionChoice::skillId));
        return ordered;
    }

    private static int actionPhasePriority(
            ActionChoice action,
            BattleContext context,
            Stage1RecipeAnalyzer.RecipeProfile recipe
    ) {
        if (action.skillId() == -1) {
            return 3; // Normal attacks last to save or finish.
        }
        if (isPureSupportAction(context, action)) {
            return 0; // Pure buffs / zones / OD skills first so damage hits benefit immediately.
        }
        Stage1RecipeAnalyzer.SkillProfile profile = recipe.member(action.memberIndex()).findSkill(action.skillId());
        if (profile.debuff() || profile.zone()) {
            return 1; // Debuff/zone attacks before pure burst.
        }
        return 2; // Burst / attack skills after setup.
    }

    /**
     * 按主输出优先、其次关键辅助/输出综合权重降序排列可选行动成员，用于 4-6 人回合的组合裁剪。
     */
    private static List<Integer> prioritizeExpansionMembers(
            List<Integer> optionalMembers,
            Stage1RecipeAnalyzer.RecipeProfile recipe
    ) {
        List<Integer> prioritized = new ArrayList<>(optionalMembers);
        prioritized.sort(Comparator
                .comparingInt((Integer m) -> m == recipe.mainDpsMemberIndex() ? 0 : 1)
                .thenComparingDouble((Integer m) -> {
                    Stage1RecipeAnalyzer.MemberProfile profile = recipe.member(m);
                    double maxMilestone = profile.skills().stream()
                            .mapToDouble(Stage1RecipeAnalyzer.SkillProfile::milestoneWeight)
                            .max().orElse(0.0);
                    return -(profile.supportScore() + profile.attackScore() + maxMilestone);
                })
                .thenComparingInt(Integer::intValue));
        return prioritized;
    }

    private static List<ActionChoice> candidateActionsForMember(
            BattleSimulator simulator,
            BattleContext context,
            SolveOptions options,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            BattleRuntimeState state,
            MutableBattleState postSwapState,
            int memberIndex,
            int[] frontOrder
    ) {
        PartyMember member = context.party().get(memberIndex);
        List<Integer> aliveSummonSlots = collectAliveSummonSlots(postSwapState);
        boolean canUseDamageLimiter = hasPartyForceOneDamageStatus(context, postSwapState);
        List<CandidateSkill> skills = new ArrayList<>();
        for (int skillIndex = 0; skillIndex < member.skills().size(); skillIndex++) {
            SkillLoadout loadout = member.skills().get(skillIndex);
            CompiledSkill skill = loadout.skill();
            if (isRedundantEternalOrZone(context, state, skill)) {
                continue;
            }
            if (isWastedOneCountBuff(context, state, skill, options.targetTurns(), recipe)) {
                continue;
            }
            if (!postSwapState.divineMightMode(memberIndex)
                    && !postSwapState.ogreMode(memberIndex)
                    && isSpInfeasibleForBurst(context, recipe, options, state, memberIndex, skill)) {
                continue;
            }
            int targetIndex = targetIndexFor(skill, memberIndex, frontOrder, context, recipe, postSwapState);
            String selectedElement = selectBestReinforcedElement(context, skill);
            ActionChoice action = new ActionChoice(
                    memberIndex, skill.id(), targetIndex, selectedElement, false);
            if (simulator.actionResolver().validate(context, postSwapState, action).isPresent()) {
                continue;
            }
            Stage1RecipeAnalyzer.SkillProfile profile = recipe.member(memberIndex).findSkill(skill.id());
            double utility = profile.milestoneWeight()
                    + (profile.burst() ? 2.0 : 0.0)
                    + (profile.zone() ? 1.5 : 0.0)
                    + (profile.debuff() ? 1.2 : 0.0)
                    + (profile.od() ? 1.0 : 0.0)
                    + (isPureSupportAction(context, action) ? 1.0 : 0.0)
                    + (skill.spCost() == 0 ? 0.8 : 0.0);
            skills.add(new CandidateSkill(action, utility, skill.spCost(), skill));
        }
        skills.sort(Comparator.comparingDouble(CandidateSkill::utility).reversed()
                .thenComparingInt(c -> c.action().skillId()));

        List<ActionChoice> baseCandidates = new ArrayList<>(Math.min(MAX_ACTIONS_PER_MEMBER, skills.size()));
        for (int index = 0; index < Math.min(MAX_ACTIONS_PER_MEMBER, skills.size()); index++) {
            baseCandidates.add(skills.get(index).action());
        }

        // 在主目标默认候选之后补充受控的多敌召唤物目标与伤害值限制（damageLimiterOn=true）候选，避免被多技能列表挤出。
        List<ActionChoice> extraVariants = new ArrayList<>(3);
        if (!aliveSummonSlots.isEmpty()) {
            for (CandidateSkill candidate : skills) {
                if (candidate.skill().targetType() != TargetType.SINGLE) {
                    continue;
                }
                for (int slot : aliveSummonSlots) {
                    int summonTarget = BattleRuntimeState.targetIndexForEnemySlot(slot);
                    if (summonTarget == candidate.action().targetIndex()) {
                        continue;
                    }
                    ActionChoice summonAction = new ActionChoice(
                            memberIndex,
                            candidate.skill().id(),
                            summonTarget,
                            candidate.action().selectedElement(),
                            false);
                    if (simulator.actionResolver().validate(context, postSwapState, summonAction).isEmpty()) {
                        extraVariants.add(summonAction);
                    }
                }
                // 仅针对最高优先级单体敌方技能展开召唤物目标变体，严格控制组合规模。
                if (!extraVariants.isEmpty()) {
                    break;
                }
            }
        }
        if (canUseDamageLimiter) {
            for (CandidateSkill candidate : skills) {
                if (!hasAnyAttackPart(candidate.skill())) {
                    continue;
                }
                ActionChoice limitedAction = new ActionChoice(
                        memberIndex,
                        candidate.skill().id(),
                        candidate.action().targetIndex(),
                        candidate.action().selectedElement(),
                        true);
                if (simulator.actionResolver().validate(context, postSwapState, limitedAction).isEmpty()) {
                    extraVariants.add(limitedAction);
                    // 每名成员最多补充 1 个受控伤害值限制候选。
                    break;
                }
            }
        }

        List<ActionChoice> candidates = new ArrayList<>(baseCandidates.size() + extraVariants.size() + 1);
        if (!baseCandidates.isEmpty()) {
            candidates.add(baseCandidates.getFirst());
            candidates.addAll(extraVariants);
            for (int index = 1; index < baseCandidates.size(); index++) {
                candidates.add(baseCandidates.get(index));
            }
        } else {
            candidates.addAll(extraVariants);
        }
        // Rank real skills AHEAD of normal attack (-1) so greedy/multi-skill tuples pick real skills first.
        ActionChoice normal = normalAction(memberIndex);
        if (simulator.actionResolver().validate(context, postSwapState, normal).isEmpty()) {
            candidates.add(normal);
        }
        return candidates;
    }

    /** 收集当前仍存活的召唤物槽位（slot 1 / slot 2）；无存活召唤物时直接返回不可变空列表。 */
    private static List<Integer> collectAliveSummonSlots(MutableBattleState state) {
        List<Integer> slots = null;
        for (int slot = 1; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (state.enemyAlive(slot)) {
                if (slots == null) {
                    slots = new ArrayList<>(BattleRuntimeState.MAX_ENEMY_SLOTS - 1);
                }
                slots.add(slot);
            }
        }
        return slots == null ? List.of() : slots;
    }

    /** 校验全队任一成员（含前后排）是否持有伤害值限制能力（状态 244000209 或类型 ForceOneDamageByHit）。 */
    private static boolean hasPartyForceOneDamageStatus(
            BattleContext context,
            MutableBattleState state
    ) {
        for (int index = 0; index < state.statusCount(); index++) {
            int target = state.statusTarget(index);
            if (target < 0 || target >= context.partySize()) {
                continue;
            }
            int statusId = state.statusId(index);
            if (statusId == FORCE_ONE_DAMAGE_STATUS_ID) {
                return true;
            }
            if (context.statusCatalog().findById(statusId)
                    .map(status -> "ForceOneDamageByHit".equals(status.type()))
                    .orElse(false)) {
                return true;
            }
        }
        return false;
    }

    private static int targetIndexFor(
            CompiledSkill skill,
            int memberIndex,
            int[] frontOrder,
            BattleContext context,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            MutableBattleState state
    ) {
        TargetType targetType = skill.targetType();
        if (targetType == TargetType.ALLY_SINGLE) {
            int mainDps = recipe.mainDpsMemberIndex();
            if (isFrontMember(frontOrder, mainDps, context.partySize())) {
                return mainDps;
            }
            int bestAttacker = bestFrontAlly(frontOrder, context, recipe, -1);
            return bestAttacker >= 0 ? bestAttacker : memberIndex;
        }
        if (targetType == TargetType.ALLY_SINGLE_WITHOUT_SELF) {
            int mainDps = recipe.mainDpsMemberIndex();
            if (mainDps != memberIndex && isFrontMember(frontOrder, mainDps, context.partySize())) {
                return mainDps;
            }
            int bestOtherFront = bestFrontAlly(frontOrder, context, recipe, memberIndex);
            if (bestOtherFront >= 0) {
                return bestOtherFront;
            }
            for (int other = 0; other < context.partySize(); other++) {
                if (other != memberIndex) {
                    return other;
                }
            }
            return BattleRuntimeState.ENEMY_TARGET_INDEX;
        }
        if (targetType == TargetType.ALLY_ALL || targetType == TargetType.ALLY_FRONT
                || targetType == TargetType.ALLY_ALL_WITHOUT_SELF
                || targetType == TargetType.ALLY_FRONT_WITHOUT_SELF
                || targetType == TargetType.ALLY_SUB
                || targetType == TargetType.BOTH_FRONT_AND_SUB
                || targetType == TargetType.SELF) {
            return memberIndex;
        }
        if (targetType == TargetType.SINGLE && !state.enemyAlive(0)) {
            for (int slot = 1; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
                if (state.enemyAlive(slot)) {
                    return BattleRuntimeState.targetIndexForEnemySlot(slot);
                }
            }
        }
        return BattleRuntimeState.ENEMY_TARGET_INDEX;
    }

    private static int bestFrontAlly(
            int[] frontOrder,
            BattleContext context,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            int excludeMember
    ) {
        int limit = Math.min(BattleRuntimeState.FRONT_SLOTS, context.partySize());
        int best = -1;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int pos = 0; pos < limit; pos++) {
            int candidate = frontOrder[pos];
            if (candidate < 0 || candidate >= context.partySize() || candidate == excludeMember) {
                continue;
            }
            Stage1RecipeAnalyzer.MemberProfile profile = recipe.member(candidate);
            PartyMember member = context.party().get(candidate);
            double score = profile.attackScore() * 10.0 + profile.burstScore() * 5.0
                    + (candidate == recipe.mainDpsMemberIndex() ? 1000.0 : 0.0)
                    + member.stats().str() + member.stats().dex() + member.stats().wis();
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    private static List<List<SwapOp>> generateSwapSequences(
            BattleContext context,
            SolveOptions options,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            BattleRuntimeState state,
            PinnedTurn pin,
            int maxOd
    ) {
        int[] currentOrder = state.order();
        List<List<SwapOp>> sequences = new ArrayList<>();
        if (pin != null && (pin.frontMemberOrder() != null
                || (pin.actions() != null && !pin.actions().isEmpty()))) {
            int[] desiredOrder = desiredOrderForPin(context, state, currentOrder, pin, maxOd);
            List<SwapOp> swaps = minimalSwaps(currentOrder, desiredOrder);
            sequences.add(swaps);
            return sequences;
        }

        sequences.add(List.of());
        int mainDps = recipe.mainDpsMemberIndex();
        int frontCount = Math.min(BattleRuntimeState.FRONT_SLOTS, context.partySize());
        if (options.survivalCheckEnabled()) {
            addSurvivalSwapSequences(sequences, context, state, currentOrder, frontCount, mainDps);
        }
        int mainPos = findPosition(currentOrder, mainDps, context.partySize());
        if (mainPos >= frontCount) {
            int slot = chooseFrontSlotForSwap(currentOrder, Set.of(mainDps), frontCount);
            if (slot >= 0) {
                List<SwapOp> mainSwap = List.of(new SwapOp(slot, mainPos));
                if (!sequences.contains(mainSwap)) {
                    sequences.add(mainSwap);
                }
            }
        }
        List<Integer> backCandidates = new ArrayList<>();
        for (int pos = frontCount; pos < context.partySize(); pos++) {
            int backMember = currentOrder[pos];
            if (backMember >= 0 && backMember != mainDps) {
                backCandidates.add(backMember);
            }
        }
        backCandidates.sort(Comparator
                .comparingDouble((Integer memberIndex) ->
                        recipe.member(memberIndex).skills().stream()
                                .mapToDouble(Stage1RecipeAnalyzer.SkillProfile::milestoneWeight)
                                .max().orElse(0.0)).reversed()
                .thenComparingInt(Integer::intValue));
        for (int memberIndex : backCandidates) {
            int pos = findPosition(currentOrder, memberIndex, context.partySize());
            if (pos < frontCount) {
                continue;
            }
            for (int slot = 0; slot < frontCount; slot++) {
                if (currentOrder[slot] == mainDps) {
                    continue;
                }
                List<SwapOp> swaps = List.of(new SwapOp(slot, pos));
                if (!sequences.contains(swaps)) {
                    sequences.add(swaps);
                }
                if (sequences.size() >= 8) {
                    return sequences;
                }
            }
        }
        return sequences;
    }

    /**
     * 在开启存活校验时补充生存换位候选：将前排已破盾（DP<=0）或 DP 最低的成员
     * 与后排 DP 最高的存活成员互换（单步或最多 2~3 步将所有破盾前排换下），防止前排硬吃伤害阵亡。
     */
    private static void addSurvivalSwapSequences(
            List<List<SwapOp>> sequences,
            BattleContext context,
            BattleRuntimeState state,
            int[] currentOrder,
            int frontCount,
            int mainDps
    ) {
        int partySize = context.partySize();
        // 先检查前排是否存在危险成员（DP<=0 或 DP < maxDp*25%）；健康时零分配直接返回，避免稀释搜索预算。
        List<Integer> brokenFrontPositions = null;
        int lowestDangerFrontPos = -1;
        double lowestDangerDp = Double.POSITIVE_INFINITY;
        for (int slot = 0; slot < frontCount; slot++) {
            int member = currentOrder[slot];
            if (member < 0 || member >= partySize) {
                continue;
            }
            double dp = state.dp(member);
            double maxDp = context.party().get(member).stats().maxDp();
            if (dp <= 0.0) {
                if (brokenFrontPositions == null) {
                    brokenFrontPositions = new ArrayList<>(frontCount);
                }
                brokenFrontPositions.add(slot);
            } else if (maxDp > 0.0 && dp < maxDp * 0.25 && dp < lowestDangerDp) {
                lowestDangerDp = dp;
                lowestDangerFrontPos = slot;
            }
        }
        if (brokenFrontPositions == null && lowestDangerFrontPos < 0) {
            return;
        }

        List<Integer> healthyBackPositions = new ArrayList<>();
        for (int pos = frontCount; pos < partySize; pos++) {
            int member = currentOrder[pos];
            if (member >= 0 && member < partySize && state.hp(member) > 0.0 && state.dp(member) > 0.0) {
                healthyBackPositions.add(pos);
            }
        }
        if (healthyBackPositions.isEmpty()) {
            return;
        }
        healthyBackPositions.sort(Comparator
                .comparingDouble((Integer pos) -> state.dp(currentOrder[pos])).reversed()
                .thenComparingInt(Integer::intValue));
        int healthiestBackPos = healthyBackPositions.getFirst();

        if (brokenFrontPositions != null) {
            // 优先将破盾位与最健康后排互换；多个前排同时破盾时补充一键换下的组合。
            for (int slot : brokenFrontPositions) {
                List<SwapOp> swap = List.of(new SwapOp(slot, healthiestBackPos));
                if (!sequences.contains(swap)) {
                    sequences.add(swap);
                }
            }
            int pairCount = Math.min(brokenFrontPositions.size(), healthyBackPositions.size());
            if (pairCount >= 2) {
                List<SwapOp> multiSwap = new ArrayList<>(pairCount);
                for (int i = 0; i < pairCount; i++) {
                    multiSwap.add(new SwapOp(brokenFrontPositions.get(i), healthyBackPositions.get(i)));
                }
                List<SwapOp> immutableMulti = List.copyOf(multiSwap);
                if (!sequences.contains(immutableMulti)) {
                    sequences.add(immutableMulti);
                }
            }
        } else if (state.dp(currentOrder[healthiestBackPos]) > lowestDangerDp) {
            // 前排有成员低于 25% DP 时补充一个预防性轮换候选（优先避免换下主输出）。
            int swapOutPos = lowestDangerFrontPos;
            if (currentOrder[swapOutPos] == mainDps) {
                double secondLowest = Double.POSITIVE_INFINITY;
                for (int slot = 0; slot < frontCount; slot++) {
                    int member = currentOrder[slot];
                    if (slot != lowestDangerFrontPos && member >= 0 && member < partySize) {
                        double dp = state.dp(member);
                        double maxDp = context.party().get(member).stats().maxDp();
                        if (maxDp > 0.0 && dp < maxDp * 0.25 && dp < secondLowest
                                && dp < state.dp(currentOrder[healthiestBackPos])) {
                            secondLowest = dp;
                            swapOutPos = slot;
                        }
                    }
                }
            }
            List<SwapOp> defensiveSwap = List.of(new SwapOp(swapOutPos, healthiestBackPos));
            if (!sequences.contains(defensiveSwap)) {
                sequences.add(defensiveSwap);
            }
        }
    }

    private static int[] desiredOrderForPin(
            BattleContext context,
            BattleRuntimeState state,
            int[] currentOrder,
            PinnedTurn pin,
            int maxOd
    ) {
        int partySize = context.partySize();
        int frontCount = Math.min(BattleRuntimeState.FRONT_SLOTS, partySize);
        int effectivePreOd = pin.preOdLevel() != null
                ? pin.preOdLevel()
                : Math.min(maxOd, (int) Math.floor((state.odGauge() + 1e-9) / 100.0));
        int[] desired = currentOrder.clone();
        Set<Integer> requiredFront = new HashSet<>();
        if (pin.frontMemberOrder() != null) {
            boolean[] placed = new boolean[partySize];
            for (int index = 0; index < pin.frontMemberOrder().size(); index++) {
                int memberIndex = pin.frontMemberOrder().get(index);
                if (memberIndex < 0 || memberIndex >= partySize) {
                    throw new IllegalArgumentException("固定前排包含越界的角色索引: " + memberIndex);
                }
                if (!requiredFront.add(memberIndex)) {
                    throw new IllegalArgumentException("固定前排角色索引重复: " + memberIndex);
                }
                desired[index] = memberIndex;
                placed[memberIndex] = true;
            }
            int cursor = pin.frontMemberOrder().size();
            for (int pos = 0; pos < partySize && cursor < frontCount; pos++) {
                int candidate = currentOrder[pos];
                if (candidate >= 0 && candidate < partySize && !placed[candidate]) {
                    desired[cursor++] = candidate;
                    placed[candidate] = true;
                }
            }
            int backCursor = frontCount;
            for (int pos = 0; pos < partySize; pos++) {
                int candidate = currentOrder[pos];
                if (candidate >= 0 && candidate < partySize && !placed[candidate]) {
                    if (backCursor < partySize) {
                        desired[backCursor++] = candidate;
                    }
                }
            }
            if (backCursor < partySize) {
                for (int memberIndex = 0; memberIndex < partySize; memberIndex++) {
                    if (!placed[memberIndex]) {
                        desired[backCursor++] = memberIndex;
                    }
                }
            }
        } else if (pin.actions() != null) {
            for (PinnedAction action : pin.actions()) {
                int memberIndex = action.memberIndex();
                if (memberIndex < 0 || memberIndex >= partySize) {
                    throw new IllegalArgumentException("固定行动包含越界的角色索引: " + memberIndex);
                }
                if (isFrontMember(desired, memberIndex, partySize)) {
                    continue;
                }
                // 满同步且前置 OD 或当前状态允许后排行动时，允许留在后排而不强行换入前排。
                if (canActFromBacklineAfterPreOd(context, state, memberIndex, effectivePreOd)) {
                    continue;
                }
                int slot = chooseFrontSlotForSwap(desired, requiredFront, frontCount);
                if (slot < 0) {
                    throw new IllegalArgumentException("固定行动无法将角色换入前排: " + memberIndex);
                }
                int backPos = findPosition(desired, memberIndex, partySize);
                if (backPos < frontCount) {
                    throw new IllegalArgumentException("固定行动角色不在合法后排位置: " + memberIndex);
                }
                int temp = desired[slot];
                desired[slot] = desired[backPos];
                desired[backPos] = temp;
                requiredFront.add(memberIndex);
            }
        }
        if (pin.actions() != null) {
            for (PinnedAction action : pin.actions()) {
                if (!isFrontMember(desired, action.memberIndex(), partySize)
                        && !canActFromBacklineAfterPreOd(context, state, action.memberIndex(), effectivePreOd)) {
                    throw new IllegalArgumentException("固定行动角色未位于固定前排: " + action.memberIndex());
                }
            }
        }
        return desired;
    }

    private static int chooseFrontSlotForSwap(int[] order, Set<Integer> protectedMembers, int frontCount) {
        for (int slot = 0; slot < frontCount; slot++) {
            if (!protectedMembers.contains(order[slot])) {
                return slot;
            }
        }
        return -1;
    }

    private static int lowestUtilityFrontMember(
            BattleContext context,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            BattleRuntimeState state,
            int frontCount
    ) {
        int bestPos = -1;
        double lowest = Double.POSITIVE_INFINITY;
        for (int pos = 0; pos < frontCount; pos++) {
            int memberIndex = state.order(pos);
            if (memberIndex < 0 || memberIndex >= context.partySize()) {
                continue;
            }
            double utility = recipe.member(memberIndex).attackScore()
                    + recipe.member(memberIndex).supportScore()
                    + (memberIndex == recipe.mainDpsMemberIndex() ? 100.0 : 0.0);
            if (utility < lowest) {
                lowest = utility;
                bestPos = pos;
            }
        }
        return bestPos;
    }

    /**
     * 计算从当前站位到目标站位的最小换位序列。
     */
    public static List<SwapOp> minimalSwaps(int[] currentOrder, int[] targetOrder) {
        if (currentOrder.length != targetOrder.length) {
            throw new IllegalArgumentException("换位前后的站位长度不一致");
        }
        int[] working = currentOrder.clone();
        List<SwapOp> swaps = new ArrayList<>();
        for (int pos = 0; pos < working.length; pos++) {
            if (working[pos] == targetOrder[pos]) {
                continue;
            }
            int other = -1;
            for (int index = pos + 1; index < working.length; index++) {
                if (working[index] == targetOrder[pos]) {
                    other = index;
                    break;
                }
            }
            if (other < 0) {
                throw new IllegalArgumentException("目标站位与当前站位成员不一致");
            }
            int temp = working[pos];
            working[pos] = working[other];
            working[other] = temp;
            swaps.add(new SwapOp(pos, other));
        }
        return swaps;
    }

    private static int[] applySwaps(int[] order, List<SwapOp> swaps) {
        int[] result = order.clone();
        for (SwapOp swap : swaps) {
            int temp = result[swap.posA()];
            result[swap.posA()] = result[swap.posB()];
            result[swap.posB()] = temp;
        }
        return result;
    }

    private static List<Integer> odChoicesForPre(
            BattleContext context,
            BattleRuntimeState state,
            PinnedTurn pin,
            int maxOd
    ) {
        if (pin != null && pin.preOdLevel() != null) {
            int level = pin.preOdLevel();
            if (level > maxOd || state.odGauge() + 1e-9 < level * 100.0) {
                throw new IllegalArgumentException("固定回合的前置 OD 等级无法支付: " + level);
            }
            return List.of(level);
        }
        List<Integer> choices = new ArrayList<>();
        choices.add(0);
        int affordable = Math.min(maxOd, (int) Math.floor((state.odGauge() + 1e-9) / 100.0));
        if (affordable > 0) {
            choices.add(affordable);
            if (affordable > 2) {
                choices.add(2);
                choices.add(1);
            } else if (affordable == 2) {
                choices.add(1);
            }
        }
        return choices.stream().distinct().toList();
    }

    private static List<Integer> odChoicesForPost(
            BattleContext context,
            BattleRuntimeState state,
            PinnedTurn pin,
            int maxOd,
            double estimatedGauge
    ) {
        if (pin != null && pin.postOdLevel() != null) {
            int level = pin.postOdLevel();
            if (level > maxOd) {
                throw new IllegalArgumentException("固定回合的后置 OD 等级越界: " + level);
            }
            return List.of(level);
        }
        double clampedEstimated = Math.min(maxOd * 100.0, estimatedGauge);
        if (clampedEstimated + 1e-9 < 100.0) {
            return List.of(0);
        }
        int affordable = Math.min(maxOd, (int) Math.floor((clampedEstimated + 1e-9) / 100.0));
        List<Integer> choices = new ArrayList<>(3);
        choices.add(0);
        if (affordable > 0) {
            choices.add(affordable);
            if (affordable > 1) {
                choices.add(1);
            }
        }
        return choices.stream().distinct().toList();
    }

    private static boolean isDecisionStructureLegal(
            BattleContext context,
            BattleRuntimeState state,
            List<SwapOp> swaps,
            List<ActionChoice> actions,
            int preOd,
            int postOd,
            int maxOd
    ) {
        if (preOd < 0 || preOd > maxOd || postOd < 0 || postOd > maxOd) {
            return false;
        }
        for (SwapOp swap : swaps) {
            if (swap == null || swap.posA() < 0 || swap.posA() >= BattleRuntimeState.PARTY_SLOTS
                    || swap.posB() < 0 || swap.posB() >= BattleRuntimeState.PARTY_SLOTS
                    || swap.posA() == swap.posB()) {
                return false;
            }
            if (swap.posA() >= BattleRuntimeState.FRONT_SLOTS && swap.posB() >= BattleRuntimeState.FRONT_SLOTS) {
                return false;
            }
        }
        int[] orderAfter = applySwaps(state.order(), swaps);
        Set<Integer> actors = new HashSet<>();
        for (ActionChoice action : actions) {
            if (action == null || !actors.add(action.memberIndex())) {
                return false;
            }
            if (!isFrontMember(orderAfter, action.memberIndex(), context.partySize())
                    && !canActFromBacklineAfterPreOd(context, state, action.memberIndex(), preOd)) {
                return false;
            }
            if (action.skillId() == -1 && !BattleRuntimeState.isEnemyTarget(action.targetIndex())) {
                return false;
            }
        }
        return true;
    }

    /**
     * 判断成员在执行前置 OD 后是否获准从后排行动。
     */
    private static boolean canActFromBacklineAfterPreOd(
            BattleContext context,
            BattleRuntimeState state,
            int memberIndex,
            int preOd
    ) {
        return context.isSynchroMember(memberIndex)
                && state.synchroGauge() >= SynchroConfig.MAX_GAUGE - 1e-9
                && (state.synchroBacklineActionUnlocked()
                || (preOd > 0 && state.turnKind() != TurnKind.OD));
    }

    /**
     * 构造应用换位、条件性后排解锁与角色能力激活后的可变状态快照。
     */
    private static MutableBattleState preparePostSwapState(
            BattleContext context,
            BattleRuntimeState state,
            List<SwapOp> swaps,
            int preOd,
            List<Integer> roleActivations
    ) {
        MutableBattleState postSwapState = state.toMutable();
        for (SwapOp swap : swaps) {
            postSwapState.swapOrder(swap.posA(), swap.posB());
        }
        if (preOd > 0
                && state.turnKind() != TurnKind.OD
                && context.synchro().isActive()
                && state.synchroGauge() >= SynchroConfig.MAX_GAUGE - 1e-9) {
            postSwapState.setSynchroBacklineActionUnlocked(true);
        }
        for (int memberIndex : roleActivations) {
            int styleId = context.party().get(memberIndex).styleId();
            if (styleId == MTSUKISHIRO08_STYLE_ID) {
                postSwapState.setDivineMightMode(memberIndex, true);
            } else if (styleId == STEZUKA03_STYLE_ID) {
                postSwapState.setOgreMode(memberIndex, true);
            } else if (isAllOutAttackStyle(styleId)) {
                postSwapState.setAllOutAttackUsed(true);
            }
        }
        return postSwapState;
    }

    /** 判断样式是否具备 P5R 总攻击角色能力。 */
    private static boolean isAllOutAttackStyle(int styleId) {
        return styleId == EMAB03_STYLE_ID || styleId == EMAC03_STYLE_ID || styleId == EMAD03_STYLE_ID;
    }

    /**
     * 生成当前回合的角色能力激活候选列表，固定回合下执行严格合法性校验。
     */
    private static List<List<Integer>> roleActivationChoices(
            BattleContext context,
            BattleRuntimeState state,
            PinnedTurn pin
    ) {
        if (pin != null) {
            List<Integer> pinned = pin.roleAbilityActivations();
            for (int memberIndex : pinned) {
                if (memberIndex < 0 || memberIndex >= context.partySize()) {
                    throw new IllegalArgumentException("固定回合的角色能力激活成员索引越界: " + memberIndex);
                }
                int styleId = context.party().get(memberIndex).styleId();
                if (styleId == MTSUKISHIRO08_STYLE_ID) {
                    if (state.divineMightMode(memberIndex)) {
                        throw new IllegalArgumentException("固定回合的成员已处于神威状态: " + memberIndex);
                    }
                    if (state.token(memberIndex) < DIVINE_MIGHT_REQUIRED_TOKEN) {
                        throw new IllegalArgumentException("固定回合的成员 Token 不足，无法激活神威: " + memberIndex);
                    }
                } else if (styleId == STEZUKA03_STYLE_ID) {
                    if (state.ogreMode(memberIndex)) {
                        throw new IllegalArgumentException("固定回合的成员已处于鬼神状态: " + memberIndex);
                    }
                    if (state.ogreRecoil(memberIndex)) {
                        throw new IllegalArgumentException("固定回合的成员正处于鬼神反噬状态，无法激活鬼神: " + memberIndex);
                    }
                } else if (isAllOutAttackStyle(styleId)) {
                    if (!state.allOutAttackAvailable()) {
                        throw new IllegalArgumentException("固定回合的总攻击尚未满足发动条件: " + memberIndex);
                    }
                    if (state.allOutAttackUsed()) {
                        throw new IllegalArgumentException("固定回合的总攻击本场战斗已发动过: " + memberIndex);
                    }
                } else {
                    throw new IllegalArgumentException("固定回合的成员不具备支持的角色能力: " + memberIndex);
                }
            }
            return List.of(pinned);
        }
        List<Integer> eligible = new ArrayList<>();
        boolean allOutAttackAdded = false;
        for (int i = 0; i < context.partySize(); i++) {
            int styleId = context.party().get(i).styleId();
            if (styleId == MTSUKISHIRO08_STYLE_ID
                    && !state.divineMightMode(i)
                    && state.token(i) >= DIVINE_MIGHT_REQUIRED_TOKEN) {
                eligible.add(i);
            } else if (styleId == STEZUKA03_STYLE_ID
                    && !state.ogreMode(i)
                    && !state.ogreRecoil(i)) {
                eligible.add(i);
            } else if (!allOutAttackAdded
                    && isAllOutAttackStyle(styleId)
                    && state.allOutAttackAvailable()
                    && !state.allOutAttackUsed()) {
                eligible.add(i);
                allOutAttackAdded = true;
            }
        }
        if (eligible.isEmpty()) {
            return List.of(List.of());
        }
        if (eligible.size() == 1) {
            return List.of(List.copyOf(eligible), List.of());
        }
        List<List<Integer>> choices = new ArrayList<>(eligible.size() + 2);
        choices.add(List.copyOf(eligible));
        for (int memberIndex : eligible) {
            choices.add(List.of(memberIndex));
        }
        choices.add(List.of());
        return List.copyOf(choices);
    }

    /**
     * 为沉浸模式技能选取对当前敌方弱点加成最高的属性；无匹配时回退至首个属性或空串。
     */
    private static String selectBestReinforcedElement(BattleContext context, CompiledSkill skill) {
        Map<String, Double> bonuses = context.enemy().resistances().elementWeaknessBonus();
        List<CompiledSkillPart> parts = new ArrayList<>(skill.preEffects().size() + skill.postEffects().size());
        parts.addAll(skill.preEffects());
        parts.addAll(skill.postEffects());
        for (CompiledSkillPart part : parts) {
            if (!(part.primitive() instanceof EffectPrimitive.ResourceGaugeBuff gauge)
                    || !"ReinforcedMode".equalsIgnoreCase(gauge.gaugeKey())) {
                continue;
            }
            String firstElement = "";
            String bestElement = "";
            double bestBonus = Double.NEGATIVE_INFINITY;
            for (String raw : part.elements()) {
                if (raw == null) {
                    continue;
                }
                String element = raw.trim();
                if (element.isEmpty()) {
                    continue;
                }
                if (firstElement.isEmpty()) {
                    firstElement = element;
                }
                double bonus = lookupElementWeaknessBonus(bonuses, element);
                if (bonus > bestBonus) {
                    bestBonus = bonus;
                    bestElement = element;
                }
            }
            return bestElement.isEmpty() ? firstElement : bestElement;
        }
        return "";
    }

    private static double lookupElementWeaknessBonus(Map<String, Double> bonuses, String element) {
        Double exact = bonuses.get(element);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, Double> entry : bonuses.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(element)) {
                return entry.getValue();
            }
        }
        return 0.0;
    }

    private static PinnedTurn findPin(SolveOptions options, int turnNumber, int subTurn) {
        for (PinnedTurn pin : options.pinnedTurns()) {
            if (pin.turn() == turnNumber && pin.resolvedSubTurn() == subTurn) {
                return pin;
            }
        }
        return null;
    }

    private static boolean isFrontMember(int[] order, int memberIndex, int partySize) {
        int limit = Math.min(BattleRuntimeState.FRONT_SLOTS, partySize);
        for (int pos = 0; pos < limit; pos++) {
            if (order[pos] == memberIndex) {
                return true;
            }
        }
        return false;
    }

    private static int findPosition(int[] order, int memberIndex, int partySize) {
        for (int pos = 0; pos < Math.min(order.length, partySize); pos++) {
            if (order[pos] == memberIndex) {
                return pos;
            }
        }
        return -1;
    }

    private static int maxOdLevel(BattleContext context) {
        return context.mode() == com.hbr.planner.model.BattleMode.EX ? 5 : 3;
    }

    static int estimateActionOdGain(
            BattleContext context,
            BattleRuntimeState state,
            List<ActionChoice> actions
    ) {
        double gain = 0.0;
        for (ActionChoice action : actions) {
            if (action == null) {
                continue;
            }
            if (action.skillId() == -1) {
                // Conservative normal-attack hit OD estimate (actual simulator adds per-hit OD).
                gain += 2.5;
                continue;
            }
            PartyMember member = context.party().get(action.memberIndex());
            CompiledSkill skill = findSkill(member, action.skillId());
            if (skill == null) {
                continue;
            }
            gain += estimateSkillOdGain(skill, 0);
        }
        return (int) Math.min(300.0, Math.floor(gain + 1e-9));
    }

    private static double estimateSkillOdGain(CompiledSkill skill, int depth) {
        double gain = 0.0;
        // Conservative hit-based OD gain for enemy-targeting attack skills.
        boolean hasEnemyAttack = false;
        for (CompiledSkillPart part : skill.attackParts()) {
            if (isEnemyTargetType(part.targetType())) {
                hasEnemyAttack = true;
                break;
            }
        }
        if (hasEnemyAttack) {
            int hitCount = Math.max(1, skill.hitCount());
            gain += hitCount * 2.5;
        }
        // 直接按 preEffects -> postEffects 顺序累加，消除临时 ArrayList 分配。
        for (CompiledSkillPart part : skill.preEffects()) {
            gain += skillPartOdGain(part, depth);
        }
        for (CompiledSkillPart part : skill.postEffects()) {
            gain += skillPartOdGain(part, depth);
        }
        return gain;
    }

    private static double skillPartOdGain(CompiledSkillPart part, int depth) {
        if (part.primitive() instanceof EffectPrimitive.ModifyOverDrive mod
                && "POINT_UP".equals(mod.mode().name())
                && (part.cond() == null || part.cond().isBlank())
                && !part.power().isEmpty()
                && part.power().getFirst() != null
                && Double.isFinite(part.power().getFirst())) {
            return Math.max(0.0, part.power().getFirst() * 100.0);
        }
        if (depth < 2 && part.primitive() instanceof EffectPrimitive.SkillFormControl
                && part.branches() != null && !part.branches().isEmpty()) {
            double minBranch = Double.POSITIVE_INFINITY;
            for (CompiledSkill branch : part.branches()) {
                if (branch != null) {
                    minBranch = Math.min(minBranch, estimateSkillOdGain(branch, depth + 1));
                }
            }
            return Double.isFinite(minBranch) ? minBranch : 0.0;
        }
        return 0.0;
    }

    private static boolean isEnemyTargetType(TargetType targetType) {
        if (targetType == null) {
            return true;
        }
        return switch (targetType) {
            case ALLY_SINGLE, ALLY_SINGLE_WITHOUT_SELF, ALLY_ALL, ALLY_FRONT,
                    ALLY_ALL_WITHOUT_SELF, ALLY_FRONT_WITHOUT_SELF, ALLY_SUB,
                    BOTH_FRONT_AND_SUB, SELF -> false;
            default -> true;
        };
    }

    private static boolean hasAnyAttackPart(CompiledSkill skill) {
        return hasAnyAttackPart(skill, 0);
    }

    private static boolean hasAnyAttackPart(CompiledSkill skill, int depth) {
        if (skill == null) {
            return false;
        }
        if (!skill.attackParts().isEmpty()) {
            return true;
        }
        if (depth >= 2) {
            return false;
        }
        for (CompiledSkillPart part : skill.preEffects()) {
            if (part.primitive() instanceof EffectPrimitive.SkillFormControl
                    && part.branches() != null) {
                for (CompiledSkill branch : part.branches()) {
                    if (hasAnyAttackPart(branch, depth + 1)) {
                        return true;
                    }
                }
            }
        }
        for (CompiledSkillPart part : skill.postEffects()) {
            if (part.primitive() instanceof EffectPrimitive.SkillFormControl
                    && part.branches() != null) {
                for (CompiledSkill branch : part.branches()) {
                    if (hasAnyAttackPart(branch, depth + 1)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static List<CompiledSkillPart> collectEffectiveParts(CompiledSkill skill, int depth) {
        List<CompiledSkillPart> parts = new ArrayList<>();
        if (skill == null) {
            return parts;
        }
        for (CompiledSkillPart part : skill.preEffects()) {
            parts.add(part);
            if (depth < 2 && part.primitive() instanceof EffectPrimitive.SkillFormControl
                    && part.branches() != null) {
                for (CompiledSkill branch : part.branches()) {
                    parts.addAll(collectEffectiveParts(branch, depth + 1));
                }
            }
        }
        for (CompiledSkillPart part : skill.postEffects()) {
            parts.add(part);
            if (depth < 2 && part.primitive() instanceof EffectPrimitive.SkillFormControl
                    && part.branches() != null) {
                for (CompiledSkill branch : part.branches()) {
                    parts.addAll(collectEffectiveParts(branch, depth + 1));
                }
            }
        }
        return parts;
    }

    /**
     * 返回用于转置去重的规范状态键；后排成员顺序会被排序归一化。
     */
    /** 线程局部复用的 long 打包缓冲，用于覆盖表排序键规范化。 */
    private static final ThreadLocal<long[]> OVERRIDE_KEY_BUFFER =
            ThreadLocal.withInitial(() -> new long[16]);

    public static String canonicalTranspositionKey(BattleRuntimeState state) {
        int partySize = state.partySize();
        int backlineStart = Math.min(BattleRuntimeState.FRONT_SLOTS, partySize);
        // 队伍最多 6 人，后排至多 3 个位置，直接用局部标量排序，零数组分配。
        int b0 = backlineStart < partySize ? state.order(backlineStart) : -1;
        int b1 = backlineStart + 1 < partySize ? state.order(backlineStart + 1) : -1;
        int b2 = backlineStart + 2 < partySize ? state.order(backlineStart + 2) : -1;
        if (b0 > b1) { int t = b0; b0 = b1; b1 = t; }
        if (b1 > b2) { int t = b1; b1 = b2; b2 = t; }
        if (b0 > b1) { int t = b0; b0 = b1; b1 = t; }

        StringBuilder builder = new StringBuilder(512);
        builder.append(state.turn()).append('|').append(state.subTurn()).append('|')
                .append(state.turnKind()).append('|').append('[');
        for (int i = 0; i < partySize; i++) {
            if (i > 0) builder.append(", ");
            builder.append(state.sp(i));
        }
        builder.append(']').append('|').append('[');
        for (int i = 0; i < partySize; i++) {
            if (i > 0) builder.append(", ");
            builder.append(state.ep(i));
        }
        builder.append(']').append('|').append('[');
        for (int i = 0; i < partySize; i++) {
            if (i > 0) builder.append(", ");
            builder.append(state.dp(i));
        }
        builder.append(']').append('|').append('[');
        for (int i = 0; i < partySize; i++) {
            if (i > 0) builder.append(", ");
            builder.append(state.hp(i));
        }
        builder.append(']').append('|').append('[');
        for (int i = 0; i < partySize; i++) {
            if (i > 0) builder.append(", ");
            builder.append(state.token(i));
        }
        builder.append(']').append('|').append('[');
        for (int i = 0; i < BattleRuntimeState.PARTY_SLOTS; i++) {
            if (i > 0) builder.append(", ");
            int orderedValue;
            if (i < backlineStart || i >= partySize) {
                orderedValue = state.order(i);
            } else {
                int offset = i - backlineStart;
                orderedValue = offset == 0 ? b0 : (offset == 1 ? b1 : b2);
            }
            builder.append(orderedValue);
        }
        builder.append(']').append('|').append('[');
        int skillUseLength = state.skillUseLength();
        for (int i = 0; i < skillUseLength; i++) {
            if (i > 0) builder.append(", ");
            builder.append(state.skillUse(i));
        }
        builder.append(']').append('|')
                .append(state.odGauge()).append('|')
                .append(state.activeOdLevel()).append('|')
                .append(state.odTurnsRemaining()).append('|')
                .append(state.pendingOdCount()).append('|')
                .append(state.extraTurnMask()).append('|')
                .append(state.suspendedNormalTurn()).append('|')
                .append(state.barIndex()).append('|')
                .append(state.enemyDp()).append('|')
                .append(state.enemyHp()).append('|')
                .append(state.breakRate()).append('|')
                .append(state.broken()).append('|')
                .append(state.elementShieldRemaining()).append('|').append('[');
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (slot > 0) builder.append(", ");
            builder.append(state.enemyBreakDownTurn(slot));
        }
        builder.append(']').append('|').append('[');
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (slot > 0) builder.append(", ");
            builder.append(state.enemyChargeStep(slot));
        }
        int statusCount = state.statusCount();
        builder.append(']').append('|').append(statusCount).append('|');
        for (int index = 0; index < statusCount; index++) {
            builder.append(state.statusId(index)).append(':')
                    .append(state.statusValue(index)).append(':')
                    .append(state.statusRemaining(index)).append(':')
                    .append(state.statusOwner(index)).append(':')
                    .append(state.statusTarget(index)).append(':')
                    .append(state.statusIsPassive(index) ? 1 : 0).append(':')
                    .append(state.statusExitCond(index)).append(',');
        }
        builder.append('|').append(state.totalDamage()).append('|').append(state.maxSingleDamage());
        int overrideCount = state.skillFormOverrideCount();
        builder.append('|').append(state.ogreModeMask())
                .append('|').append(state.ogreRecoilMask())
                .append('|').append(state.allOutAttackAvailable())
                .append('|').append(state.allOutAttackUsed())
                .append('|').append('[');
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (slot > 0) builder.append(", ");
            builder.append(state.enemyCountdownTurn(slot));
        }
        builder.append(']').append('|').append(overrideCount);
        if (overrideCount > 0) {
            long[] packed = OVERRIDE_KEY_BUFFER.get();
            if (packed.length < overrideCount) {
                packed = Arrays.copyOf(packed, Math.max(overrideCount, packed.length * 2));
                OVERRIDE_KEY_BUFFER.set(packed);
            }
            for (int index = 0; index < overrideCount; index++) {
                long key = state.skillFormOverrideKeyAt(index);
                long value = state.skillFormOverrideValueAt(index) & 0xffffffffL;
                packed[index] = (key << 32) | value;
            }
            Arrays.sort(packed, 0, overrideCount);
            for (int index = 0; index < overrideCount; index++) {
                builder.append('|').append(packed[index] >> 32).append(':').append(packed[index] & 0xffffffffL);
            }
        }
        return builder.toString();
    }

    /**
     * 对独立辅助行动按角色索引升序规范化。
     */
    public static List<ActionChoice> canonicalizeSupportOrder(List<ActionChoice> actions) {
        return actions.stream()
                .sorted(Comparator.comparingInt(ActionChoice::memberIndex)
                        .thenComparingInt(ActionChoice::skillId))
                .toList();
    }

    /**
     * 仅重排独立纯辅助行动，非辅助行动保持原始相对位置。
     */
    public static List<ActionChoice> canonicalizeSupportOrder(List<ActionChoice> actions, BattleContext context) {
        List<ActionChoice> supports = actions.stream()
                .filter(action -> isPureSupportAction(context, action))
                .sorted(Comparator.comparingInt(ActionChoice::memberIndex)
                        .thenComparingInt(ActionChoice::skillId))
                .collect(Collectors.toList());
        List<ActionChoice> result = new ArrayList<>(actions.size());
        int supportCursor = 0;
        for (ActionChoice action : actions) {
            if (isPureSupportAction(context, action)) {
                result.add(supports.get(supportCursor++));
            } else {
                result.add(action);
            }
        }
        return result;
    }

    /**
     * 判断行动是否是不依赖结算顺序的纯辅助技能。
     */
    public static boolean isPureSupportAction(BattleContext context, ActionChoice action) {
        if (action.skillId() == -1) {
            return false;
        }
        PartyMember member = context.party().get(action.memberIndex());
        CompiledSkill skill = findSkill(member, action.skillId());
        if (skill == null || hasAnyAttackPart(skill)) {
            return false;
        }
        return anyEffectivePartMatches(skill, 0, PartMatchKind.SUPPORT);
    }

    /** 有效部位匹配种类，配合无分配递归遍历替代 collectEffectiveParts + stream。 */
    private enum PartMatchKind {
        SUPPORT,
        ZONE,
        ETERNAL_DEBUFF
    }

    /** 与 collectEffectiveParts 相同的 DFS 顺序遍历（preEffects 及分支 -> postEffects 及分支），命中即短路。 */
    private static boolean anyEffectivePartMatches(CompiledSkill skill, int depth, PartMatchKind kind) {
        if (skill == null) {
            return false;
        }
        if (anyListPartMatches(skill.preEffects(), depth, kind)) {
            return true;
        }
        return anyListPartMatches(skill.postEffects(), depth, kind);
    }

    private static boolean anyListPartMatches(List<CompiledSkillPart> parts, int depth, PartMatchKind kind) {
        for (CompiledSkillPart part : parts) {
            boolean hit = switch (kind) {
                case SUPPORT -> isSupportPart(part);
                case ZONE -> part.primitive() instanceof EffectPrimitive.ZoneEffect;
                case ETERNAL_DEBUFF -> isEternalDebuffPart(part);
            };
            if (hit) {
                return true;
            }
            if (depth < 2 && part.primitive() instanceof EffectPrimitive.SkillFormControl
                    && part.branches() != null) {
                for (CompiledSkill branch : part.branches()) {
                    if (anyEffectivePartMatches(branch, depth + 1, kind)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isSupportPart(CompiledSkillPart part) {
        EffectPrimitive primitive = part.primitive();
        return primitive instanceof EffectPrimitive.AttackModifier
                || primitive instanceof EffectPrimitive.DefenseModifier
                || primitive instanceof EffectPrimitive.CriticalModifier
                || primitive instanceof EffectPrimitive.MindEyeModifier
                || primitive instanceof EffectPrimitive.ZoneEffect
                || primitive instanceof EffectPrimitive.FunnelEffect
                || primitive instanceof EffectPrimitive.ModifySp
                || primitive instanceof EffectPrimitive.ModifyOverDrive
                || primitive instanceof EffectPrimitive.AdditionalTurnEffect
                || primitive instanceof EffectPrimitive.StatParamModifier;
    }

    /**
     * 判断技能是否为纯永久减益或纯领域技能，且相同效果已在场。
     */
    public static boolean isRedundantEternalOrZone(
            BattleContext context,
            BattleRuntimeState state,
            CompiledSkill skill
    ) {
        if (skill == null || hasAnyAttackPart(skill)) {
            return false;
        }
        boolean pureZone = anyEffectivePartMatches(skill, 0, PartMatchKind.ZONE);
        boolean pureEternalDebuff = isPureEternalDebuff(skill);
        boolean containsEternalDebuff = pureZone || anyEffectivePartMatches(skill, 0, PartMatchKind.ETERNAL_DEBUFF);
        if (!pureZone && !pureEternalDebuff && !containsEternalDebuff) {
            return false;
        }
        Set<Integer> targetStatusIds = pureZone
                ? zoneStatusIds(context, skill)
                : statusIdsForSkill(context, skill);
        if (targetStatusIds.isEmpty()) {
            return false;
        }
        int activeCount = state.statusCount();
        for (int index = 0; index < activeCount; index++) {
            int activeId = state.statusId(index);
            if (!targetStatusIds.contains(activeId)) {
                continue;
            }
            if (pureZone) {
                return true;
            }
            int exitCond = state.statusExitCond(index);
            if (exitCond == EffectExitCond.ETERNAL.ordinal()
                    || exitCond == EffectExitCond.NONE.ordinal()) {
                return true;
            }
        }
        return false;
    }

    private static Set<Integer> zoneStatusIds(BattleContext context, CompiledSkill skill) {
        Set<Integer> ids = new HashSet<>();
        List<CompiledSkillPart> parts = new ArrayList<>();
        parts.addAll(skill.preEffects());
        parts.addAll(skill.postEffects());
        for (CompiledSkillPart part : parts) {
            if (!(part.primitive() instanceof EffectPrimitive.ZoneEffect)) {
                continue;
            }
            if (part.specialStatusLabels() != null) {
                for (String label : part.specialStatusLabels()) {
                    context.statusCatalog().findByLabel(label)
                            .ifPresent(status -> ids.add(status.id()));
                }
            }
            if (ids.isEmpty()) {
                context.statusCatalog().findByType("Zone")
                        .stream().findFirst().ifPresent(status -> ids.add(status.id()));
            }
        }
        return ids;
    }

    /**
     * 判断没有上下文目录时，永久减益或领域技能是否已经冗余。
     */
    public static boolean isRedundantEternalOrZone(BattleRuntimeState state, CompiledSkill skill) {
        if (skill == null || hasAnyAttackPart(skill)) {
            return false;
        }
        boolean pureZone = anyEffectivePartMatches(skill, 0, PartMatchKind.ZONE);
        if (pureZone) {
            return true;
        }
        return isPureEternalDebuff(skill)
                || anyEffectivePartMatches(skill, 0, PartMatchKind.ETERNAL_DEBUFF);
    }

    private static Set<Integer> statusIdsForSkill(BattleContext context, CompiledSkill skill) {
        Set<Integer> ids = new HashSet<>();
        List<CompiledSkillPart> parts = new ArrayList<>();
        parts.addAll(skill.preEffects());
        parts.addAll(skill.attackParts());
        parts.addAll(skill.postEffects());
        for (CompiledSkillPart part : parts) {
            if (!isEternalDebuffPart(part) && !(part.primitive() instanceof EffectPrimitive.ZoneEffect)) {
                continue;
            }
            Set<Integer> partIds = new HashSet<>();
            if (part.specialStatusLabels() != null) {
                for (String label : part.specialStatusLabels()) {
                    context.statusCatalog().findByLabel(label)
                            .ifPresent(status -> partIds.add(status.id()));
                }
            }
            if (partIds.isEmpty()) {
                String fallbackType = fallbackStatusType(part.primitive());
                if (fallbackType != null) {
                    context.statusCatalog().findByLabel("SpecialStatus." + fallbackType)
                            .ifPresent(status -> partIds.add(status.id()));
                    context.statusCatalog().findByType(fallbackType)
                            .stream().findFirst().ifPresent(status -> partIds.add(status.id()));
                }
            }
            if (!partIds.isEmpty()) {
                ids.addAll(partIds);
            }
        }
        return ids;
    }

    private static String fallbackStatusType(EffectPrimitive primitive) {
        if (primitive instanceof EffectPrimitive.ZoneEffect) {
            return null;
        }
        if (primitive instanceof EffectPrimitive.DefenseModifier defenseModifier) {
            return defenseModifier.mode().name().contains("DOWN") ? "DefenseDown" : "DefenseUp";
        }
        if (primitive instanceof EffectPrimitive.WeaknessAndResistModifier resistModifier) {
            return switch (resistModifier.mode()) {
                case RESIST_DOWN -> "ResistDown";
                case RESIST_DOWN_OVERWRITE -> "ResistDownOverwrite";
                case RESIST_DOWN_GIMMICK -> "ResistDownGimmick";
                case FRAGILE -> "Fragile";
                case RESIST_UP -> "ResistUp";
                default -> resistModifier.mode().name();
            };
        }
        if (primitive instanceof EffectPrimitive.AttackModifier attackModifier) {
            return attackModifier.mode().name().contains("DOWN") ? "AttackDown" : "AttackUp";
        }
        return null;
    }

    private static boolean isPureZone(CompiledSkill skill) {
        return anyEffectivePartMatches(skill, 0, PartMatchKind.ZONE);
    }

    /** 递归评估纯永久减益：返回 -1 表示不满足，0 表示满足但无减益，1 表示满足且含减益。 */
    private static int evalPureEternalDebuffList(List<CompiledSkillPart> parts, int depth) {
        int acc = 0;
        for (CompiledSkillPart part : parts) {
            EffectPrimitive primitive = part.primitive();
            boolean hasDebuffPrimitive = isDebuffPrimitive(primitive);
            if ((isBuffPrimitive(primitive) && !hasDebuffPrimitive)
                    || (primitive instanceof EffectPrimitive.ZoneEffect)
                    || primitive instanceof EffectPrimitive.HealDp
                    || primitive instanceof EffectPrimitive.ModifySp
                    || primitive instanceof EffectPrimitive.ModifyOverDrive) {
                return -1;
            }
            int cur = 0;
            if (hasDebuffPrimitive) {
                if (!isEternalLifecycle(part)) {
                    return -1;
                }
                cur = 1;
            }
            if (depth < 2 && primitive instanceof EffectPrimitive.SkillFormControl
                    && part.branches() != null) {
                for (CompiledSkill branch : part.branches()) {
                    if (branch == null) {
                        continue;
                    }
                    int branchAcc = evalPureEternalDebuffList(branch.preEffects(), depth + 1);
                    if (branchAcc < 0) {
                        return -1;
                    }
                    int branchPost = evalPureEternalDebuffList(branch.postEffects(), depth + 1);
                    if (branchPost < 0) {
                        return -1;
                    }
                    cur |= (branchAcc | branchPost);
                }
            }
            acc |= cur;
        }
        return acc;
    }

    private static boolean isPureEternalDebuff(CompiledSkill skill) {
        if (skill == null) {
            return false;
        }
        int pre = evalPureEternalDebuffList(skill.preEffects(), 0);
        if (pre < 0) {
            return false;
        }
        int post = evalPureEternalDebuffList(skill.postEffects(), 0);
        return post >= 0 && ((pre | post) & 1) != 0;
    }

    private static boolean isEternalDebuffPart(CompiledSkillPart part) {
        return isDebuffPrimitive(part.primitive()) && isEternalLifecycle(part);
    }

    private static boolean isEternalLifecycle(CompiledSkillPart part) {
        return part.lifecycle() != null
                && (part.lifecycle().exitCond() == EffectExitCond.ETERNAL
                || (part.lifecycle().exitCond() == EffectExitCond.NONE
                && part.lifecycle().limitType() == EffectLimitType.INF));
    }

    private static boolean isDebuffPrimitive(EffectPrimitive primitive) {
        if (primitive instanceof EffectPrimitive.StatusAilment
                || primitive instanceof EffectPrimitive.DispelEffect
                || primitive instanceof EffectPrimitive.WeaknessAndResistModifier) {
            return true;
        }
        if (primitive instanceof EffectPrimitive.DefenseModifier defenseModifier) {
            return defenseModifier.mode() == com.hbr.planner.model.ir.DefenseModMode.DEFENSE_DOWN;
        }
        if (primitive instanceof EffectPrimitive.AttackModifier attackModifier) {
            return attackModifier.mode() == com.hbr.planner.model.ir.AttackModMode.ATTACK_DOWN
                    || attackModifier.mode() == com.hbr.planner.model.ir.AttackModMode.AEGIS_CHAIN_ATTACK_DOWN;
        }
        return false;
    }

    /**
     * 判断纯一次性自身增益在剩余时间内是否必然浪费。
     */
    public static boolean isWastedOneCountBuff(
            BattleRuntimeState state,
            CompiledSkill skill,
            int targetTurns
    ) {
        if (skill == null || hasAnyAttackPart(skill) || !isPureOneCountBuff(skill)) {
            return false;
        }
        return state.turn() + 1 >= targetTurns;
    }

    /**
     * 判断纯一次性自身增益是否处于浪费状态，并考虑辅助角色剩余攻击能力。
     */
    public static boolean isWastedOneCountBuff(
            BattleContext context,
            BattleRuntimeState state,
            CompiledSkill skill,
            int targetTurns,
            Stage1RecipeAnalyzer.RecipeProfile recipe
    ) {
        if (skill == null || hasAnyAttackPart(skill) || !isPureOneCountBuff(skill)) {
            return false;
        }
        if (state.turn() + 1 >= targetTurns) {
            return true;
        }
        int memberIndex = findOwnerOfSkill(context, skill.id());
        if (memberIndex < 0) {
            return false;
        }
        if (skill.targetType() != TargetType.SELF) {
            // Ally-targeted buffs (ALLY_SINGLE / ALLY_SINGLE_WITHOUT_SELF / ALLY_FRONT / ALLY_ALL)
            // empower other members such as the main DPS and must not be pruned just because the caster
            // has no attack skills.
            return false;
        }
        if (memberIndex == recipe.mainDpsMemberIndex()) {
            return false;
        }
        return recipe.member(memberIndex).skills().stream().noneMatch(Stage1RecipeAnalyzer.SkillProfile::attack);
    }

    private static boolean isPureOneCountBuff(CompiledSkill skill) {
        if (skill == null) {
            return false;
        }
        int pre = evalPureOneCountBuffList(skill.preEffects(), 0);
        if (pre < 0) {
            return false;
        }
        int post = evalPureOneCountBuffList(skill.postEffects(), 0);
        return post >= 0 && ((pre | post) & 1) != 0;
    }

    /** 递归评估纯一次性增益：返回 -1 表示不满足，0 表示满足但无增益，1 表示满足且含一次性增益。 */
    private static int evalPureOneCountBuffList(List<CompiledSkillPart> parts, int depth) {
        int acc = 0;
        for (CompiledSkillPart part : parts) {
            EffectPrimitive primitive = part.primitive();
            if (primitive instanceof EffectPrimitive.StatusAilment
                    || primitive instanceof EffectPrimitive.ZoneEffect
                    || primitive instanceof EffectPrimitive.ModifySp
                    || primitive instanceof EffectPrimitive.ModifyOverDrive
                    || primitive instanceof EffectPrimitive.AdditionalTurnEffect) {
                return -1;
            }
            int cur = 0;
            if (isBuffPrimitive(primitive)) {
                if (!isOneCountLifecycle(part)) {
                    return -1;
                }
                cur = 1;
            }
            if (depth < 2 && primitive instanceof EffectPrimitive.SkillFormControl
                    && part.branches() != null) {
                for (CompiledSkill branch : part.branches()) {
                    if (branch == null) {
                        continue;
                    }
                    int branchPre = evalPureOneCountBuffList(branch.preEffects(), depth + 1);
                    if (branchPre < 0) {
                        return -1;
                    }
                    int branchPost = evalPureOneCountBuffList(branch.postEffects(), depth + 1);
                    if (branchPost < 0) {
                        return -1;
                    }
                    cur |= (branchPre | branchPost);
                }
            }
            acc |= cur;
        }
        return acc;
    }

    private static boolean isOneCountLifecycle(CompiledSkillPart part) {
        if (part.lifecycle() == null) {
            return false;
        }
        if (part.lifecycle().exitCond() == EffectExitCond.ONE_SHOT) {
            return true;
        }
        return part.lifecycle().exitCond() == EffectExitCond.COUNT
                && !part.lifecycle().exitVal().isEmpty()
                && part.lifecycle().exitVal().getFirst() != null
                && part.lifecycle().exitVal().getFirst() <= 1;
    }

    private static boolean isBuffPrimitive(EffectPrimitive primitive) {
        return primitive instanceof EffectPrimitive.AttackModifier
                || primitive instanceof EffectPrimitive.DefenseModifier
                || primitive instanceof EffectPrimitive.CriticalModifier
                || primitive instanceof EffectPrimitive.MindEyeModifier
                || primitive instanceof EffectPrimitive.ChargeModifier
                || primitive instanceof EffectPrimitive.FunnelEffect
                || primitive instanceof EffectPrimitive.WeaknessAndResistModifier
                || primitive instanceof EffectPrimitive.TokenEffect
                || primitive instanceof EffectPrimitive.ResourceGaugeBuff
                || primitive instanceof EffectPrimitive.StatParamModifier
                || primitive instanceof EffectPrimitive.BuffDebuffAmplifier;
    }

    /**
     * 判断非爆发 SP 花费是否会让主输出在目标回合前无法攒够爆发技能消耗。
     */
    public static boolean isSpInfeasibleForBurst(
            BattleContext context,
            Stage1RecipeAnalyzer.RecipeProfile recipe,
            SolveOptions options,
            BattleRuntimeState state,
            int memberIndex,
            CompiledSkill skill
    ) {
        if (skill == null || skill.spCost() <= 0 || memberIndex != recipe.mainDpsMemberIndex()) {
            return false;
        }
        Stage1RecipeAnalyzer.SkillProfile profile = recipe.member(memberIndex).findSkill(skill.id());
        if (profile.burst()) {
            return false;
        }
        int burstCost = (int) Math.ceil(recipe.estimatedBurstSpCost());
        if (burstCost <= 0 || state.sp(memberIndex) >= burstCost) {
            return false;
        }
        int remainingTurns = Math.max(0, options.targetTurns() - (state.turn() + 1));
        int recoverable = state.sp(memberIndex) - skill.spCost()
                + remainingTurns * context.config().spRecoveryPerTurn();
        return recoverable < burstCost;
    }

    /**
     * 判断状态是否违反存活约束（DP 与 HP 同时归零）；兼容旧版单参签名，默认不开启零破盾校验。
     */
    public static boolean isSurvivalViolated(BattleRuntimeState state) {
        return isSurvivalViolated(state, false);
    }

    /**
     * 判断状态是否违反存活约束；{@code noBreakCheckEnabled} 为 {@code true} 时，任意成员 DP 归零即判违规。
     */
    public static boolean isSurvivalViolated(BattleRuntimeState state, boolean noBreakCheckEnabled) {
        for (int memberIndex = 0; memberIndex < state.partySize(); memberIndex++) {
            double dp = state.dp(memberIndex);
            if (noBreakCheckEnabled && dp <= 0.0) {
                return true;
            }
            if (dp <= 0.0 && state.hp(memberIndex) <= 0.0) {
                return true;
            }
        }
        return false;
    }

    private static CompiledSkill findSkill(PartyMember member, int skillId) {
        for (SkillLoadout loadout : member.skills()) {
            if (loadout.skill().id() == skillId) {
                return loadout.skill();
            }
        }
        return null;
    }

    private static int findOwnerOfSkill(BattleContext context, int skillId) {
        for (int memberIndex = 0; memberIndex < context.partySize(); memberIndex++) {
            if (findSkill(context.party().get(memberIndex), skillId) != null) {
                return memberIndex;
            }
        }
        return -1;
    }

    private record CandidateSkill(ActionChoice action, double utility, int spCost, CompiledSkill skill) {
    }
}
