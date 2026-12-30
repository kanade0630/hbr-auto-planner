package com.hbr.planner.simulator.turn;

import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.PassiveTriggerSupport;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.SwapOp;
import com.hbr.planner.simulator.SynchroConfig;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.spi.ActionOutcome;
import com.hbr.planner.simulator.spi.ActionResolver;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.StatusEngine;
import com.hbr.planner.simulator.spi.TurnFlow;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Phase 3 回合流程默认实现。
 *
 * <p>本类以纯函数方式推进一个子回合：入参 {@link BattleRuntimeState} 永不被修改，
 * 所有变更都落在 {@link MutableBattleState} 工作副本上，结束时冻结为新状态返回。
 *
 * <p>单个 {@link #step} 的执行顺序固定为：
 * 自然回 SP → 回合开始被动 → 前置 OD → 换位 → 角色能力激活 → 行动结算 → 我方回合结束钩子 →
 * 后置 OD → 消耗子回合计数 → 决定下一子回合（或执行 V1 简化敌方回合）。
 *
 * <p>V2 子回合推进优先级为：追加回合（EXTRA）&gt; 剩余 OD &gt; 待执行 OD 队列（pendingOdQueue）
 * &gt; 恢复挂起的主回合（suspendedNormalTurn）&gt; 敌方回合。</p>
 *
 * <p>在 {@link TurnKind#NORMAL} 主回合开启前置 OD 时会挂起该主回合（标记 suspendedNormalTurn），
 * 待追加回合、OD 与待执行 OD 队列全部结束后在同一主回合内恢复行动：恢复时不重复自然回 SP（因 subTurn &gt; 0），
 * 但会正常递减一次技能冷却——此前敌方回合末的递减属于打断它的 OD 步骤，每个实际执行的非 {@link TurnKind#EXTRA} 回合均恰好递减一次冷却。
 * 若在 {@link TurnKind#EXTRA} 回合内开启前置 OD，则当前回合切换为 {@link TurnKind#OD}，不覆盖已有的挂起标记；
 * 进入追加回合时记录的掩码不会在该 OD 步骤被消费，而是在整段 OD 结束后继续执行剩余追加回合，
 * 以避免玩家已获得的追加回合被吞掉。</p>
 */
public final class DefaultTurnFlow implements TurnFlow {

    /** DSL 求值器无状态且线程安全，可作为静态常量复用。 */
    private static final BattleDslEvaluator DSL_EVALUATOR = new BattleDslEvaluator();

    /** 单档 OD 消耗的槽量（百分比）。 */
    private static final double OD_GAUGE_PER_LEVEL = 100.0;

    /** OD 槽余额比较时允许的浮点误差。 */
    private static final double OD_EPSILON = 1e-9;

    /** 开 OD 回复 SP 时允许突破自然上限后的硬上限。 */
    private static final int OVERCAP_MAX_SP = 99;

    /** 可激活神威状态的角色样式编号。 */
    private static final int MTSUKISHIRO08_STYLE_ID = 1004208;

    /** 激活神威状态所需的最低 Token 数。 */
    private static final int DIVINE_MIGHT_REQUIRED_TOKEN = 10;

    /** 前置 OD 阶段名。 */
    private static final String PHASE_PRE_OD = "PRE_OD";

    /** 后置 OD 阶段名。 */
    private static final String PHASE_POST_OD = "POST_OD";

    private final StatusEngine statusEngine;
    private final ActionResolver actionResolver;
    private final EffectApplier effectApplier;
    // 缓存默认实现引用，避免测试加载多个 SPI 实现后退化为多态分派影响 C2 内联。
    private final DefaultStatusEngine defaultStatusEngine;
    private final DefaultActionResolver defaultActionResolver;
    private final DefaultEffectApplier defaultEffectApplier;

    public DefaultTurnFlow(
            StatusEngine statusEngine,
            ActionResolver actionResolver,
            EffectApplier effectApplier) {
        this.statusEngine = Objects.requireNonNull(statusEngine, "statusEngine must not be null");
        this.actionResolver = Objects.requireNonNull(actionResolver, "actionResolver must not be null");
        this.effectApplier = Objects.requireNonNull(effectApplier, "effectApplier must not be null");
        this.defaultStatusEngine = statusEngine instanceof DefaultStatusEngine concrete ? concrete : null;
        this.defaultActionResolver = actionResolver instanceof DefaultActionResolver concrete ? concrete : null;
        this.defaultEffectApplier = effectApplier instanceof DefaultEffectApplier concrete ? concrete : null;
    }

    private Optional<String> validateAction(BattleContext ctx, MutableBattleState st, ActionChoice action) {
        return defaultActionResolver != null
                ? defaultActionResolver.validate(ctx, st, action)
                : actionResolver.validate(ctx, st, action);
    }

    private ActionOutcome resolveAction(
            BattleContext ctx, MutableBattleState st, ActionChoice action, List<TurnLogEntry> log) {
        return defaultActionResolver != null
                ? defaultActionResolver.resolve(ctx, st, action, log)
                : actionResolver.resolve(ctx, st, action, log);
    }

    private void onPlayerTurnEnd(BattleContext ctx, MutableBattleState st, TurnKind turnKind, int actorMask) {
        if (defaultStatusEngine != null) {
            defaultStatusEngine.onPlayerTurnEnd(ctx, st, turnKind, actorMask);
        } else {
            statusEngine.onPlayerTurnEnd(ctx, st, turnKind, actorMask);
        }
    }

    private void onEnemyTurnEnd(BattleContext ctx, MutableBattleState st) {
        if (defaultStatusEngine != null) {
            defaultStatusEngine.onEnemyTurnEnd(ctx, st);
        } else {
            statusEngine.onEnemyTurnEnd(ctx, st);
        }
    }

    private void applyPart(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            List<TurnLogEntry> log) {
        if (defaultEffectApplier != null) {
            defaultEffectApplier.applyPart(ctx, st, source, part, log);
        } else {
            effectApplier.applyPart(ctx, st, source, part, log);
        }
    }

    public StatusEngine statusEngine() {
        return statusEngine;
    }

    public ActionResolver actionResolver() {
        return actionResolver;
    }

    public EffectApplier effectApplier() {
        return effectApplier;
    }

    @Override
    public TurnResult step(BattleContext ctx, BattleRuntimeState state, TurnDecision decision) {
        validateArguments(ctx, state, decision);

        // 所有变更都落在工作副本上，入参状态保持不可变
        MutableBattleState st = state.toMutable();
        List<TurnLogEntry> log = new ArrayList<>(16);

        TurnKind enteringTurnKind = st.turnKind();
        int enteringExtraTurnMask = st.extraTurnMask();
        TurnKind currentTurnKind = enteringTurnKind;

        recoverSp(ctx, st, enteringTurnKind, currentTurnKind, log);
        triggerTurnStartPassives(ctx, st, currentTurnKind, log);

        if (decision.preOdLevel() > 0) {
            int odTurns = activateOd(ctx, st, decision.preOdLevel(), PHASE_PRE_OD, log);
            if (currentTurnKind == TurnKind.OD) {
                // 已处于 OD 中再次开启：排入待执行队列，避免覆盖当前 OD
                st.enqueuePendingOd(decision.preOdLevel());
            } else {
                st.setActiveOdLevel(decision.preOdLevel());
                st.setOdTurnsRemaining(odTurns);
                currentTurnKind = TurnKind.OD;
                st.setTurnKind(TurnKind.OD);
                // 仅主回合开启前置 OD 时挂起主回合；EXTRA 内开启不覆盖已有挂起标记。
                if (enteringTurnKind == TurnKind.NORMAL) {
                    st.setSuspendedNormalTurn(true);
                }
                // 进入 NORMAL 回合时敌方回合结束已递减过冷却，仅 EXTRA -> PRE_OD 需在此补减一次。
                if (enteringTurnKind == TurnKind.EXTRA) {
                    st.decrementSkillCooldowns();
                }
                syncSynchroBacklineUnlockOnNewTurn(ctx, st, currentTurnKind);
            }
            triggerOverdriveStartPassives(ctx, st, currentTurnKind, log);
            log.add(new TurnEventLog(
                    PHASE_PRE_OD,
                    st.turn(),
                    st.subTurn(),
                    currentTurnKind,
                    "前置 OD: 档位 " + decision.preOdLevel() + ", 剩余槽量 " + st.odGauge() + "%"));
        }

        for (SwapOp swap : decision.swaps()) {
            st.swapOrder(swap.posA(), swap.posB());
            log.add(new TurnEventLog(
                    "SWAP",
                    st.turn(),
                    st.subTurn(),
                    currentTurnKind,
                    "换位: 站位 " + swap.posA() + " 与 " + swap.posB() + " 互换"));
        }

        activateRoleAbilities(ctx, st, decision.roleAbilityActivations(), currentTurnKind, log);

        if (currentTurnKind == TurnKind.EXTRA) {
            // 仅在进入行动阶段前消费进入时的追加回合掩码，并记录本步活跃掩码供 DSL 查询；
            // 前置 OD 切换为 OD 回合时 currentTurnKind != EXTRA，因此进入掩码保留至 OD 结束。
            st.setActiveExtraTurnMask(enteringExtraTurnMask);
            st.setExtraTurnMask(st.extraTurnMask() & ~enteringExtraTurnMask);
        }

        int actorMask = 0;
        for (ActionChoice action : decision.actions()) {
            int bit = 1 << action.memberIndex();
            if ((actorMask & bit) != 0) {
                throw new IllegalArgumentException("同一回合内成员不能重复行动: " + action.memberIndex());
            }
            if (!isFrontRow(st, action.memberIndex())
                    && !DefaultActionResolver.canActFromBackline(ctx, st, action.memberIndex())) {
                throw new IllegalArgumentException("行动成员不在前排: " + action.memberIndex());
            }
            Optional<String> validationError = validateAction(ctx, st, action);
            if (validationError != null && validationError.isPresent()) {
                throw new IllegalArgumentException("行动校验失败: " + validationError.get());
            }
            // 状态池为空时不会触发任何追击监听器，跳过 SP 快照数组分配。
            int[] spBeforeAction = st.statusCount() == 0 ? null : snapshotSp(ctx, st);
            // resolve 自行写入日志，流程不得重复追加 outcome.log()
            ActionOutcome outcome = resolveAction(ctx, st, action, log);
            if (outcome != null && !outcome.valid()) {
                throw new IllegalArgumentException("行动结算失败: " + outcome.reason());
            }
            if (outcome != null) {
                processAdditionalHitTriggers(
                        ctx, st, currentTurnKind, action, outcome.dpBroken(), outcome.dpBrokenCount(), spBeforeAction, log);
            }
            actorMask |= bit;
        }

        onPlayerTurnEnd(ctx, st, currentTurnKind, actorMask);
        st.setActiveExtraTurnMask(0);

        if (decision.postOdLevel() > 0) {
            activateOd(ctx, st, decision.postOdLevel(), PHASE_POST_OD, log);
            st.enqueuePendingOd(decision.postOdLevel());
            triggerOverdriveStartPassives(ctx, st, currentTurnKind, log);
            log.add(new TurnEventLog(
                    PHASE_POST_OD,
                    st.turn(),
                    st.subTurn(),
                    currentTurnKind,
                    "后置 OD: 档位 " + decision.postOdLevel() + ", 剩余槽量 " + st.odGauge() + "%"));
        }

        consumeSubTurnCounters(st, currentTurnKind);
        advanceTurn(ctx, st, currentTurnKind, log);

        return new TurnResult(st.freeze(), log);
    }

    /**
     * 校验入参合法性；任何非法决策都必须在修改状态之前被拒绝。
     */
    private static void validateArguments(
            BattleContext ctx, BattleRuntimeState state, TurnDecision decision) {
        if (ctx == null) {
            throw new IllegalArgumentException("战斗上下文不能为空");
        }
        if (state == null) {
            throw new IllegalArgumentException("战斗状态不能为空");
        }
        if (decision == null) {
            throw new IllegalArgumentException("回合决策不能为空");
        }
        if (state.turnKind() == null) {
            throw new IllegalArgumentException("回合类型不能为空");
        }

        int maxOdLevel = maxOdLevel(ctx);
        int minOdLevel = state.minOdLevel();
        if (decision.preOdLevel() < 0 || decision.preOdLevel() > maxOdLevel) {
            throw new IllegalArgumentException(
                    "前置 OD 档位越界: " + decision.preOdLevel()
                            + ", 模式=" + ctx.mode()
                            + ", 允许范围=[0, " + maxOdLevel + "]");
        }
        if (minOdLevel > 0 && decision.preOdLevel() > 0 && decision.preOdLevel() < minOdLevel) {
            throw new IllegalArgumentException(
                    "前置 OD 档位低于规则最低要求: " + decision.preOdLevel() + " < " + minOdLevel);
        }
        if (decision.postOdLevel() < 0 || decision.postOdLevel() > maxOdLevel) {
            throw new IllegalArgumentException(
                    "后置 OD 档位越界: " + decision.postOdLevel()
                            + ", 模式=" + ctx.mode()
                            + ", 允许范围=[0, " + maxOdLevel + "]");
        }
        if (minOdLevel > 0 && decision.postOdLevel() > 0 && decision.postOdLevel() < minOdLevel) {
            throw new IllegalArgumentException(
                    "后置 OD 档位低于规则最低要求: " + decision.postOdLevel() + " < " + minOdLevel);
        }
        if (decision.actions().size() > BattleRuntimeState.PARTY_SLOTS) {
            throw new IllegalArgumentException(
                    "单回合行动数不得超过 " + BattleRuntimeState.PARTY_SLOTS
                            + ": " + decision.actions().size());
        }
        for (SwapOp swap : decision.swaps()) {
            if (swap == null) {
                throw new IllegalArgumentException("换位项不能为空");
            }
            if (swap.posA() < 0 || swap.posA() >= BattleRuntimeState.PARTY_SLOTS
                    || swap.posB() < 0 || swap.posB() >= BattleRuntimeState.PARTY_SLOTS) {
                throw new IllegalArgumentException(
                        "换位位置越界: posA=" + swap.posA() + ", posB=" + swap.posB()
                                + ", 允许范围=[0, " + (BattleRuntimeState.PARTY_SLOTS - 1) + "]");
            }
            if (swap.posA() == swap.posB()) {
                throw new IllegalArgumentException("换位位置不能相同: " + swap.posA());
            }
        }
        for (ActionChoice action : decision.actions()) {
            if (action == null) {
                throw new IllegalArgumentException("行动项不能为空");
            }
            if (action.memberIndex() < 0 || action.memberIndex() >= ctx.partySize()) {
                throw new IllegalArgumentException(
                        "行动成员索引越界: " + action.memberIndex()
                                + ", 队伍人数=" + ctx.partySize());
            }
        }
        List<Integer> roleAbilityActivations = decision.roleAbilityActivations();
        if (roleAbilityActivations != null) {
            Set<Integer> activated = new HashSet<>();
            for (Integer memberIndex : roleAbilityActivations) {
                if (memberIndex == null) {
                    throw new IllegalArgumentException("角色能力激活项不能为空");
                }
                if (memberIndex < 0 || memberIndex >= ctx.partySize()) {
                    throw new IllegalArgumentException(
                            "角色能力激活成员索引越界: " + memberIndex
                                    + ", 队伍人数=" + ctx.partySize());
                }
                if (!activated.add(memberIndex)) {
                    throw new IllegalArgumentException("角色能力激活成员重复: " + memberIndex);
                }
            }
        }
    }

    /**
     * 激活神威状态：校验样式、是否已激活与 Token 余量后置位，并记录 ROLE_ABILITY 事件。
     */
    private static void activateRoleAbilities(
            BattleContext ctx,
            MutableBattleState st,
            List<Integer> memberIndices,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        if (memberIndices == null || memberIndices.isEmpty()) {
            return;
        }
        for (int memberIndex : memberIndices) {
            PartyMember member = ctx.party().get(memberIndex);
            if (member.styleId() != MTSUKISHIRO08_STYLE_ID) {
                throw new IllegalArgumentException(
                        "成员不具备神威角色能力: " + memberIndex + ", 样式编号=" + member.styleId());
            }
            if (st.divineMightMode(memberIndex)) {
                throw new IllegalArgumentException("成员已处于神威状态，不能重复激活: " + memberIndex);
            }
            if (st.token(memberIndex) < DIVINE_MIGHT_REQUIRED_TOKEN) {
                throw new IllegalArgumentException(
                        "激活神威状态所需 Token 不足: 成员 " + memberIndex
                                + ", 当前=" + st.token(memberIndex)
                                + ", 需要=" + DIVINE_MIGHT_REQUIRED_TOKEN);
            }
            st.setDivineMightMode(memberIndex, true);
            log.add(new TurnEventLog(
                    "ROLE_ABILITY",
                    st.turn(),
                    st.subTurn(),
                    currentTurnKind,
                    "激活神威状态: 成员 " + memberIndex));
        }
    }

    /**
     * 返回当前模式允许的最大 OD 档位。
     */
    private static int maxOdLevel(BattleContext ctx) {
        return ctx.mode() == BattleMode.EX ? 5 : 3;
    }

    /**
     * 自然回复 SP：仅普通主回合开头（subTurn == 0）回复，OD、追加回合与恢复的挂起主回合回复均为 0。
     */
    private static void recoverSp(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind enteringTurnKind,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        boolean naturalRecoveryTurn = enteringTurnKind == TurnKind.NORMAL && st.subTurn() == 0;
        int recovery = naturalRecoveryTurn ? ctx.config().spRecoveryPerTurn() : 0;
        int maxSp = ctx.config().maxSp();
        if (naturalRecoveryTurn) {
            for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
                // 前排持有 6 级及以上属性印记的成员在普通回合额外回复 1 点 SP。
                int markSpBonus = (st.maxElementMark(memberIndex) >= 6 && isFrontRow(st, memberIndex)) ? 1 : 0;
                int totalRecovery = recovery + markSpBonus;
                if (totalRecovery > 0) {
                    int cur = st.sp(memberIndex);
                    // 已通过 OD 或效果突破自然上限的 SP 在自然回 SP 时保留，不得回退截断
                    if (cur < maxSp) {
                        st.setSp(memberIndex, Math.min(maxSp, cur + totalRecovery));
                    }
                }
            }
        }
        log.add(new TurnEventLog(
                "SP_RECOVERY",
                st.turn(),
                st.subTurn(),
                currentTurnKind,
                "自然回复 SP: " + recovery));
    }

    /**
     * 触发回合开始被动：按队伍顺序遍历，时机、界限突破与 DSL 条件全部满足才会生效。
     */
    private void triggerTurnStartPassives(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            PartyMember member = ctx.party().get(memberIndex);
            List<CompiledPassive> passives = PassiveTriggerSupport.activePassives(member);
            if (passives.isEmpty()) {
                continue;
            }
            for (CompiledPassive passive : passives) {
                EffectTiming timing = passive.timing();
                if (!isTurnStartTiming(timing, currentTurnKind)) {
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
                        ctx, st, effectApplier, member, passive, timing, log);
                log.add(new TurnEventLog(
                        "PASSIVE_TRIGGER",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "触发回合开始被动: 成员 " + member.index() + ", 被动 " + passive.id()));
            }
        }
    }

    /**
     * 判断被动时机是否在当前回合类型下触发回合开始结算。
     */
    private static boolean isTurnStartTiming(EffectTiming timing, TurnKind currentTurnKind) {
        return timing == EffectTiming.ON_EVERY_TURN
                || timing == EffectTiming.ON_PLAYER_TURN_START
                || timing == EffectTiming.ON_EVERY_TURN_INCLUDE_SPECIAL
                || (timing == EffectTiming.ON_ADDITIONAL_TURN_START && currentTurnKind == TurnKind.EXTRA);
    }

    private void triggerOverdriveStartPassives(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            PartyMember member = ctx.party().get(memberIndex);
            List<CompiledPassive> passives = PassiveTriggerSupport.activePassives(member);
            if (passives.isEmpty()) {
                continue;
            }
            for (CompiledPassive passive : passives) {
                if (passive.timing() != EffectTiming.ON_OVERDRIVE_START) {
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
                        ctx, st, effectApplier, member, passive, EffectTiming.ON_OVERDRIVE_START, log);
                log.add(new TurnEventLog(
                        "PASSIVE_TRIGGER",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "触发 OD 开始被动: 成员 " + member.index() + ", 被动 " + passive.id()));
            }
        }
    }

    /** 快照收集的待执行追击触发项。 */
    private record PendingTrigger(
            int ownerIndex, int targetIndex, String type, CompiledPassive matchedPassive) {
    }

    /** 记录行动前全队 SP 快照，供 {@code AdditionalHitOnHealedSpWithoutSelfHeal} 判定 SP 增量。 */
    private static int[] snapshotSp(BattleContext ctx, MutableBattleState st) {
        int[] snapshot = new int[ctx.partySize()];
        for (int index = 0; index < snapshot.length; index++) {
            snapshot[index] = st.sp(index);
        }
        return snapshot;
    }

    /**
     * 处理行动结算后的追击触发监听器：先快照状态池与匹配项，再统一执行载荷，
     * 避免载荷新增状态时改变遍历边界。
     */
    private void processAdditionalHitTriggers(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            ActionChoice action,
            boolean dpBroken,
            int dpBrokenCount,
            int[] spBeforeAction,
            List<TurnLogEntry> log) {
        int statusSnapshot = st.statusCount();
        if (statusSnapshot == 0) {
            return;
        }
        int actorIndex = action.memberIndex();
        PartyMember actor = null;
        CompiledSkill skill = null;
        boolean skillResolved = false;
        boolean hasZone = false;
        boolean zoneResolved = false;
        List<PendingTrigger> pendingTriggers = null;

        for (int index = 0; index < statusSnapshot; index++) {
            int targetIndex = st.statusTarget(index);
            if (targetIndex < 0 || targetIndex >= ctx.partySize()) {
                continue;
            }
            SpecialStatusIr ir = ctx.statusCatalog().findById(st.statusId(index)).orElse(null);
            if (ir == null) {
                continue;
            }
            String type = ir.type();
            if (!type.startsWith("AdditionalHit")) {
                continue;
            }
            if ("AdditionalHitOnHealedSpWithoutSelfHeal".equals(type)) {
                // 仅由其他友方的主动技能（非普攻）使自身 SP 实际上升时触发
                if (action.skillId() < 0
                        || targetIndex == actorIndex
                        || spBeforeAction == null
                        || st.sp(targetIndex) <= spBeforeAction[targetIndex]) {
                    continue;
                }
                int rawOwner = st.statusOwner(index);
                int ownerIndex = (rawOwner >= 0 && rawOwner < ctx.partySize()) ? rawOwner : targetIndex;
                List<CompiledPassive> matchedPassives =
                        resolveAllTriggerPassives(ctx.party().get(ownerIndex), type);
                if (pendingTriggers == null) {
                    pendingTriggers = new ArrayList<>();
                }
                if (matchedPassives.isEmpty()) {
                    pendingTriggers.add(new PendingTrigger(ownerIndex, targetIndex, type, null));
                } else {
                    for (CompiledPassive matchedPassive : matchedPassives) {
                        pendingTriggers.add(new PendingTrigger(ownerIndex, targetIndex, type, matchedPassive));
                    }
                }
                continue;
            }
            if (targetIndex != actorIndex) {
                continue;
            }
            if (!skillResolved) {
                actor = ctx.party().get(actorIndex);
                skill = findSkill(actor, action.skillId());
                skillResolved = true;
            }
            if (!zoneResolved) {
                hasZone = st.zoneElement() != null && !st.zoneElement().isBlank();
                zoneResolved = true;
            }
            int rawOwner = st.statusOwner(index);
            int ownerIndex = (rawOwner >= 0 && rawOwner < ctx.partySize()) ? rawOwner : actorIndex;
            CompiledPassive matchedPassive =
                    resolveTriggerPassive(ctx.party().get(ownerIndex), type, st.statusValue(index));

            if ("AdditionalHitOnBreaking".equals(type)) {
                int triggerTimes = dpBrokenCount > 0 ? dpBrokenCount : (dpBroken ? 1 : 0);
                if (triggerTimes > 0) {
                    if (pendingTriggers == null) {
                        pendingTriggers = new ArrayList<>();
                    }
                    for (int count = 0; count < triggerTimes; count++) {
                        pendingTriggers.add(new PendingTrigger(ownerIndex, targetIndex, type, matchedPassive));
                    }
                }
                continue;
            }
            boolean fired = switch (type) {
                case "AdditionalHitOnZone" -> hasZone;
                case "AdditionalHitOnWeak" -> skillHitsWeakness(ctx, actor, skill);
                case "AdditionalHitOnExtraSkill" -> skill != null && skill.restricted();
                case "AdditionalHitOnSpecifiedSkill" ->
                        skill != null && matchedPassive != null
                                && matchesSpecifiedSkill(matchedPassive.parts().getFirst(), skill);
                default -> false;
            };
            if (fired) {
                if (pendingTriggers == null) {
                    pendingTriggers = new ArrayList<>();
                }
                pendingTriggers.add(new PendingTrigger(ownerIndex, targetIndex, type, matchedPassive));
            }
        }

        if (pendingTriggers == null) {
            return;
        }

        for (PendingTrigger trigger : pendingTriggers) {
            CompiledPassive matchedPassive = trigger.matchedPassive();
            if (matchedPassive != null) {
                List<CompiledSkillPart> parts = matchedPassive.parts();
                if (parts.size() > 1) {
                    for (CompiledSkillPart payloadPart : parts.subList(1, parts.size())) {
                        if (payloadPart == null) {
                            continue;
                        }
                        EffectSource payloadSource = new EffectSource(
                                trigger.ownerIndex(),
                                matchedPassive.id(),
                                1,
                                trigger.targetIndex(),
                                matchedPassive.timing(),
                                true);
                        applyPart(ctx, st, payloadSource, payloadPart, log);
                    }
                    log.add(new TurnEventLog(
                            "ADDITIONAL_HIT_TRIGGER",
                            st.turn(),
                            st.subTurn(),
                            currentTurnKind,
                            "触发追击监听器 " + trigger.type()
                                    + ": 成员 " + trigger.targetIndex()
                                    + ", 被动 " + matchedPassive.id()));
                }
            } else {
                // 无匹配被动时保留旧版独立状态 fallback，保证兼容
                double bonusOd = ctx.config().baseHitOdPercent();
                st.setOdGauge(st.odGauge() + bonusOd);
                log.add(new TurnEventLog(
                        "ADDITIONAL_HIT_TRIGGER",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "触发追击监听器 " + trigger.type()
                                + ": 成员 " + trigger.targetIndex()
                                + ", OD +" + bonusOd + "%"));
            }
        }
    }

    /** 返回指定成员当前生效的全部同类型追击被动（用于支持单成员同时持有多个受他人回 SP 被动）。 */
    private static List<CompiledPassive> resolveAllTriggerPassives(PartyMember owner, String type) {
        List<CompiledPassive> actives = PassiveTriggerSupport.activePassives(owner);
        if (actives.isEmpty()) {
            return List.of();
        }
        List<CompiledPassive> matched = new ArrayList<>();
        for (CompiledPassive passive : actives) {
            if (!PassiveTriggerSupport.isAdditionalHitTriggerPassive(passive)) {
                continue;
            }
            EffectPrimitive.AdditionalHitTrigger trigger =
                    (EffectPrimitive.AdditionalHitTrigger) passive.parts().getFirst().primitive();
            if (type.equals(PassiveTriggerSupport.additionalHitTriggerType(trigger))) {
                matched.add(passive);
            }
        }
        return matched;
    }

    /** 查找成员装备的指定编号技能；普攻（{@code skillId < 0}）返回 {@code null}。 */
    private static CompiledSkill findSkill(PartyMember actor, int skillId) {
        if (skillId < 0) {
            return null;
        }
        for (SkillLoadout loadout : actor.skills()) {
            if (loadout != null && loadout.skill().id() == skillId) {
                return loadout.skill();
            }
        }
        return null;
    }

    /** 解析监听状态归属的生效被动：优先按精确被动编号匹配，其次按触发类型匹配。 */
    private static CompiledPassive resolveTriggerPassive(
            PartyMember owner, String type, double statusValue) {
        List<CompiledPassive> actives = PassiveTriggerSupport.activePassives(owner);
        if (actives.isEmpty()) {
            return null;
        }
        int passiveId = (int) Math.round(statusValue);
        if (passiveId > 1) {
            for (CompiledPassive passive : actives) {
                if (passive.id() == passiveId && PassiveTriggerSupport.isAdditionalHitTriggerPassive(passive)) {
                    return passive;
                }
            }
        }
        for (CompiledPassive passive : actives) {
            if (!PassiveTriggerSupport.isAdditionalHitTriggerPassive(passive)) {
                continue;
            }
            EffectPrimitive.AdditionalHitTrigger trigger =
                    (EffectPrimitive.AdditionalHitTrigger) passive.parts().getFirst().primitive();
            if (type.equals(PassiveTriggerSupport.additionalHitTriggerType(trigger))) {
                return passive;
            }
        }
        return null;
    }

    /** 判断非普攻攻击技能是否命中敌方弱点属性或弱点武器。 */
    private static boolean skillHitsWeakness(BattleContext ctx, PartyMember actor, CompiledSkill skill) {
        if (skill == null || skill.attackParts().isEmpty()) {
            return false;
        }
        Map<String, Double> weaknessBonus = ctx.enemy().resistances().elementWeaknessBonus();
        if (weaknessBonus == null || weaknessBonus.isEmpty()) {
            return false;
        }
        for (CompiledSkillPart part : skill.attackParts()) {
            if (part == null) {
                continue;
            }
            String weapon = (part.weaponType() != null && !part.weaponType().isBlank())
                    ? part.weaponType()
                    : actor.weaponType();
            if (hasPositiveWeakness(weaknessBonus, weapon)) {
                return true;
            }
            List<String> elements = (part.elements() != null && !part.elements().isEmpty())
                    ? part.elements()
                    : List.of(actor.element());
            for (String element : elements) {
                if (hasPositiveWeakness(weaknessBonus, element)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** 忽略大小写判断弱点加成表中对应键是否大于 0。 */
    private static boolean hasPositiveWeakness(Map<String, Double> weaknessBonus, String key) {
        if (key == null || key.isBlank()) {
            return false;
        }
        Double direct = weaknessBonus.get(key);
        if (direct != null) {
            return direct > 0.0;
        }
        Double lower = weaknessBonus.get(key.toLowerCase(Locale.ROOT));
        if (lower != null) {
            return lower > 0.0;
        }
        for (Map.Entry<String, Double> entry : weaknessBonus.entrySet()) {
            if (entry.getKey() != null && entry.getKey().equalsIgnoreCase(key)) {
                return entry.getValue() != null && entry.getValue() > 0.0;
            }
        }
        return false;
    }

    /** 判断指定技能触发器是否匹配当前释放的技能编号或标签。 */
    private static boolean matchesSpecifiedSkill(CompiledSkillPart triggerPart, CompiledSkill skill) {
        if (triggerPart == null || skill == null) {
            return false;
        }
        if (triggerPart.strval() != null && triggerPart.strval().contains(skill.id())) {
            return true;
        }
        String cond = triggerPart.cond();
        if (cond != null && !cond.isBlank()) {
            if (cond.contains(String.valueOf(skill.id()))) {
                return true;
            }
            if (skill.label() != null && !skill.label().isBlank() && cond.contains(skill.label())) {
                return true;
            }
        }
        return false;
    }

    /**
     * 开启 OD 的共享结算：校验配置表、丢弃溢出槽量、校验余额、扣槽并发放开 OD 回复 SP。
     *
     * @param phase 阶段名，仅用于异常信息；阶段事件日志由调用方记录
     * @param log   回合日志，保留在签名中以便阶段扩展；本方法自身不写入事件
     * @return 该档位可持续的行动回合数
     */
    private static int activateOd(
            BattleContext ctx,
            MutableBattleState st,
            int level,
            String phase,
            List<TurnLogEntry> log) {
        int maxOdLevel = maxOdLevel(ctx);
        List<Integer> spRecoveryTable = odSpRecoveryTable(ctx);
        List<Integer> turnCountTable = odTurnCountTable(ctx);
        if (spRecoveryTable == null || spRecoveryTable.size() < level) {
            throw new IllegalArgumentException(
                    "OD 回复 SP 配置表长度不足: 阶段=" + phase
                            + ", 模式=" + ctx.mode()
                            + ", 请求档位=" + level
                            + ", 表长度=" + (spRecoveryTable == null ? 0 : spRecoveryTable.size()));
        }
        if (turnCountTable == null || turnCountTable.size() < level) {
            throw new IllegalArgumentException(
                    "OD 回合数配置表长度不足: 阶段=" + phase
                            + ", 模式=" + ctx.mode()
                            + ", 请求档位=" + level
                            + ", 表长度=" + (turnCountTable == null ? 0 : turnCountTable.size()));
        }

        double maxGauge = maxOdLevel * OD_GAUGE_PER_LEVEL;
        double cost = level * OD_GAUGE_PER_LEVEL;
        // 超出上限的槽量直接丢弃，不参与余额判定
        double effectiveGauge = Math.min(st.odGauge(), maxGauge);
        if (effectiveGauge + OD_EPSILON < cost) {
            throw new IllegalArgumentException(
                    "OD 槽余额不足: 阶段=" + phase
                            + ", 模式=" + ctx.mode()
                            + ", 请求档位=" + level
                            + ", 需要=" + cost + "%"
                            + ", 当前可用=" + effectiveGauge + "%");
        }
        st.setOdGauge(Math.max(0.0, effectiveGauge - cost));

        Integer spGain = spRecoveryTable.get(level - 1);
        if (spGain == null) {
            throw new IllegalArgumentException(
                    "OD 回复 SP 配置非法: 阶段=" + phase + ", 档位=" + level + ", 值为空");
        }
        int effectiveSpGain = st.odSpHealReductionBps() > 0
                ? Math.max(0, (int) Math.floor(spGain * (1.0 - st.odSpHealReductionBps() / 10000.0)))
                : spGain;
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            int cur = st.sp(memberIndex);
            // 开 OD 回复 SP 允许突破自然上限，最高封顶至 OVERCAP_MAX_SP
            if (effectiveSpGain > 0 && cur < OVERCAP_MAX_SP) {
                st.setSp(memberIndex, Math.min(OVERCAP_MAX_SP, cur + effectiveSpGain));
            }
        }

        Integer odTurns = turnCountTable.get(level - 1);
        if (odTurns == null || odTurns <= 0) {
            throw new IllegalArgumentException(
                    "OD 回合数配置非法: 阶段=" + phase
                            + ", 档位=" + level
                            + ", 回合数=" + odTurns);
        }
        return odTurns;
    }

    /**
     * 读取待执行 OD 档位对应的回合数，并校验档位与配置表。
     */
    private static int odTurnCountFor(BattleContext ctx, int level) {
        int maxOdLevel = maxOdLevel(ctx);
        if (level < 1 || level > maxOdLevel) {
            throw new IllegalArgumentException(
                    "待执行 OD 档位非法: " + level
                            + ", 模式=" + ctx.mode()
                            + ", 允许范围=[1, " + maxOdLevel + "]");
        }
        List<Integer> turnCountTable = odTurnCountTable(ctx);
        if (turnCountTable == null || turnCountTable.size() < level) {
            throw new IllegalArgumentException(
                    "OD 回合数配置表长度不足: 待执行档位=" + level
                            + ", 模式=" + ctx.mode()
                            + ", 表长度=" + (turnCountTable == null ? 0 : turnCountTable.size()));
        }
        Integer odTurns = turnCountTable.get(level - 1);
        if (odTurns == null || odTurns <= 0) {
            throw new IllegalArgumentException(
                    "OD 回合数配置非法: 待执行档位=" + level + ", 回合数=" + odTurns);
        }
        return odTurns;
    }

    /**
     * 返回当前模式的开 OD 回复 SP 配置表。
     */
    private static List<Integer> odSpRecoveryTable(BattleContext ctx) {
        return ctx.mode() == BattleMode.EX
                ? ctx.config().exOdSpRecovery()
                : ctx.config().normalOdSpRecovery();
    }

    /**
     * 返回当前模式的 OD 回合数配置表。
     */
    private static List<Integer> odTurnCountTable(BattleContext ctx) {
        return ctx.mode() == BattleMode.EX
                ? ctx.config().exOdTurnCounts()
                : ctx.config().normalOdTurnCounts();
    }

    /**
     * 判断成员是否位于前排站位。
     */
    private static boolean isFrontRow(MutableBattleState st, int memberIndex) {
        for (int position = 0; position < BattleRuntimeState.FRONT_SLOTS; position++) {
            if (st.order(position) == memberIndex) {
                return true;
            }
        }
        return false;
    }

    /**
     * 消耗当前子回合计数：OD 回合递减剩余回合。
     */
    private static void consumeSubTurnCounters(MutableBattleState st, TurnKind currentTurnKind) {
        if (currentTurnKind == TurnKind.OD && st.odTurnsRemaining() > 0) {
            int remaining = st.odTurnsRemaining() - 1;
            st.setOdTurnsRemaining(remaining);
            if (remaining == 0) {
                st.setActiveOdLevel(0);
            }
        }
    }

    /** 进入新回合时同步爆裂与后排行动解锁状态（EXTRA 回合不解锁后排行动）。 */
    private static void syncSynchroBacklineUnlockOnNewTurn(
            BattleContext ctx, MutableBattleState st, TurnKind newTurnKind) {
        if (!ctx.synchro().isActive()) {
            return;
        }
        if (st.synchroGauge() < SynchroConfig.MAX_GAUGE - 1e-9) {
            st.setSynchroBurstActive(false);
            st.setSynchroBacklineActionUnlocked(false);
        } else if (newTurnKind != TurnKind.EXTRA) {
            st.setSynchroBacklineActionUnlocked(true);
        }
    }

    /**
     * 决定下一子回合：追加回合 &gt; 剩余 OD 回合 &gt; 待执行 OD 队列 &gt; 挂起的主回合 &gt; 敌方回合。
     */
    private void advanceTurn(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        if (st.extraTurnMask() != 0) {
            st.setSubTurn(st.subTurn() + 1);
            st.setTurnKind(TurnKind.EXTRA);
            log.add(new TurnEventLog(
                    "TURN_ADVANCE",
                    st.turn(),
                    st.subTurn(),
                    TurnKind.EXTRA,
                    "存在待执行追加回合，跳过敌方回合"));
            return;
        }
        if (st.odTurnsRemaining() > 0) {
            st.setSubTurn(st.subTurn() + 1);
            st.setTurnKind(TurnKind.OD);
            st.decrementSkillCooldowns();
            syncSynchroBacklineUnlockOnNewTurn(ctx, st, TurnKind.OD);
            log.add(new TurnEventLog(
                    "TURN_ADVANCE",
                    st.turn(),
                    st.subTurn(),
                    TurnKind.OD,
                    "OD 剩余 " + st.odTurnsRemaining() + " 回合，跳过敌方回合"));
            return;
        }
        if (st.pendingOdCount() > 0) {
            int nextOdLevel = st.pollPendingOd();
            int odTurnCount = odTurnCountFor(ctx, nextOdLevel);
            st.setActiveOdLevel(nextOdLevel);
            st.setOdTurnsRemaining(odTurnCount);
            st.setSubTurn(st.subTurn() + 1);
            st.setTurnKind(TurnKind.OD);
            st.decrementSkillCooldowns();
            syncSynchroBacklineUnlockOnNewTurn(ctx, st, TurnKind.OD);
            log.add(new TurnEventLog(
                    "TURN_ADVANCE",
                    st.turn(),
                    st.subTurn(),
                    TurnKind.OD,
                    "激活待执行 OD " + nextOdLevel + " 档，跳过敌方回合"));
            return;
        }
        if (st.suspendedNormalTurn()) {
            st.setSuspendedNormalTurn(false);
            st.setSubTurn(st.subTurn() + 1);
            st.setTurnKind(TurnKind.NORMAL);
            // 恢复的主回合同样会实际执行一次非 EXTRA 行动，须递减一次冷却；自然回 SP 由 subTurn == 0 门控不会重复回复。
            st.decrementSkillCooldowns();
            syncSynchroBacklineUnlockOnNewTurn(ctx, st, TurnKind.NORMAL);
            log.add(new TurnEventLog(
                    "TURN_ADVANCE",
                    st.turn(),
                    st.subTurn(),
                    TurnKind.NORMAL,
                    "恢复挂起的主回合，跳过敌方回合"));
            return;
        }

        log.add(new TurnEventLog(
                "ENEMY_TURN",
                st.turn(),
                st.subTurn(),
                currentTurnKind,
                "执行 V1 简化敌方回合"));
        triggerEnemyTurnSummon(ctx, st, currentTurnKind, log);
        onEnemyTurnEnd(ctx, st);
        st.setTurn(st.turn() + 1);
        st.setSubTurn(0);
        st.setTurnKind(TurnKind.NORMAL);
        st.decrementSkillCooldowns();
        syncSynchroBacklineUnlockOnNewTurn(ctx, st, TurnKind.NORMAL);
        log.add(new TurnEventLog(
                "TURN_ADVANCE",
                st.turn(),
                st.subTurn(),
                TurnKind.NORMAL,
                "敌方回合结束，推进到下一主回合"));
    }

    /**
     * 在敌方回合内执行初始阶段（phaseGroup）中首个条件命中的召唤模式条目。
     *
     * <p>V1 仅结算 {@link EnemyGimmickMode#SUMMON} 部位，避免非初始阶段演化技能或非召唤效果介入。</p>
     */
    private void triggerEnemyTurnSummon(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        if (ctx.summonCatalog().isEmpty()
                || ctx.enemy().pattern().isEmpty()
                || ctx.enemy().skills().isEmpty()
                || !st.enemyAlive(0)) {
            return;
        }
        List<EnemyPatternEntryIr> pattern = ctx.enemy().pattern();
        List<CompiledSkill> enemySkills = ctx.enemy().skills();
        String initialPhaseGroup = pattern.getFirst().phaseGroup();
        for (EnemyPatternEntryIr entry : pattern) {
            if (entry == null || entry.preemptive()) {
                continue;
            }
            if (initialPhaseGroup != null
                    && !initialPhaseGroup.isBlank()
                    && !initialPhaseGroup.equals(entry.phaseGroup())) {
                continue;
            }
            if (!entryHasSummonSkill(enemySkills, entry.skillIds())) {
                continue;
            }
            String condition = entry.condition();
            if (condition != null && !condition.isBlank()) {
                BattleDslState dslState = DslStateAdapter.toDslState(
                        ctx, st, BattleRuntimeState.ENEMY_TARGET_INDEX);
                if (!DSL_EVALUATOR.evaluate(condition, dslState)) {
                    continue;
                }
            }
            int aliveBefore = st.aliveEnemyCount();
            for (Integer skillId : entry.skillIds()) {
                if (skillId == null) {
                    continue;
                }
                CompiledSkill skill = findEnemySkill(enemySkills, skillId);
                if (skill == null) {
                    continue;
                }
                EffectSource source = new EffectSource(
                        BattleRuntimeState.ENEMY_TARGET_INDEX,
                        skill.id(),
                        1,
                        BattleRuntimeState.ENEMY_TARGET_INDEX,
                        EffectTiming.ON_ENEMY_TURN_START,
                        false);
                applySummonParts(ctx, st, source, skill.preEffects(), log);
                applySummonParts(ctx, st, source, skill.postEffects(), log);
            }
            int summonedCount = st.aliveEnemyCount() - aliveBefore;
            if (summonedCount > 0) {
                log.add(new TurnEventLog(
                        "ENEMY_SUMMON",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "敌方回合召唤: 模式条目 " + entry.id() + ", 新增子体数 " + summonedCount));
            }
            // 每个敌方回合最多执行 1 条命中的召唤模式条目
            break;
        }
    }

    /** 判断行动模式条目引用的技能列表中是否包含至少一个召唤部位。 */
    private static boolean entryHasSummonSkill(
            List<CompiledSkill> enemySkills, List<Integer> skillIds) {
        for (Integer skillId : skillIds) {
            if (skillId == null) {
                continue;
            }
            CompiledSkill skill = findEnemySkill(enemySkills, skillId);
            if (skill != null
                    && (containsSummonPart(skill.preEffects())
                            || containsSummonPart(skill.postEffects()))) {
                return true;
            }
        }
        return false;
    }

    /** 按技能编号查找敌方技能。 */
    private static CompiledSkill findEnemySkill(List<CompiledSkill> skills, int skillId) {
        for (CompiledSkill skill : skills) {
            if (skill != null && skill.id() == skillId) {
                return skill;
            }
        }
        return null;
    }

    /** 判断部位列表是否包含 SUMMON 原语。 */
    private static boolean containsSummonPart(List<CompiledSkillPart> parts) {
        for (CompiledSkillPart part : parts) {
            if (isSummonPart(part)) {
                return true;
            }
        }
        return false;
    }

    /** 仅结算列表中类型为 SUMMON 的部位。 */
    private void applySummonParts(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            List<CompiledSkillPart> parts,
            List<TurnLogEntry> log) {
        for (CompiledSkillPart part : parts) {
            if (isSummonPart(part)) {
                applyPart(ctx, st, source, part, log);
            }
        }
    }

    /** 判断单个部位是否为敌方召唤原语。 */
    private static boolean isSummonPart(CompiledSkillPart part) {
        return part != null
                && part.primitive() instanceof EffectPrimitive.EnemyShieldAndSummon gimmick
                && gimmick.mode() == EnemyGimmickMode.SUMMON;
    }
}
