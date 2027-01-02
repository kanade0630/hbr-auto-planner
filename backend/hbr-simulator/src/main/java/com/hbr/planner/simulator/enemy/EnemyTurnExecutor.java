package com.hbr.planner.simulator.enemy;

import com.hbr.planner.core.incoming.DefenseBiasType;
import com.hbr.planner.core.incoming.IncomingDamageCalculator;
import com.hbr.planner.core.incoming.IncomingDamageRequest;
import com.hbr.planner.core.incoming.IncomingDamageResult;
import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.model.ir.ChargeModMode;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.PassiveTriggerSupport;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.SynchroConfig;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.StatusEngine;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import com.hbr.planner.simulator.status.IncomingDefenseProfile;
import java.util.ArrayList;
import java.util.List;

/**
 * 完整敌方回合执行器。
 *
 * <p>执行顺序：
 * <ol>
 *   <li>敌方回合开始：调用 {@link StatusEngine#onEnemyTurnStart} 并触发我方 {@link EffectTiming#ON_ENEMY_TURN_START} 被动；</li>
 *   <li>逐槽位（0..{@link BattleRuntimeState#MAX_ENEMY_SLOTS}-1）行动：跳过阵亡或破盾倒地槽位 →
 *       解析阶段 {@code phaseGroup} → 按游标/{@code once}/条件/权重确定性选择行动条目 →
 *       依次结算 {@code preEffects}、{@code attackParts}（含防御辅助、受击伤害与受击回 OD）、{@code postEffects}；</li>
 *   <li>敌方回合结束前递减各槽位 {@code enemyBreakDownTurns}（下限 0），随后交由调用方触发 {@code onEnemyTurnEnd}。</li>
 * </ol>
 */
public final class EnemyTurnExecutor {

    /** 无状态且线程安全的 DSL 条件求值器。 */
    private static final BattleDslEvaluator DSL_EVALUATOR = new BattleDslEvaluator();

    /** 空加防百分比列表，避免无额外加防时分配。 */
    private static final List<Double> EMPTY_DEF_LIST = List.of();

    /** 浮点比较容差。 */
    private static final double EPS = 1e-9;

    /** 敌方倍率归一化阈值：compiled enemies.json 存百分比（50~650），score_attack 覆写存倍率（0.3~5.0）。 */
    private static final double ATK_RATE_PERCENT_THRESHOLD = 10.0;

    /** 魔王恐惧状态编号（SpecialStatus.FearOfDevil），持有期间敌方跳过行动。 */
    private static final int FEAR_OF_DEVIL_STATUS_ID = 244000185;

    /** 受击获得 Token 状态编号（SpecialStatus.TokenSetByAttacked），每次受击技能命中后叠加对应层数。 */
    private static final int TOKEN_SET_BY_ATTACKED_STATUS_ID = 244000094;

    private EnemyTurnExecutor() {
    }

    /**
     * 执行完整敌方回合（不含回合结束后的 {@code onEnemyTurnEnd} 与回合号推进）。
     */
    public static void executeEnemyTurn(
            BattleContext ctx,
            MutableBattleState st,
            StatusEngine statusEngine,
            DefaultStatusEngine defaultStatusEngine,
            EffectApplier effectApplier,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        // 1. 敌方回合开始生命周期
        if (defaultStatusEngine != null) {
            defaultStatusEngine.onEnemyTurnStart(ctx, st);
        } else {
            statusEngine.onEnemyTurnStart(ctx, st);
        }
        triggerEnemyTurnStartPassives(ctx, st, effectApplier, currentTurnKind, log);

        // 2. 逐敌方槽位执行行动
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (!st.enemyAlive(slot)) {
                continue;
            }
            EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(slot));
            if (EnemyBarController.isEnemyDefeated(enemySetup, st, slot)) {
                continue;
            }
            int breakDownTurn = st.enemyBreakDownTurn(slot);
            if (breakDownTurn > 0) {
                log.add(new TurnEventLog(
                        "ENEMY_BREAK_DOWN",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "敌方槽位 " + slot + " 处于破盾倒地状态，跳过行动（剩余 " + breakDownTurn + " 回合）"));
                continue;
            }
            if (hasFearOfDevil(ctx, st, slot)) {
                log.add(new TurnEventLog(
                        "ENEMY_ACTION_RESTRICTED",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "敌方槽位 " + slot + " 处于魔王恐惧状态，跳过本回合行动"));
                continue;
            }
            executeSlotAction(ctx, st, slot, enemySetup, defaultStatusEngine, effectApplier, currentTurnKind, log);
        }

        // 3. 回合末递减所有槽位破盾倒地计数与敌方倒计时（下限 0）
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            int remaining = st.enemyBreakDownTurn(slot);
            if (remaining > 0) {
                st.setEnemyBreakDownTurn(slot, remaining - 1);
                if (remaining == 1) {
                    st.setAllOutAttackAvailable(false);
                    // 脱离倒下回合时清除该敌方槽位上的超倒下（SuperBreakDown）状态以恢复破坏率上限。
                    int targetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
                    StatusCatalog catalog = ctx.statusCatalog();
                    for (int i = st.statusCount() - 1; i >= 0; i--) {
                        if (st.statusTarget(i) != targetIndex) {
                            continue;
                        }
                        SpecialStatusIr ir = catalog.rawById(st.statusId(i));
                        if (ir != null && "SuperBreakDown".equals(ir.type())) {
                            st.removeStatus(i);
                        }
                    }
                }
            }
            int countdown = st.enemyCountdownTurn(slot);
            if (countdown > 0) {
                st.setEnemyCountdownTurn(slot, countdown - 1);
                if (countdown == 1 && log != null) {
                    log.add(new TurnEventLog(
                            "ENEMY_COUNTDOWN_END",
                            st.turn(),
                            st.subTurn(),
                            currentTurnKind,
                            "敌方槽位 " + slot + " 倒计时归零"));
                }
            }
        }
    }

    /** 判断指定敌方槽位是否持有魔王恐惧（FearOfDevil）状态。 */
    private static boolean hasFearOfDevil(BattleContext ctx, MutableBattleState st, int slot) {
        int targetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
        StatusCatalog catalog = ctx.statusCatalog();
        int count = st.statusCount();
        for (int i = 0; i < count; i++) {
            if (st.statusTarget(i) != targetIndex) {
                continue;
            }
            int statusId = st.statusId(i);
            if (statusId == FEAR_OF_DEVIL_STATUS_ID) {
                return true;
            }
            SpecialStatusIr ir = catalog.rawById(statusId);
            if (ir != null && "FearOfDevil".equals(ir.type())) {
                return true;
            }
        }
        return false;
    }

    /** 触发我方 {@link EffectTiming#ON_ENEMY_TURN_START} 被动。 */
    private static void triggerEnemyTurnStartPassives(
            BattleContext ctx,
            MutableBattleState st,
            EffectApplier effectApplier,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        int partySize = ctx.partySize();
        for (int memberIndex = 0; memberIndex < partySize; memberIndex++) {
            PartyMember member = ctx.party().get(memberIndex);
            List<CompiledPassive> rawPassives = member.passives();
            if (rawPassives.isEmpty()) {
                continue;
            }
            // 先做零分配快筛，避免无 ON_ENEMY_TURN_START 被动时触发 activePassives 的 List/Map 分配。
            boolean hasEnemyTurnStart = false;
            for (int i = 0; i < rawPassives.size(); i++) {
                var p = rawPassives.get(i);
                if (p != null && p.timing() == EffectTiming.ON_ENEMY_TURN_START) {
                    hasEnemyTurnStart = true;
                    break;
                }
            }
            if (!hasEnemyTurnStart) {
                continue;
            }
            var passives = PassiveTriggerSupport.activePassives(member);
            if (passives.isEmpty()) {
                continue;
            }
            for (var passive : passives) {
                if (passive.timing() != EffectTiming.ON_ENEMY_TURN_START) {
                    continue;
                }
                String condition = passive.condition();
                if (condition != null && !condition.isBlank()) {
                    BattleDslState dslState = DslStateAdapter.toDslState(ctx, st, member.index());
                    if (!DSL_EVALUATOR.evaluate(condition, dslState)) {
                        continue;
                    }
                }
                PassiveTriggerSupport.applyPassiveParts(
                        ctx, st, effectApplier, member, passive, EffectTiming.ON_ENEMY_TURN_START, log);
                log.add(new TurnEventLog(
                        "PASSIVE_TRIGGER",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "触发敌方回合开始被动: 成员 " + member.index() + ", 被动 " + passive.id()));
            }
        }
    }

    /** 执行单个敌方槽位的行动模式选择与技能结算。 */
    private static void executeSlotAction(
            BattleContext ctx,
            MutableBattleState st,
            int slot,
            EnemySetup enemySetup,
            DefaultStatusEngine defaultStatusEngine,
            EffectApplier effectApplier,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        List<EnemyPatternEntryIr> pattern = enemySetup.pattern();
        List<CompiledSkill> skills = enemySetup.skills();
        if (pattern.isEmpty() || skills.isEmpty()) {
            return;
        }
        String phaseGroup = resolveEffectivePhaseGroup(enemySetup, st, slot, pattern);
        int enemyTargetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
        int selectedIndex = selectPatternEntry(ctx, st, slot, pattern, phaseGroup, enemyTargetIndex);
        if (selectedIndex < 0) {
            return;
        }
        EnemyPatternEntryIr entry = pattern.get(selectedIndex);
        st.setEnemyPatternCursor(slot, entry.order());
        if (entry.once() && selectedIndex < Long.SIZE) {
            st.setEnemyOncePatternMask(slot, st.enemyOncePatternMask(slot) | (1L << selectedIndex));
        }

        boolean consumeChargeOnAttack = entry.condition() != null
                && entry.condition().contains("IsEnemyCharge");
        for (Integer skillId : entry.skillIds()) {
            if (skillId == null) {
                continue;
            }
            CompiledSkill skill = findEnemySkill(skills, skillId);
            if (skill == null) {
                continue;
            }
            boolean hasAttack = !skill.attackParts().isEmpty();
            // 仅当技能包含单体效果或单体攻击部位时解析单体目标，避免纯群体技能无谓扫描挑衅。
            int primarySingleTarget = skillNeedsSingleTarget(skill)
                    ? resolvePrimarySingleTarget(ctx, st, defaultStatusEngine)
                    : -1;
            applyEffectList(
                    ctx, st, slot, enemySetup, enemyTargetIndex, skill, skill.preEffects(),
                    primarySingleTarget, defaultStatusEngine, effectApplier, currentTurnKind, log);
            if (hasAttack && ctx.incomingDamageMode() != IncomingDamageMode.DISABLED) {
                executeAttackParts(
                        ctx, st, slot, enemySetup, skill, primarySingleTarget,
                        defaultStatusEngine, currentTurnKind, log);
            }
            applyEffectList(
                    ctx, st, slot, enemySetup, enemyTargetIndex, skill, skill.postEffects(),
                    primarySingleTarget, defaultStatusEngine, effectApplier, currentTurnKind, log);
            // 仅当由蓄力条件触发的攻击技能完成后清除蓄力状态，避免影响同回合非蓄力技能或下一回合重新蓄力。
            if (consumeChargeOnAttack && hasAttack) {
                clearEnemyChargeStatus(ctx.statusCatalog(), st, enemyTargetIndex);
            }
        }
    }

    /** 解析实际匹配模式条目的 {@code phaseGroup}（兼容血条标签被覆写为敌人标签的场景）。 */
    private static String resolveEffectivePhaseGroup(
            EnemySetup enemySetup, MutableBattleState st, int slot, List<EnemyPatternEntryIr> pattern) {
        String candidate = EnemyBarController.resolvePhaseGroup(enemySetup, st, slot);
        if (!candidate.isEmpty()) {
            for (int i = 0; i < pattern.size(); i++) {
                EnemyPatternEntryIr entry = pattern.get(i);
                if (entry != null && candidate.equals(entry.phaseGroup())) {
                    return candidate;
                }
            }
        }
        for (int i = 0; i < pattern.size(); i++) {
            EnemyPatternEntryIr entry = pattern.get(i);
            if (entry != null && entry.phaseGroup() != null && !entry.phaseGroup().isBlank()) {
                return entry.phaseGroup();
            }
        }
        return candidate;
    }

    /**
     * 确定性选择当前阶段下一条可执行行动模式条目：
     * 优先取 {@code order > cursor} 的最小 {@code order}；若无则回绕到最小可用 {@code order}。
     * 同一 {@code order} 内取最高 {@code weight}（平手取最小模式列表索引）。
     */
    private static int selectPatternEntry(
            BattleContext ctx,
            MutableBattleState st,
            int slot,
            List<EnemyPatternEntryIr> pattern,
            String phaseGroup,
            int enemyTargetIndex) {
        int cursor = st.enemyPatternCursor(slot);
        long onceMask = st.enemyOncePatternMask(slot);
        BattleDslState dslState = null;

        int forwardIndex = -1;
        int forwardOrder = Integer.MAX_VALUE;
        int forwardWeight = Integer.MIN_VALUE;

        int wrapIndex = -1;
        int wrapOrder = Integer.MAX_VALUE;
        int wrapWeight = Integer.MIN_VALUE;

        int size = pattern.size();
        for (int index = 0; index < size; index++) {
            EnemyPatternEntryIr entry = pattern.get(index);
            if (entry == null || entry.preemptive()) {
                continue;
            }
            if (!phaseGroup.isEmpty() && !phaseGroup.equals(entry.phaseGroup())) {
                continue;
            }
            if (entry.once() && index < Long.SIZE && (onceMask & (1L << index)) != 0L) {
                continue;
            }
            String condition = entry.condition();
            if (condition != null && !condition.isBlank()) {
                if (dslState == null) {
                    dslState = DslStateAdapter.toDslState(ctx, st, enemyTargetIndex);
                }
                if (!DSL_EVALUATOR.evaluate(condition, dslState)) {
                    continue;
                }
            }
            int order = entry.order();
            int weight = entry.weight();
            if (order > cursor) {
                if (forwardIndex < 0
                        || order < forwardOrder
                        || (order == forwardOrder && weight > forwardWeight)) {
                    forwardIndex = index;
                    forwardOrder = order;
                    forwardWeight = weight;
                }
            }
            if (wrapIndex < 0
                    || order < wrapOrder
                    || (order == wrapOrder && weight > wrapWeight)) {
                wrapIndex = index;
                wrapOrder = order;
                wrapWeight = weight;
            }
        }
        return forwardIndex >= 0 ? forwardIndex : wrapIndex;
    }

    /** 结算敌方技能前置或后置效果部位。 */
    private static void applyEffectList(
            BattleContext ctx,
            MutableBattleState st,
            int slot,
            EnemySetup enemySetup,
            int enemyTargetIndex,
            CompiledSkill skill,
            List<CompiledSkillPart> parts,
            int primarySingleTarget,
            DefaultStatusEngine defaultStatusEngine,
            EffectApplier effectApplier,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        if (parts.isEmpty()) {
            return;
        }
        for (CompiledSkillPart part : parts) {
            if (part == null) {
                continue;
            }
            if (!part.cond().isBlank()
                    && !DSL_EVALUATOR.evaluate(part.cond(), DslStateAdapter.toDslState(ctx, st, enemyTargetIndex))) {
                continue;
            }
            EffectPrimitive primitive = part.primitive();
            if (primitive instanceof EffectPrimitive.ChargeModifier chargeMod
                    && chargeMod.mode() == ChargeModMode.CHARGE_STEP) {
                int step = Math.max(0, (int) Math.round(firstPower(part)));
                st.setEnemyChargeStep(slot, step);
                continue;
            }
            if (primitive instanceof EffectPrimitive.EnemyShieldAndSummon gimmick) {
                if (gimmick.mode() == EnemyGimmickMode.SUMMON) {
                    int aliveBefore = st.aliveEnemyCount();
                    EffectSource summonSource = new EffectSource(
                            enemyTargetIndex, skill.id(), 1, enemyTargetIndex, EffectTiming.ON_ENEMY_TURN_START, false);
                    effectApplier.applyPart(ctx, st, summonSource, part, log);
                    int summonedCount = st.aliveEnemyCount() - aliveBefore;
                    if (summonedCount > 0) {
                        log.add(new TurnEventLog(
                                "ENEMY_SUMMON",
                                st.turn(),
                                st.subTurn(),
                                currentTurnKind,
                                "敌方回合召唤: 槽位 " + slot + ", 技能 " + skill.id() + ", 新增子体数 " + summonedCount));
                    }
                    continue;
                }
                if (gimmick.mode() == EnemyGimmickMode.REVIVE_ESHIELD) {
                    if (enemySetup.elementShield() != null) {
                        st.setEnemyElementShieldRemaining(slot, enemySetup.elementShield().elements().size());
                    }
                    continue;
                }
            }
            if (primitive instanceof EffectPrimitive.ModifyOverDrive modifyOd
                    && modifyOd.mode() == OdModifyMode.POINT_DOWN) {
                double power = firstPower(part);
                if (power > 0.0) {
                    st.setOdGauge(Math.max(0.0, st.odGauge() - power * 100.0));
                }
                continue;
            }
            if (primitive instanceof EffectPrimitive.HealDp healDp) {
                applyEnemyHealDp(ctx, st, slot, enemySetup, part, healDp.mode().name());
                continue;
            }

            TargetType targetType = part.targetType();
            if (targetType == TargetType.SELF) {
                EffectSource selfSource = new EffectSource(
                        enemyTargetIndex, skill.id(), 1, enemyTargetIndex, EffectTiming.ON_ENEMY_TURN_START, false);
                effectApplier.applyPart(ctx, st, selfSource, part, log);
                continue;
            }
            if (targetType == TargetType.ALL) {
                CompiledSkillPart singlePlayerPart = copyWithTargetType(part, TargetType.ALLY_SINGLE);
                int frontSlots = Math.min(BattleRuntimeState.FRONT_SLOTS, ctx.partySize());
                for (int pos = 0; pos < frontSlots; pos++) {
                    int member = st.order(pos);
                    if (member >= 0 && member < ctx.partySize() && st.hp(member) > 0.0) {
                        EffectSource playerSource = new EffectSource(
                                enemyTargetIndex, skill.id(), 1, member, EffectTiming.ON_ENEMY_TURN_START, false);
                        effectApplier.applyPart(ctx, st, playerSource, singlePlayerPart, log);
                    }
                }
                continue;
            }
            if (targetType == TargetType.SINGLE) {
                if (primarySingleTarget >= 0) {
                    int target = primarySingleTarget;
                    if (defaultStatusEngine != null) {
                        int cover = defaultStatusEngine.findCoverTarget(ctx, st, target, false);
                        if (cover >= 0) {
                            target = cover;
                        }
                    }
                    CompiledSkillPart singlePlayerPart = copyWithTargetType(part, TargetType.ALLY_SINGLE);
                    EffectSource playerSource = new EffectSource(
                            enemyTargetIndex, skill.id(), 1, target, EffectTiming.ON_ENEMY_TURN_START, false);
                    effectApplier.applyPart(ctx, st, playerSource, singlePlayerPart, log);
                }
                continue;
            }
            // 其他目标类型（如 ALLY_ALL 敌方全体增益）按施法者自身/敌方兜底。
            if (targetType == TargetType.ALLY_ALL || targetType == TargetType.ALLY_FRONT) {
                for (int s = 0; s < BattleRuntimeState.MAX_ENEMY_SLOTS; s++) {
                    if (st.enemyAlive(s)) {
                        int allyEnemyTarget = BattleRuntimeState.targetIndexForEnemySlot(s);
                        EffectSource allySource = new EffectSource(
                                enemyTargetIndex, skill.id(), 1, allyEnemyTarget, EffectTiming.ON_ENEMY_TURN_START, false);
                        effectApplier.applyPart(ctx, st, allySource, copyWithTargetType(part, TargetType.SELF), log);
                    }
                }
                continue;
            }
            EffectSource fallbackSource = new EffectSource(
                    enemyTargetIndex, skill.id(), 1, enemyTargetIndex, EffectTiming.ON_ENEMY_TURN_START, false);
            effectApplier.applyPart(ctx, st, fallbackSource, part, log);
        }
    }

    /** 结算敌方治疗 DP（仅作用敌方自身或友方敌方槽位，避免误奶我方）。 */
    private static void applyEnemyHealDp(
            BattleContext ctx,
            MutableBattleState st,
            int casterSlot,
            EnemySetup casterSetup,
            CompiledSkillPart part,
            String mode) {
        double power = firstPower(part);
        if (power <= 0.0) {
            return;
        }
        TargetType targetType = part.targetType();
        if (targetType == TargetType.ALLY_ALL || targetType == TargetType.ALLY_FRONT) {
            for (int s = 0; s < BattleRuntimeState.MAX_ENEMY_SLOTS; s++) {
                if (!st.enemyAlive(s)) {
                    continue;
                }
                EnemySetup setup = ctx.enemySetupForSlot(st.enemyLabel(s));
                healEnemySlotDp(st, s, setup, mode, power);
            }
        } else {
            healEnemySlotDp(st, casterSlot, casterSetup, mode, power);
        }
    }

    private static void healEnemySlotDp(
            MutableBattleState st, int slot, EnemySetup setup, String mode, double power) {
        double maxDp = EnemyBarController.currentDpBarMax(setup, st.enemyBarIndex(slot));
        if (maxDp <= 0.0) {
            return;
        }
        double delta = "RATE".equals(mode) || "REVIVE_RATE".equals(mode) ? maxDp * power : power;
        double next = Math.min(maxDp, st.enemyDp(slot) + delta);
        st.setEnemyDp(slot, next);
        if (next > 0.0 && st.enemyBroken(slot)) {
            st.setEnemyBroken(slot, false);
        }
    }

    /** 结算敌方攻击部位对我方造成的伤害、防御辅助消耗与受击回 OD。 */
    private static void executeAttackParts(
            BattleContext ctx,
            MutableBattleState st,
            int slot,
            EnemySetup enemySetup,
            CompiledSkill skill,
            int primarySingleTarget,
            DefaultStatusEngine defaultStatusEngine,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        double enemyPerc = normalizeEnemyPerc(enemySetup.atkRate());
        double enemyBorder = enemySetup.paramBorder();
        double baseHitOd = Math.max(0.0, ctx.config().baseHitOdPercent());
        boolean useMaxRoll = ctx.incomingDamageMode() == IncomingDamageMode.MAX_ROLL;
        int enemyTargetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
        BattleDslState dslState = null;

        for (CompiledSkillPart part : skill.attackParts()) {
            if (part == null) {
                continue;
            }
            if (!part.cond().isBlank()) {
                if (dslState == null) {
                    dslState = DslStateAdapter.toDslState(ctx, st, enemyTargetIndex);
                }
                if (!DSL_EVALUATOR.evaluate(part.cond(), dslState)) {
                    continue;
                }
            }
            boolean isAll = part.targetType() == TargetType.ALL
                    || part.targetType() == TargetType.ALLY_ALL
                    || part.targetType() == TargetType.ALLY_FRONT;
            int hitCount = part.hits().isEmpty() ? 1 : part.hits().size();
            DefenseBiasType biasType = resolveBiasType(part.statWeights());
            double skillMin = part.power().isEmpty() || part.power().getFirst() == null
                    ? 0.0 : part.power().getFirst();
            double skillMax = part.power().size() >= 2 && part.power().get(1) != null
                    ? part.power().get(1) : skillMin;
            double skillDiff = Math.max(0.0, part.diffForMax());
            // 固定伤害型敌方技能（如 diffForMax=0 且 power=[199998, 0]）取 skillMin 作为上限，避免归零。
            if (skillDiff == 0.0 && skillMax <= 0.0 && skillMin > 0.0) {
                skillMax = skillMin;
            }

            if (isAll) {
                int frontSlots = Math.min(BattleRuntimeState.FRONT_SLOTS, ctx.partySize());
                // 预先扫描一次全体超级援护目标；若无人超级援护则跳过后续每个前排成员的重复扫描。
                int cachedSuperCover = defaultStatusEngine != null
                        ? defaultStatusEngine.findCoverTarget(ctx, st, -1, true)
                        : -1;
                for (int pos = 0; pos < frontSlots; pos++) {
                    int originalTarget = st.order(pos);
                    if (originalTarget < 0 || originalTarget >= ctx.partySize() || st.hp(originalTarget) <= 0.0) {
                        continue;
                    }
                    int actualTarget = originalTarget;
                    if (cachedSuperCover >= 0) {
                        if (cachedSuperCover != originalTarget && st.hp(cachedSuperCover) > 0.0) {
                            actualTarget = cachedSuperCover;
                        } else if (defaultStatusEngine != null) {
                            int cover = defaultStatusEngine.findCoverTarget(ctx, st, originalTarget, true);
                            if (cover >= 0) {
                                actualTarget = cover;
                            }
                            if (st.hp(cachedSuperCover) <= 0.0) {
                                cachedSuperCover = cover;
                            }
                        }
                    }
                    applyIncomingHits(
                            ctx, st, slot, skill.id(), actualTarget, biasType, enemyBorder, enemyPerc,
                            skillMin, skillMax, skillDiff, hitCount, useMaxRoll, baseHitOd,
                            defaultStatusEngine, currentTurnKind, log);
                }
            } else {
                if (primarySingleTarget < 0 || st.hp(primarySingleTarget) <= 0.0) {
                    continue;
                }
                int actualTarget = primarySingleTarget;
                if (defaultStatusEngine != null) {
                    int cover = defaultStatusEngine.findCoverTarget(ctx, st, primarySingleTarget, false);
                    if (cover >= 0) {
                        actualTarget = cover;
                    }
                }
                applyIncomingHits(
                        ctx, st, slot, skill.id(), actualTarget, biasType, enemyBorder, enemyPerc,
                        skillMin, skillMax, skillDiff, hitCount, useMaxRoll, baseHitOd,
                        defaultStatusEngine, currentTurnKind, log);
            }
        }
    }

    /** 对单个实际受击成员结算单段或多段命中、防御辅助与受击回 OD。 */
    private static void applyIncomingHits(
            BattleContext ctx,
            MutableBattleState st,
            int enemySlot,
            int skillId,
            int targetMember,
            DefenseBiasType biasType,
            double enemyBorder,
            double enemyPerc,
            double skillMin,
            double skillMax,
            double skillDiff,
            int hitCount,
            boolean useMaxRoll,
            double baseHitOd,
            DefaultStatusEngine defaultStatusEngine,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        PartyMember member = ctx.party().get(targetMember);
        MemberStats stats = member.stats();
        boolean necklace = member.equipment().silverNecklace();
        double totalApplied = 0.0;
        int landedHits = 0;
        // 标记本技能内是否已击破目标 DP，避免多段攻击后续段数溢出扣除 HP。
        boolean brokeDpThisSkill = false;

        // 仅在命中循环前拉取一次防御快照；只有持有按次防御/护盾且实际发生消耗时才在下一段重拉。
        IncomingDefenseProfile profile = defaultStatusEngine != null
                ? defaultStatusEngine.incomingDefenseFor(ctx, st, targetMember)
                : IncomingDefenseProfile.EMPTY;
        boolean hasPerHitDefense = hasPerHitDefense(profile);
        boolean baseDamageComputed = false;
        double baseSingleHitDamage = 0.0;
        boolean profileDirty = false;
        boolean baseDamageDirty = true;

        for (int h = 0; h < hitCount; h++) {
            if (st.hp(targetMember) <= 0.0) {
                break;
            }
            if (h > 0 && profileDirty && hasPerHitDefense) {
                IncomingDefenseProfile nextProfile = defaultStatusEngine != null
                        ? defaultStatusEngine.incomingDefenseFor(ctx, st, targetMember)
                        : IncomingDefenseProfile.EMPTY;
                if (nextProfile.mark() != profile.mark()
                        || !sameDefUpPercents(nextProfile.extraDefUpPercents(), profile.extraDefUpPercents())) {
                    baseDamageDirty = true;
                }
                profile = nextProfile;
                hasPerHitDefense = hasPerHitDefense(profile);
                profileDirty = false;
            }
            // 1. 免疫 / 回避 / 幻影 / EA 守护优先拦截伤害并消耗按次状态。
            if (profile.invincible()
                    || profile.dodge()
                    || profile.superAvoidance()
                    || profile.superIllusion()
                    || profile.eaGuard()) {
                if (defaultStatusEngine != null) {
                    defaultStatusEngine.consumeIncomingHitDefenses(ctx, st, targetMember, true, 0.0);
                    profileDirty = true;
                }
                continue;
            }

            if (!baseDamageComputed || baseDamageDirty) {
                double atkDownMul = DefaultStatusEngine.enemyAttackDownMultiplier(
                        ctx, st, BattleRuntimeState.targetIndexForEnemySlot(enemySlot));
                baseSingleHitDamage = computeSingleHitDamage(
                        stats, biasType, enemyBorder, enemyPerc,
                        skillMin, skillMax, skillDiff, hitCount, useMaxRoll, necklace, profile)
                        * atkDownMul;
                baseDamageComputed = true;
                baseDamageDirty = false;
            }
            double damage = baseSingleHitDamage;
            // 2. 护盾吸收
            double barrierConsumed = 0.0;
            if (profile.barrierAmount() > 0.0 && damage > 0.0) {
                barrierConsumed = Math.min(profile.barrierAmount(), damage);
                damage -= barrierConsumed;
                if (defaultStatusEngine != null) {
                    defaultStatusEngine.consumeIncomingHitDefenses(ctx, st, targetMember, false, barrierConsumed);
                    profileDirty = true;
                }
            }
            // 3. 扣减 DP / HP（破盾不溢出到 HP，且同技能后续段数不继续扣 HP；锁盾/破盾守护保底 1 DP；锁血保底 1 HP）
            if (damage > 0.0) {
                double curDp = st.dp(targetMember);
                if (curDp > 0.0) {
                    double nextDp = curDp - damage;
                    if (nextDp <= 0.0) {
                        if (profile.breakGuard() || profile.immortalityDp()) {
                            st.setDp(targetMember, 1.0);
                        } else {
                            st.setDp(targetMember, 0.0);
                            brokeDpThisSkill = true;
                        }
                    } else {
                        st.setDp(targetMember, nextDp);
                    }
                    totalApplied += damage;
                } else if (!brokeDpThisSkill) {
                    double curHp = st.hp(targetMember);
                    double nextHp = curHp - damage;
                    if (nextHp <= 0.0) {
                        st.setHp(targetMember, profile.immortality() ? 1.0 : 0.0);
                    } else {
                        st.setHp(targetMember, nextHp);
                    }
                    totalApplied += damage;
                }
            }
            landedHits++;
        }

        if (landedHits > 0) {
            // 任意我方角色实际受到伤害都会按当前同步率比例扣除（-2%/次）；被护盾/无敌/闪避完全吸收时不扣除。
            if (totalApplied > EPS && ctx.synchro().isActive() && st.synchroGauge() > 0.0) {
                st.setSynchroGauge(Math.max(
                        0.0, st.synchroGauge() * (1.0 - SynchroConfig.DAMAGE_TAKEN_LOSS_RATE)));
            }
            applyTokenSetByAttacked(ctx, st, targetMember);
            double overrideHitTakenOd = ctx.effectiveEnemyHitTakenOdPercent(st.odGauge());
            double odGain = overrideHitTakenOd > 0.0
                    ? overrideHitTakenOd
                    : landedHits * baseHitOd;
            if (odGain > 0.0) {
                st.setOdGauge(st.odGauge() + odGain);
            }
            if (totalApplied > EPS || odGain > 0.0) {
                log.add(new TurnEventLog(
                        "ENEMY_ATTACK",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "敌方槽位 " + enemySlot + " 技能 " + skillId
                                + " 命中成员 " + targetMember
                                + ", 伤害 " + Math.round(totalApplied)
                                + ", OD +" + odGain + "%"));
            }
        } else if (totalApplied > EPS) {
            log.add(new TurnEventLog(
                    "ENEMY_ATTACK",
                    st.turn(),
                    st.subTurn(),
                    currentTurnKind,
                    "敌方槽位 " + enemySlot + " 技能 " + skillId
                            + " 命中成员 " + targetMember
                            + ", 伤害 " + Math.round(totalApplied)
                            + ", OD +0.0%"));
        }
    }

    /** 按单次受击敌方技能结算目标身上的 {@code TokenSetByAttacked} 状态（不随多段 hit 重复叠加）。 */
    private static void applyTokenSetByAttacked(
            BattleContext ctx, MutableBattleState st, int targetMember) {
        if (targetMember < 0 || targetMember >= ctx.partySize() || st.hp(targetMember) <= 0.0) {
            return;
        }
        StatusCatalog catalog = ctx.statusCatalog();
        int totalDelta = 0;
        int count = st.statusCount();
        for (int i = 0; i < count; i++) {
            if (st.statusTarget(i) != targetMember) {
                continue;
            }
            int statusId = st.statusId(i);
            boolean matched = statusId == TOKEN_SET_BY_ATTACKED_STATUS_ID;
            if (!matched) {
                SpecialStatusIr ir = catalog.rawById(statusId);
                matched = ir != null && "TokenSetByAttacked".equals(ir.type());
            }
            if (matched) {
                totalDelta += Math.max(1, (int) Math.round(st.statusValue(i)));
            }
        }
        if (totalDelta > 0) {
            int maxToken = ctx.config().maxToken();
            int current = Math.max(0, st.token(targetMember));
            st.setToken(targetMember, Math.min(maxToken, current + totalDelta));
        }
    }

    /** 判断防御快照是否包含可能被单次命中消耗的防御或护盾。 */
    private static boolean hasPerHitDefense(IncomingDefenseProfile profile) {
        return profile.invincible()
                || profile.dodge()
                || profile.superAvoidance()
                || profile.superIllusion()
                || profile.eaGuard()
                || profile.barrierAmount() > 0.0;
    }

    /** 比较两组加防百分比数组是否完全一致。 */
    private static boolean sameDefUpPercents(double[] a, double[] b) {
        if (a.length != b.length) {
            return false;
        }
        for (int i = 0; i < a.length; i++) {
            if (Double.compare(a[i], b[i]) != 0) {
                return false;
            }
        }
        return true;
    }

    /** 计算单段受击基础伤害（未扣除护盾），供多段命中复用。 */
    private static double computeSingleHitDamage(
            MemberStats stats,
            DefenseBiasType biasType,
            double enemyBorder,
            double enemyPerc,
            double skillMin,
            double skillMax,
            double skillDiff,
            int hitCount,
            boolean useMaxRoll,
            boolean necklace,
            IncomingDefenseProfile profile) {
        List<Double> extraDefList = toDefPercentList(profile.extraDefUpPercents());
        IncomingDamageRequest request = new IncomingDamageRequest(
                stats.con(),
                stats.mnd(),
                biasType,
                enemyBorder,
                enemyPerc,
                skillMin,
                skillMax,
                skillDiff,
                profile.mark(),
                necklace,
                0.0,
                extraDefList);
        IncomingDamageResult calc = IncomingDamageCalculator.calculate(request);
        double damage = useMaxRoll ? calc.maxDmg() : calc.avgDmg();
        return hitCount > 1 ? damage / hitCount : damage;
    }

    /** 判断敌方技能是否包含需要解析单体目标的部位（避免纯群体技能触发挑衅扫描）。 */
    private static boolean skillNeedsSingleTarget(CompiledSkill skill) {
        for (CompiledSkillPart part : skill.preEffects()) {
            if (part != null && part.targetType() == TargetType.SINGLE) {
                return true;
            }
        }
        for (CompiledSkillPart part : skill.attackParts()) {
            if (part != null
                    && part.targetType() != TargetType.ALL
                    && part.targetType() != TargetType.ALLY_ALL
                    && part.targetType() != TargetType.ALLY_FRONT) {
                return true;
            }
        }
        for (CompiledSkillPart part : skill.postEffects()) {
            if (part != null && part.targetType() == TargetType.SINGLE) {
                return true;
            }
        }
        return false;
    }

    /** 解析单体敌方行动初始目标：优先前排存活挑衅者，否则取前排最小站位存活成员。 */
    private static int resolvePrimarySingleTarget(
            BattleContext ctx, MutableBattleState st, DefaultStatusEngine defaultStatusEngine) {
        if (defaultStatusEngine != null) {
            int provoked = defaultStatusEngine.findProvokeTarget(ctx, st);
            if (provoked >= 0) {
                return provoked;
            }
        }
        int frontSlots = Math.min(BattleRuntimeState.FRONT_SLOTS, ctx.partySize());
        for (int pos = 0; pos < frontSlots; pos++) {
            int member = st.order(pos);
            if (member >= 0 && member < ctx.partySize() && st.hp(member) > 0.0) {
                return member;
            }
        }
        return -1;
    }

    /** 根据权重决定体偏（HP）或精偏（DP）。 */
    private static DefenseBiasType resolveBiasType(StatWeights statWeights) {
        if (statWeights == null) {
            return DefenseBiasType.HP;
        }
        return statWeights.con() >= statWeights.spr() ? DefenseBiasType.HP : DefenseBiasType.DP;
    }

    /** 归一化敌方伤害倍率：enemies.json 存百分比（50~650），score_attack 覆写存倍率（0.3~5.0）。 */
    private static double normalizeEnemyPerc(double atkRate) {
        if (!Double.isFinite(atkRate) || atkRate <= 0.0) {
            return 1.0;
        }
        return atkRate >= ATK_RATE_PERCENT_THRESHOLD ? atkRate / 100.0 : atkRate;
    }

    /** 清除指定敌方槽位上的 {@code Charge} 蓄力状态。 */
    private static void clearEnemyChargeStatus(
            StatusCatalog catalog, MutableBattleState st, int enemyTargetIndex) {
        for (int i = st.statusCount() - 1; i >= 0; i--) {
            if (st.statusTarget(i) != enemyTargetIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.findById(st.statusId(i)).orElse(null);
            if (ir != null && "Charge".equals(ir.type())) {
                st.removeStatus(i);
            }
        }
    }

    private static List<Double> toDefPercentList(double[] percents) {
        if (percents == null || percents.length == 0) {
            return EMPTY_DEF_LIST;
        }
        List<Double> list = new ArrayList<>(percents.length);
        for (double p : percents) {
            if (p > 0.0 && p <= 100.0) {
                list.add(p);
            }
        }
        return list;
    }

    private static double firstPower(CompiledSkillPart part) {
        if (part.power().isEmpty() || part.power().getFirst() == null) {
            return 0.0;
        }
        return part.power().getFirst();
    }

    private static CompiledSkill findEnemySkill(List<CompiledSkill> skills, int skillId) {
        for (CompiledSkill skill : skills) {
            if (skill != null && skill.id() == skillId) {
                return skill;
            }
        }
        return null;
    }

    /** 构造替换目标类型后的轻量部位副本，供敌方技能复用 {@link EffectApplier} 结算我方目标与减益守护。 */
    private static CompiledSkillPart copyWithTargetType(CompiledSkillPart part, TargetType newTargetType) {
        return new CompiledSkillPart(
                part.label(),
                part.primitive(),
                newTargetType,
                part.weaponType(),
                part.elements(),
                part.power(),
                part.value(),
                part.strval(),
                part.dv(),
                part.diffForMax(),
                part.multipliers(),
                part.statWeights(),
                part.growth(),
                part.hits(),
                part.cond(),
                part.hitCondition(),
                part.targetCondition(),
                part.specialStatusLabels(),
                part.lifecycle(),
                part.branches(),
                part.strvalTexts());
    }
}
