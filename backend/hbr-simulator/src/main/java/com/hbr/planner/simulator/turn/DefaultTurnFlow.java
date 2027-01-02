package com.hbr.planner.simulator.turn;

import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.AttackVariant;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.PassiveTriggerSupport;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.SwapOp;
import com.hbr.planner.simulator.SynchroConfig;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.enemy.EnemyTurnExecutor;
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
 * 并在进入时正常递减一次技能冷却（{@code interval_turn}）；{@link TurnKind#EXTRA} 回合推进（{@code advanceTurn}）
 * 以及常规/OD 回合推进同样各递减一次技能冷却。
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

    /** 可激活鬼神状态的角色样式编号（手冢咲 STezuka03）。 */
    private static final int STEZUKA03_STYLE_ID = 1010103;

    /** 可发动魔界骑兵启动（Alt 按钮，每场最多 3 次）的角色样式编号（山胁·波昂·伊瓦尔 BIYamawaki08）。 */
    private static final int BIYAMAWAKI08_STYLE_ID = 1003108;

    /** 激活鬼神状态回复的 OD 槽量百分比。 */
    private static final double OGRE_MODE_OD_GAIN = 15.0;

    /** 按次数退出条件的枚举序号。 */
    private static final int COUNT_EXIT_COND_ORDINAL = EffectExitCond.COUNT.ordinal();

    /** 追击监听状态 ID 快筛缓存目录与开放寻址哈希表（0 为空槽哨兵，仅在目录实例切换时重建）。 */
    private static volatile StatusCatalog additionalHitCacheCatalog;

    private static volatile int[] additionalHitHashTable = new int[0];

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

    private void onOverDriveEnd(BattleContext ctx, MutableBattleState st) {
        if (defaultStatusEngine != null) {
            defaultStatusEngine.onOverDriveEnd(ctx, st);
        } else {
            statusEngine.onOverDriveEnd(ctx, st);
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
        syncAllOutAttackAvailability(ctx, st);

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

        List<SwapOp> swaps = decision.swaps();
        for (int swapIdx = 0; swapIdx < swaps.size(); swapIdx++) {
            SwapOp swap = swaps.get(swapIdx);
            st.swapOrder(swap.posA(), swap.posB());
            log.add(new TurnEventLog(
                    "SWAP",
                    st.turn(),
                    st.subTurn(),
                    currentTurnKind,
                    "换位: 站位 " + swap.posA() + " 与 " + swap.posB() + " 互换"));
        }

        boolean nonTurnAdvancingAbilityActivated = activateRoleAbilities(
                ctx, st, decision.roleAbilityActivations(), currentTurnKind, log);
        int enteringOgreRecoilMask = st.ogreRecoilMask();
        if (nonTurnAdvancingAbilityActivated && decision.actions().isEmpty()) {
            // 单独发动总攻击或魔界骑兵启动不推进回合、不消耗子回合计数与行动位
            return new TurnResult(st.freeze(), log);
        }

        if (currentTurnKind == TurnKind.EXTRA) {
            // 仅在进入行动阶段前消费进入时的追加回合掩码，并记录本步活跃掩码供 DSL 查询；
            // 前置 OD 切换为 OD 回合时 currentTurnKind != EXTRA，因此进入掩码保留至 OD 结束。
            st.setActiveExtraTurnMask(enteringExtraTurnMask);
            st.setExtraTurnMask(st.extraTurnMask() & ~enteringExtraTurnMask);
        }

        int actorMask = 0;
        List<ActionChoice> turnActions = decision.actions();
        List<PendingTrigger> deferredExtraSkillTriggers = null;
        for (int actionIdx = 0; actionIdx < turnActions.size(); actionIdx++) {
            ActionChoice action = turnActions.get(actionIdx);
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
            // 无追击监听状态时跳过行动前快照分配，保证热路径零额外分配
            ActionHitSnapshot hitSnapshot =
                    hasAnyAdditionalHitStatus(ctx, st) ? ActionHitSnapshot.capture(ctx, st) : null;
            // resolve 自行写入日志，流程不得重复追加 outcome.log()
            ActionOutcome outcome = resolveAction(ctx, st, action, log);
            if (outcome != null && !outcome.valid()) {
                throw new IllegalArgumentException("行动结算失败: " + outcome.reason());
            }
            if (outcome != null) {
                deferredExtraSkillTriggers = processAdditionalHitTriggers(
                        ctx,
                        st,
                        currentTurnKind,
                        action,
                        outcome.dpBroken(),
                        outcome.dpBrokenCount(),
                        outcome.actionExecutions(),
                        hitSnapshot,
                        deferredExtraSkillTriggers,
                        log);
                if (outcome.dpBroken()) {
                    syncAllOutAttackAvailability(ctx, st);
                }
            }
            actorMask |= bit;
        }
        if (deferredExtraSkillTriggers != null && !deferredExtraSkillTriggers.isEmpty()) {
            // EX 技能触发的追击被动（如白虎 100260601 全队回 SP）在全员行动结算完成后统一触发，避免前排先动时浪费溢出 SP。
            executePendingTriggers(ctx, st, currentTurnKind, deferredExtraSkillTriggers, log);
        }

        onPlayerTurnEnd(ctx, st, currentTurnKind, actorMask);
        if (enteringOgreRecoilMask != 0) {
            // 仅清除进入本回合时已存在的反噬标记，本回合新产生的反噬顺延至下一回合
            st.setOgreRecoilMask(st.ogreRecoilMask() & ~enteringOgreRecoilMask);
        }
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

        consumeSubTurnCounters(ctx, st, currentTurnKind);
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
        List<SwapOp> swaps = decision.swaps();
        for (int swapIdx = 0; swapIdx < swaps.size(); swapIdx++) {
            SwapOp swap = swaps.get(swapIdx);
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
        List<ActionChoice> decisionActions = decision.actions();
        for (int actionIdx = 0; actionIdx < decisionActions.size(); actionIdx++) {
            ActionChoice action = decisionActions.get(actionIdx);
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
        if (roleAbilityActivations != null && !roleAbilityActivations.isEmpty()) {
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
                if (!activated.add(memberIndex)
                        && ctx.party().get(memberIndex).styleId() != BIYAMAWAKI08_STYLE_ID) {
                    throw new IllegalArgumentException("角色能力激活成员重复: " + memberIndex);
                }
            }
        }
    }

    /**
     * 处理角色能力激活：神威（1004208）、鬼神（1010103）、魔界骑兵启动（1003108）与 P5R 总攻击（1021102/1021203/1021303）。
     *
     * @return 本步骤是否实际发动了不推进回合的主动能力（如 P5R 总攻击或魔界骑兵启动）
     */
    private boolean activateRoleAbilities(
            BattleContext ctx,
            MutableBattleState st,
            List<Integer> memberIndices,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        if (memberIndices == null || memberIndices.isEmpty()) {
            return false;
        }
        boolean nonTurnAdvancingAbilityActivated = false;
        for (int i = 0; i < memberIndices.size(); i++) {
            int memberIndex = memberIndices.get(i);
            PartyMember member = ctx.party().get(memberIndex);
            if (member.styleId() == STEZUKA03_STYLE_ID) {
                activateOgreMode(ctx, st, member, memberIndex, currentTurnKind, log);
                continue;
            }
            if (member.styleId() == BIYAMAWAKI08_STYLE_ID) {
                int remaining = st.machinaDemonRemaining(memberIndex);
                if (remaining <= 0) {
                    throw new IllegalArgumentException(
                            "魔界骑兵启动次数已耗尽或成员未携带该被动: 成员 " + memberIndex);
                }
                if (defaultActionResolver == null) {
                    throw new IllegalArgumentException(
                            "魔界骑兵启动结算需要默认行动结算器支持: 成员 " + memberIndex);
                }
                st.setMachinaDemonRemaining(memberIndex, remaining - 1);
                double machinaDamage = defaultActionResolver.resolveMachinaDemonAttack(
                        ctx, st, memberIndex, log);
                syncAllOutAttackAvailability(ctx, st);
                log.add(new TurnEventLog(
                        "ROLE_ABILITY",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "魔界骑兵启动: 成员 " + memberIndex
                                + ", 剩余次数 " + (remaining - 1)
                                + ", 总伤害 " + Math.round(machinaDamage)));
                nonTurnAdvancingAbilityActivated = true;
                continue;
            }
            if (isP5rAllOutMember(member)) {
                if (!st.allOutAttackAvailable() || st.allOutAttackUsed()) {
                    throw new IllegalArgumentException(
                            "总攻击窗口当前不可用或本场战斗已发动过总攻击: 成员 " + memberIndex);
                }
                if (!hasKnockDownEnemy(st)) {
                    throw new IllegalArgumentException(
                            "总攻击需要至少一名存活敌方处于破盾倒地状态: 成员 " + memberIndex);
                }
                if (defaultActionResolver == null) {
                    throw new IllegalArgumentException(
                            "总攻击结算需要默认行动结算器支持: 成员 " + memberIndex);
                }
                double allOutDamage = defaultActionResolver.resolveAllOutAttack(
                        ctx, st, memberIndex, log);
                st.setAllOutAttackAvailable(false);
                st.setAllOutAttackUsed(true);
                log.add(new TurnEventLog(
                        "ROLE_ABILITY",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "发动总攻击: 成员 " + memberIndex + ", 总伤害 " + Math.round(allOutDamage)));
                nonTurnAdvancingAbilityActivated = true;
                continue;
            }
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
        return nonTurnAdvancingAbilityActivated;
    }

    /** 激活鬼神状态：回复 OD、解除自身减益并计数、全额回复 DP、置位标记并记录日志。 */
    private static void activateOgreMode(
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            int memberIndex,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        if (st.ogreMode(memberIndex)) {
            throw new IllegalArgumentException("成员已处于鬼神状态，不能重复激活: " + memberIndex);
        }
        st.setOdGauge(st.odGauge() + OGRE_MODE_OD_GAIN);
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            if (st.statusTarget(index) != memberIndex || st.statusPassive(index)) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            if (ir != null
                    && ("Debuff".equals(ir.category()) || StatusCatalog.isAilmentStatus(ir))) {
                st.removeStatus(index);
                st.incrementRemoveDebuffCount(memberIndex);
            }
        }
        st.setDp(memberIndex, member.stats().maxDp());
        st.setOgreMode(memberIndex, true);
        log.add(new TurnEventLog(
                "ROLE_ABILITY",
                st.turn(),
                st.subTurn(),
                currentTurnKind,
                "激活鬼神状态: 成员 " + memberIndex));
    }

    /** 显式解除指定成员的鬼神状态，并置入持续 1 回合的反噬无法行动标记。 */
    public static void deactivateOgreMode(
            MutableBattleState st,
            int memberIndex,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        if (!st.ogreMode(memberIndex)) {
            return;
        }
        st.setOgreMode(memberIndex, false);
        st.setOgreRecoil(memberIndex, true);
        if (log != null) {
            log.add(new TurnEventLog(
                    "ROLE_ABILITY",
                    st.turn(),
                    st.subTurn(),
                    currentTurnKind,
                    "解除鬼神状态，进入 1 回合反噬无法行动"));
        }
    }

    /** 判断成员是否为 P5R 总攻击联动样式。 */
    public static boolean isP5rAllOutMember(PartyMember member) {
        if (member == null) {
            return false;
        }
        int styleId = member.styleId();
        return styleId == 1021102 || styleId == 1021203 || styleId == 1021303;
    }

    /** 判断队伍是否包含至少一名 P5R 总攻击联动成员。 */
    public static boolean hasP5rAllOutMember(BattleContext ctx) {
        for (int index = 0; index < ctx.partySize(); index++) {
            if (isP5rAllOutMember(ctx.party().get(index))) {
                return true;
            }
        }
        return false;
    }

    /** 同步总攻击可用窗口：存在存活且倒地计数大于 0 的敌方槽位时开启，单场战斗最多开启一次且已用后不再开启。 */
    public static void syncAllOutAttackAvailability(BattleContext ctx, MutableBattleState st) {
        if (st.allOutAttackUsed() || !hasP5rAllOutMember(ctx)) {
            return;
        }
        if (!st.allOutAttackAvailable() && hasKnockDownEnemy(st)) {
            st.setAllOutAttackAvailable(true);
        }
    }

    private static boolean hasKnockDownEnemy(MutableBattleState st) {
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (st.enemyAlive(slot) && st.enemyBreakDownTurn(slot) > 0) {
                return true;
            }
        }
        return false;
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
            List<CompiledPassive> rawPassives = member.passives();
            if (rawPassives.isEmpty()) {
                continue;
            }
            // 先做零分配快筛，避免无回合开始被动时触发 activePassives 的 List/Map 分配。
            boolean hasTurnStart = false;
            for (int i = 0; i < rawPassives.size(); i++) {
                CompiledPassive p = rawPassives.get(i);
                if (p != null && isTurnStartTiming(p.timing(), currentTurnKind, st.subTurn())) {
                    hasTurnStart = true;
                    break;
                }
            }
            if (!hasTurnStart) {
                continue;
            }
            List<CompiledPassive> passives = PassiveTriggerSupport.activePassives(member);
            if (passives.isEmpty()) {
                continue;
            }
            // 同一成员在状态未变更时复用主体作用域，每个主体仅浅拷贝一个 BattleDslState；被动执行后保守失效。
            DslStateAdapter.SubjectScope scope = null;
            for (int i = 0; i < passives.size(); i++) {
                CompiledPassive passive = passives.get(i);
                EffectTiming timing = passive.timing();
                if (!isTurnStartTiming(timing, currentTurnKind, st.subTurn())) {
                    continue;
                }
                String condition = passive.condition();
                if (condition != null && !condition.isBlank()) {
                    if (scope == null) {
                        scope = DslStateAdapter.openScope(ctx, st);
                    }
                    if (!DSL_EVALUATOR.evaluate(condition, scope.stateFor(member.index()))) {
                        continue;
                    }
                }
                PassiveTriggerSupport.applyPassiveParts(
                        ctx, st, effectApplier, member, passive, timing, log);
                scope = null;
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
     * {@link EffectTiming#ON_EVERY_TURN} 仅在普通主回合开头（subTurn == 0）触发，避免在追加回合（EXTRA）或 OD 中重复回 SP；
     * 需在特殊回合也触发的被动由 {@link EffectTiming#ON_EVERY_TURN_INCLUDE_SPECIAL} 覆盖。
     */
    private static boolean isTurnStartTiming(EffectTiming timing, TurnKind currentTurnKind, int subTurn) {
        return (timing == EffectTiming.ON_EVERY_TURN && currentTurnKind == TurnKind.NORMAL && subTurn == 0)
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
            List<CompiledPassive> rawPassives = member.passives();
            if (rawPassives.isEmpty()) {
                continue;
            }
            boolean hasOdStart = false;
            for (int i = 0; i < rawPassives.size(); i++) {
                CompiledPassive p = rawPassives.get(i);
                if (p != null && p.timing() == EffectTiming.ON_OVERDRIVE_START) {
                    hasOdStart = true;
                    break;
                }
            }
            if (!hasOdStart) {
                continue;
            }
            List<CompiledPassive> passives = PassiveTriggerSupport.activePassives(member);
            if (passives.isEmpty()) {
                continue;
            }
            DslStateAdapter.SubjectScope scope = null;
            for (int i = 0; i < passives.size(); i++) {
                CompiledPassive passive = passives.get(i);
                if (passive.timing() != EffectTiming.ON_OVERDRIVE_START) {
                    continue;
                }
                String condition = passive.condition();
                if (condition != null && !condition.isBlank()) {
                    if (scope == null) {
                        scope = DslStateAdapter.openScope(ctx, st);
                    }
                    if (!DSL_EVALUATOR.evaluate(condition, scope.stateFor(member.index()))) {
                        continue;
                    }
                }
                PassiveTriggerSupport.applyPassiveParts(
                        ctx, st, effectApplier, member, passive, EffectTiming.ON_OVERDRIVE_START, log);
                scope = null;
                log.add(new TurnEventLog(
                        "PASSIVE_TRIGGER",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "触发 OD 开始被动: 成员 " + member.index() + ", 被动 " + passive.id()));
            }
        }
    }

    /** 快照收集的待执行追击触发项，附带定位监听器状态与计数所需的元数据。 */
    private record PendingTrigger(
            int ownerIndex,
            int targetIndex,
            String type,
            int typeId,
            int statusId,
            boolean countLimited,
            CompiledPassive matchedPassive) {
    }

    /** 行动前追击事件快照：仅在状态池存在追击监听状态时分配。 */
    private static final class ActionHitSnapshot {
        final int[] spBefore;
        final int[] tokenBefore;
        final double odBefore;
        final int buffCountBefore;
        final int debuffCountBefore;
        final int removeDebuffCountSumBefore;
        final int enemyAliveMaskBefore;
        final double[] enemyDpBefore;
        final int[] enemyDebuffCountBefore;

        private ActionHitSnapshot(
                int[] spBefore,
                int[] tokenBefore,
                double odBefore,
                int buffCountBefore,
                int debuffCountBefore,
                int removeDebuffCountSumBefore,
                int enemyAliveMaskBefore,
                double[] enemyDpBefore,
                int[] enemyDebuffCountBefore) {
            this.spBefore = spBefore;
            this.tokenBefore = tokenBefore;
            this.odBefore = odBefore;
            this.buffCountBefore = buffCountBefore;
            this.debuffCountBefore = debuffCountBefore;
            this.removeDebuffCountSumBefore = removeDebuffCountSumBefore;
            this.enemyAliveMaskBefore = enemyAliveMaskBefore;
            this.enemyDpBefore = enemyDpBefore;
            this.enemyDebuffCountBefore = enemyDebuffCountBefore;
        }

        static ActionHitSnapshot capture(BattleContext ctx, MutableBattleState st) {
            int partySize = ctx.partySize();
            int[] spBefore = new int[partySize];
            int[] tokenBefore = new int[partySize];
            for (int index = 0; index < partySize; index++) {
                spBefore[index] = st.sp(index);
                tokenBefore[index] = st.token(index);
            }
            double[] enemyDpBefore = new double[BattleRuntimeState.MAX_ENEMY_SLOTS];
            for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
                enemyDpBefore[slot] = st.enemyDp(slot);
            }
            return new ActionHitSnapshot(
                    spBefore,
                    tokenBefore,
                    st.odGauge(),
                    countPoolCategory(ctx, st, true),
                    countPoolCategory(ctx, st, false),
                    removeDebuffSum(ctx, st),
                    enemyAliveMask(st),
                    enemyDpBefore,
                    enemyDebuffCounts(ctx, st));
        }
    }

    /** 敌方回合前快照：用于受击追击与敌方回 DP 追击判定。 */
    private static final class EnemyTurnHitSnapshot {
        final double[] dpBefore;
        final double[] hpBefore;
        final double[] enemyDpBefore;

        private EnemyTurnHitSnapshot(double[] dpBefore, double[] hpBefore, double[] enemyDpBefore) {
            this.dpBefore = dpBefore;
            this.hpBefore = hpBefore;
            this.enemyDpBefore = enemyDpBefore;
        }

        static EnemyTurnHitSnapshot capture(BattleContext ctx, MutableBattleState st) {
            int partySize = ctx.partySize();
            double[] dpBefore = new double[partySize];
            double[] hpBefore = new double[partySize];
            for (int index = 0; index < partySize; index++) {
                dpBefore[index] = st.dp(index);
                hpBefore[index] = st.hp(index);
            }
            double[] enemyDpBefore = new double[BattleRuntimeState.MAX_ENEMY_SLOTS];
            for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
                enemyDpBefore[slot] = st.enemyDp(slot);
            }
            return new EnemyTurnHitSnapshot(dpBefore, hpBefore, enemyDpBefore);
        }
    }

    /** 状态池是否存在任意 {@code AdditionalHit*} 监听状态（热路径哈希快筛，零分配无装箱）。 */
    public static boolean hasAnyAdditionalHitStatus(BattleContext ctx, MutableBattleState st) {
        int statusCount = st.statusCount();
        if (statusCount == 0) {
            return false;
        }
        int[] table = additionalHitHashTable;
        if (additionalHitCacheCatalog != ctx.statusCatalog()) {
            table = rebuildAdditionalHitHashTable(ctx.statusCatalog());
        }
        int mask = table.length - 1;
        if (mask <= 0) {
            return false;
        }
        for (int index = 0; index < statusCount; index++) {
            int id = st.statusId(index);
            int slot = id & mask;
            int probe;
            while ((probe = table[slot]) != 0) {
                if (probe == id) {
                    return true;
                }
                slot = (slot + 1) & mask;
            }
        }
        return false;
    }

    private static int[] rebuildAdditionalHitHashTable(StatusCatalog catalog) {
        List<SpecialStatusIr> all = catalog.all();
        int count = 0;
        for (SpecialStatusIr ir : all) {
            if (ir != null && ir.id() != 0 && ir.type() != null && ir.type().startsWith("AdditionalHit")) {
                count++;
            }
        }
        int capacity = count == 0 ? 2 : Integer.highestOneBit(count * 4 - 1) << 1;
        int[] table = new int[capacity];
        int mask = capacity - 1;
        for (SpecialStatusIr ir : all) {
            if (ir != null && ir.id() != 0 && ir.type() != null && ir.type().startsWith("AdditionalHit")) {
                int slot = ir.id() & mask;
                while (table[slot] != 0 && table[slot] != ir.id()) {
                    slot = (slot + 1) & mask;
                }
                table[slot] = ir.id();
            }
        }
        additionalHitHashTable = table;
        additionalHitCacheCatalog = catalog;
        return table;
    }

    /**
     * 处理行动结算后的追击触发监听器：先快照匹配项并执行第一轮非 Pursuit 触发，
     * 若第一轮实际触发了任意监听器，再对当前状态池做第二轮 Pursuit 扫描（不递归触发 Pursuit 自身）。
     */
    private List<PendingTrigger> processAdditionalHitTriggers(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            ActionChoice action,
            boolean dpBroken,
            int dpBrokenCount,
            int actionExecutions,
            ActionHitSnapshot snapshot,
            List<PendingTrigger> deferredExtraSkillTriggers,
            List<TurnLogEntry> log) {
        if (snapshot == null || st.statusCount() == 0) {
            return deferredExtraSkillTriggers;
        }
        int statusSnapshot = st.statusCount();
        int partySize = ctx.partySize();
        int actorIndex = action.memberIndex();
        PartyMember actor = ctx.party().get(actorIndex);
        CompiledSkill skill = findSkill(actor, action.skillId());
        if (skill != null && st.skillFormOverrideCount() > 0) {
            skill = DefaultActionResolver.resolveRuntimeSkillOverride(actor, skill, actorIndex, st);
        }
        boolean hasZone = st.zoneElement() != null && !st.zoneElement().isBlank();
        boolean attackAction = isAttackAction(action, skill);
        int killCount = computeKilledCount(st, snapshot.enemyAliveMaskBefore);
        boolean buffReduced = countPoolCategory(ctx, st, true) < snapshot.buffCountBefore;
        boolean debuffReduced = countPoolCategory(ctx, st, false) < snapshot.debuffCountBefore
                || removeDebuffSum(ctx, st) > snapshot.removeDebuffCountSumBefore;
        boolean odPointDown = action.skillId() >= 0 && skill != null
                && (st.odGauge() < snapshot.odBefore - OD_EPSILON || skillHasOdPointDown(skill));
        boolean enemyDpHealed = anyEnemyDpIncreased(st, snapshot.enemyDpBefore);
        boolean tokenDecreased = anyTokenDecreased(ctx, st, snapshot.tokenBefore);
        boolean tokenIncreased = anyTokenIncreased(ctx, st, snapshot.tokenBefore);
        boolean enemyDebuffAdded = action.skillId() >= 0 && skill != null
                && anyEnemyDebuffIncreased(ctx, st, snapshot.enemyDebuffCountBefore);

        List<PendingTrigger> pendingTriggers = null;
        for (int index = 0; index < statusSnapshot; index++) {
            int targetIndex = st.statusTarget(index);
            if (targetIndex < 0 || targetIndex >= partySize) {
                continue;
            }
            SpecialStatusIr ir = ctx.statusCatalog().rawById(st.statusId(index));
            if (ir == null) {
                continue;
            }
            String type = ir.type();
            if (!type.startsWith("AdditionalHit")) {
                continue;
            }
            boolean countLimited = st.statusExitCond(index) == COUNT_EXIT_COND_ORDINAL;
            if (countLimited && st.statusRemaining(index) <= 0) {
                continue;
            }
            int statusId = st.statusId(index);
            int typeId = ir.typeId() > 0 ? ir.typeId() : ir.id();
            int rawOwner = st.statusOwner(index);
            int ownerIndex = (rawOwner >= 0 && rawOwner < partySize) ? rawOwner : targetIndex;

            if ("AdditionalHitOnHealedSpWithoutSelfHeal".equals(type)) {
                // 仅由其他友方的主动技能（非普攻）使自身 SP 实际上升时触发，保留不可自回语义
                if (action.skillId() < 0
                        || targetIndex == actorIndex
                        || st.sp(targetIndex) <= snapshot.spBefore[targetIndex]) {
                    continue;
                }
                List<CompiledPassive> matchedPassives =
                        resolveAllTriggerPassives(ctx.party().get(ownerIndex), type);
                if (matchedPassives.isEmpty()) {
                    pendingTriggers = appendTrigger(pendingTriggers, new PendingTrigger(
                            ownerIndex, targetIndex, type, typeId, statusId, countLimited, null));
                } else {
                    for (CompiledPassive matchedPassive : matchedPassives) {
                        pendingTriggers = appendTrigger(pendingTriggers, new PendingTrigger(
                                ownerIndex, targetIndex, type, typeId, statusId, countLimited, matchedPassive));
                    }
                }
                continue;
            }
            // Pursuit 留待第二轮扫描，Attacked 仅在敌方回合受击后处理
            if ("AdditionalHitOnPursuit".equals(type) || "AdditionalHitOnAttacked".equals(type)) {
                continue;
            }
            if (targetIndex != actorIndex && !isTeamWideTriggerType(type)) {
                continue;
            }

            if ("AdditionalHitOnSpecifiedSkill".equals(type)) {
                CompiledPassive specifiedPassive =
                        resolveTriggerPassive(ctx.party().get(ownerIndex), type, st.statusValue(index));
                if (skill != null && specifiedPassive != null
                        && matchesSpecifiedSkill(specifiedPassive.parts().getFirst(), skill)) {
                    pendingTriggers = appendTrigger(pendingTriggers, new PendingTrigger(
                            ownerIndex, targetIndex, type, typeId, statusId, countLimited, specifiedPassive));
                }
                continue;
            }

            int executions = Math.max(1, actionExecutions);
            int times = switch (type) {
                case "AdditionalHitOnBreaking" -> dpBrokenCount > 0 ? dpBrokenCount : (dpBroken ? 1 : 0);
                case "AdditionalHitOnZone" -> hasZone ? 1 : 0;
                case "AdditionalHitOnWeak" -> skillHitsWeakness(ctx, actor, skill) ? 1 : 0;
                case "AdditionalHitOnExtraSkill" -> isExtraSkill(skill) ? executions : 0;
                case "AdditionalHitOnAttacking" -> attackAction ? executions : 0;
                case "AdditionalHitOnKill" -> killCount > 0 ? 1 : 0;
                case "AdditionalHitOnKillCount" -> killCount;
                case "AdditionalHitOnRemovingBuff" -> buffReduced ? 1 : 0;
                case "AdditionalHitOnRemovingDebuff" -> debuffReduced ? 1 : 0;
                case "AdditionalHitOnOverDrivePointDownSkill" -> odPointDown ? 1 : 0;
                case "AdditionalHitOnHealedDpEnemy" -> enemyDpHealed ? 1 : 0;
                case "AdditionalHitOnExtraSkillAll" -> isExtraSkill(skill) ? executions : 0;
                case "AdditionalHitOnConsumeTokenAll" -> tokenDecreased ? 1 : 0;
                case "AdditionalHitOnTokenSetAll" -> tokenIncreased ? 1 : 0;
                case "AdditionalHitOnDebuff" -> enemyDebuffAdded ? 1 : 0;
                default -> 0;
            };
            if (times <= 0) {
                continue;
            }
            CompiledPassive matchedPassive =
                    resolveTriggerPassive(ctx.party().get(ownerIndex), type, st.statusValue(index));
            boolean deferUntilTurnEnd = "AdditionalHitOnExtraSkill".equals(type)
                    || "AdditionalHitOnExtraSkillAll".equals(type);
            for (int count = 0; count < times; count++) {
                PendingTrigger trigger = new PendingTrigger(
                        ownerIndex, targetIndex, type, typeId, statusId, countLimited, matchedPassive);
                if (deferUntilTurnEnd) {
                    deferredExtraSkillTriggers = appendTrigger(deferredExtraSkillTriggers, trigger);
                } else {
                    pendingTriggers = appendTrigger(pendingTriggers, trigger);
                }
            }
        }

        int roundOneExecuted = executePendingTriggers(ctx, st, currentTurnKind, pendingTriggers, log);
        if (roundOneExecuted > 0) {
            List<PendingTrigger> pursuitTriggers = collectPursuitTriggers(ctx, st, actorIndex);
            if (pursuitTriggers != null && !pursuitTriggers.isEmpty()) {
                executePendingTriggers(ctx, st, currentTurnKind, pursuitTriggers, log);
            }
        }
        return deferredExtraSkillTriggers;
    }

    /** 敌方回合结束后检查受击成员（Attacked）与敌方 DP 回复（HealedDpEnemy）追击。 */
    private void processEnemyTurnAdditionalHitTriggers(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            EnemyTurnHitSnapshot snapshot,
            List<TurnLogEntry> log) {
        if (snapshot == null || st.statusCount() == 0) {
            return;
        }
        int partySize = ctx.partySize();
        boolean enemyDpHealed = anyEnemyDpIncreased(st, snapshot.enemyDpBefore);
        List<PendingTrigger> pendingTriggers = null;

        for (int index = 0; index < st.statusCount(); index++) {
            int targetIndex = st.statusTarget(index);
            if (targetIndex < 0 || targetIndex >= partySize) {
                continue;
            }
            SpecialStatusIr ir = ctx.statusCatalog().rawById(st.statusId(index));
            if (ir == null) {
                continue;
            }
            String type = ir.type();
            boolean onAttacked = "AdditionalHitOnAttacked".equals(type);
            boolean onHealedEnemyDp = "AdditionalHitOnHealedDpEnemy".equals(type) && enemyDpHealed;
            if (!onAttacked && !onHealedEnemyDp) {
                continue;
            }
            boolean countLimited = st.statusExitCond(index) == COUNT_EXIT_COND_ORDINAL;
            if (countLimited && st.statusRemaining(index) <= 0) {
                continue;
            }
            if (onAttacked) {
                boolean damaged = st.dp(targetIndex) < snapshot.dpBefore[targetIndex] - OD_EPSILON
                        || st.hp(targetIndex) < snapshot.hpBefore[targetIndex] - OD_EPSILON;
                if (!damaged) {
                    continue;
                }
            }
            int rawOwner = st.statusOwner(index);
            int ownerIndex = (rawOwner >= 0 && rawOwner < partySize) ? rawOwner : targetIndex;
            CompiledPassive matchedPassive =
                    resolveTriggerPassive(ctx.party().get(ownerIndex), type, st.statusValue(index));
            int typeId = ir.typeId() > 0 ? ir.typeId() : ir.id();
            pendingTriggers = appendTrigger(pendingTriggers, new PendingTrigger(
                    ownerIndex, targetIndex, type, typeId, st.statusId(index), countLimited, matchedPassive));
        }
        executePendingTriggers(ctx, st, currentTurnKind, pendingTriggers, log);
    }

    /** 第二轮扫描当前状态池中行动者身上的 Pursuit 监听器（严禁 Pursuit 触发 Pursuit 递归）。 */
    private static List<PendingTrigger> collectPursuitTriggers(
            BattleContext ctx, MutableBattleState st, int actorIndex) {
        List<PendingTrigger> result = null;
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = 0; index < st.statusCount(); index++) {
            int targetIndex = st.statusTarget(index);
            if (targetIndex != actorIndex) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            if (ir == null || !"AdditionalHitOnPursuit".equals(ir.type())) {
                continue;
            }
            boolean countLimited = st.statusExitCond(index) == COUNT_EXIT_COND_ORDINAL;
            if (countLimited && st.statusRemaining(index) <= 0) {
                continue;
            }
            int rawOwner = st.statusOwner(index);
            int ownerIndex = (rawOwner >= 0 && rawOwner < ctx.partySize()) ? rawOwner : targetIndex;
            CompiledPassive matchedPassive =
                    resolveTriggerPassive(ctx.party().get(ownerIndex),
                            "AdditionalHitOnPursuit", st.statusValue(index));
            int typeId = ir.typeId() > 0 ? ir.typeId() : ir.id();
            result = appendTrigger(result, new PendingTrigger(
                    ownerIndex, targetIndex, "AdditionalHitOnPursuit",
                    typeId, st.statusId(index), countLimited, matchedPassive));
        }
        return result;
    }

    /** 执行待触发列表：按实际索引定位 COUNT 监听器扣减次数、执行载荷、累加追击次数并写日志。 */
    private int executePendingTriggers(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            List<PendingTrigger> pendingTriggers,
            List<TurnLogEntry> log) {
        if (pendingTriggers == null || pendingTriggers.isEmpty()) {
            return 0;
        }
        int executed = 0;
        for (int triggerIdx = 0; triggerIdx < pendingTriggers.size(); triggerIdx++) {
            PendingTrigger trigger = pendingTriggers.get(triggerIdx);
            if (trigger.countLimited()) {
                int currentIndex = findCountListenerIndex(
                        ctx, st, trigger.statusId(), trigger.targetIndex(), trigger.type());
                if (currentIndex < 0) {
                    continue;
                }
                int remaining = st.statusRemaining(currentIndex);
                if (remaining <= 0) {
                    st.removeStatus(currentIndex);
                    continue;
                }
                if (remaining == 1) {
                    st.removeStatus(currentIndex);
                } else {
                    st.updateStatus(currentIndex, st.statusValue(currentIndex), remaining - 1);
                }
            }

            CompiledPassive matchedPassive = trigger.matchedPassive();
            if (matchedPassive != null) {
                List<CompiledSkillPart> parts = matchedPassive.parts();
                for (int partIndex = 1; partIndex < parts.size(); partIndex++) {
                    CompiledSkillPart payloadPart = parts.get(partIndex);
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
                if (log != null) {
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
                if (log != null) {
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
            st.incrementAdditionalHitCount(trigger.targetIndex(), trigger.typeId());
            executed++;
        }
        return executed;
    }

    /** 按状态编号、目标与触发类型在当前状态池中重新定位 COUNT 监听器下标，避免载荷平移下标后误改状态。 */
    private static int findCountListenerIndex(
            BattleContext ctx, MutableBattleState st, int statusId, int targetIndex, String type) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusId(index) != statusId
                    || st.statusTarget(index) != targetIndex
                    || st.statusExitCond(index) != COUNT_EXIT_COND_ORDINAL) {
                continue;
            }
            if (type == null || type.isEmpty()) {
                return index;
            }
            SpecialStatusIr ir = ctx.statusCatalog().rawById(st.statusId(index));
            if (ir != null && type.equals(ir.type())) {
                return index;
            }
        }
        return -1;
    }

    private static List<PendingTrigger> appendTrigger(
            List<PendingTrigger> list, PendingTrigger trigger) {
        if (list == null) {
            list = new ArrayList<>();
        }
        list.add(trigger);
        return list;
    }

    private static boolean isTeamWideTriggerType(String type) {
        return switch (type) {
            case "AdditionalHitOnExtraSkillAll",
                 "AdditionalHitOnConsumeTokenAll",
                 "AdditionalHitOnTokenSetAll",
                 "AdditionalHitOnHealedDpEnemy" -> true;
            default -> false;
        };
    }

    private static int countPoolCategory(BattleContext ctx, MutableBattleState st, boolean buff) {
        StatusCatalog catalog = ctx.statusCatalog();
        String category = buff ? "Buff" : "Debuff";
        int count = 0;
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusPassive(index)) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            if (ir != null && category.equals(ir.category())) {
                count++;
            }
        }
        return count;
    }

    private static int removeDebuffSum(BattleContext ctx, MutableBattleState st) {
        int sum = 0;
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            sum += st.removeDebuffCount(memberIndex);
        }
        return sum;
    }

    private static int enemyAliveMask(MutableBattleState st) {
        int mask = 0;
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (st.enemyAlive(slot)) {
                mask |= 1 << slot;
            }
        }
        return mask;
    }

    private static int computeKilledCount(MutableBattleState st, int aliveMaskBefore) {
        int killed = 0;
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if ((aliveMaskBefore & (1 << slot)) != 0 && !st.enemyAlive(slot)) {
                killed++;
            }
        }
        return killed;
    }

    private static boolean anyTokenDecreased(
            BattleContext ctx, MutableBattleState st, int[] tokenBefore) {
        for (int index = 0; index < ctx.partySize(); index++) {
            if (st.token(index) < tokenBefore[index]) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyTokenIncreased(
            BattleContext ctx, MutableBattleState st, int[] tokenBefore) {
        for (int index = 0; index < ctx.partySize(); index++) {
            if (st.token(index) > tokenBefore[index]) {
                return true;
            }
        }
        return false;
    }

    private static boolean anyEnemyDpIncreased(MutableBattleState st, double[] enemyDpBefore) {
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (st.enemyDp(slot) > enemyDpBefore[slot] + OD_EPSILON) {
                return true;
            }
        }
        return false;
    }

    private static int[] enemyDebuffCounts(BattleContext ctx, MutableBattleState st) {
        int[] counts = new int[BattleRuntimeState.MAX_ENEMY_SLOTS];
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusPassive(index)) {
                continue;
            }
            int slot = BattleRuntimeState.enemySlotFromTargetIndex(st.statusTarget(index));
            if (slot < 0) {
                continue;
            }
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            if (ir != null && "Debuff".equals(ir.category())) {
                counts[slot]++;
            }
        }
        return counts;
    }

    private static boolean anyEnemyDebuffIncreased(
            BattleContext ctx, MutableBattleState st, int[] enemyDebuffBefore) {
        int[] current = enemyDebuffCounts(ctx, st);
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (current[slot] > enemyDebuffBefore[slot]) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAttackAction(ActionChoice action, CompiledSkill skill) {
        if (action.skillId() < 0) {
            return true;
        }
        if (skill == null) {
            return false;
        }
        if (hasEnemyAttackParts(skill.attackParts())) {
            return true;
        }
        List<CompiledSkillPart> preParts = skill.preEffects();
        for (int i = 0; i < preParts.size(); i++) {
            List<CompiledSkill> branches = preParts.get(i).branches();
            for (int j = 0; j < branches.size(); j++) {
                CompiledSkill branch = branches.get(j);
                if (branch != null && hasEnemyAttackParts(branch.attackParts())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean hasEnemyAttackParts(List<CompiledSkillPart> parts) {
        for (int i = 0; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (part != null
                    && part.primitive() instanceof EffectPrimitive.SkillAttack attack
                    && attack.variant() != AttackVariant.SELF_DAMAGE) {
                return true;
            }
        }
        return false;
    }

    private static boolean skillHasOdPointDown(CompiledSkill skill) {
        if (partsHaveOdPointDown(skill.preEffects())
                || partsHaveOdPointDown(skill.attackParts())
                || partsHaveOdPointDown(skill.postEffects())) {
            return true;
        }
        List<CompiledSkillPart> preParts = skill.preEffects();
        for (int i = 0; i < preParts.size(); i++) {
            List<CompiledSkill> branches = preParts.get(i).branches();
            for (int j = 0; j < branches.size(); j++) {
                CompiledSkill branch = branches.get(j);
                if (branch != null && (partsHaveOdPointDown(branch.preEffects())
                        || partsHaveOdPointDown(branch.attackParts())
                        || partsHaveOdPointDown(branch.postEffects()))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean partsHaveOdPointDown(List<CompiledSkillPart> parts) {
        for (int i = 0; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (part == null) {
                continue;
            }
            if (part.primitive() instanceof EffectPrimitive.ModifyOverDrive modifyOd
                    && (modifyOd.mode() == OdModifyMode.POINT_DOWN
                            || "OverDrivePointDown".equals(modifyOd.sourceSkillType()))) {
                return true;
            }
        }
        return false;
    }

    /** 返回指定成员当前生效的全部同类型追击被动（用于支持单成员同时持有多个受他人回 SP 被动）。 */
    private static List<CompiledPassive> resolveAllTriggerPassives(PartyMember owner, String type) {
        List<CompiledPassive> actives = PassiveTriggerSupport.activePassives(owner);
        if (actives.isEmpty()) {
            return List.of();
        }
        List<CompiledPassive> matched = new ArrayList<>();
        for (int i = 0; i < actives.size(); i++) {
            CompiledPassive passive = actives.get(i);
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
        List<SkillLoadout> skills = actor.skills();
        for (int i = 0; i < skills.size(); i++) {
            SkillLoadout loadout = skills.get(i);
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
            for (int i = 0; i < actives.size(); i++) {
                CompiledPassive passive = actives.get(i);
                if (passive.id() == passiveId && PassiveTriggerSupport.isAdditionalHitTriggerPassive(passive)) {
                    return passive;
                }
            }
        }
        for (int i = 0; i < actives.size(); i++) {
            CompiledPassive passive = actives.get(i);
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

    /**
     * 判断技能是否为真正的 EX 技能（主数据 {@code is_restricted=1} 同时包含部分角色专属常规技
     * {@code Skill01..Skill49}，需结合 {@code Skill50+} 命名过滤；非 {@code SkillDD} 命名回退为 {@code true}）。
     */
    private static boolean isExtraSkill(CompiledSkill skill) {
        if (skill == null || !skill.restricted()) {
            return false;
        }
        String label = skill.label();
        if (label != null) {
            int idx = label.indexOf("Skill");
            if (idx >= 0 && idx + 6 < label.length()) {
                char tens = label.charAt(idx + 5);
                char ones = label.charAt(idx + 6);
                if (Character.isDigit(tens) && Character.isDigit(ones)) {
                    return tens >= '5';
                }
            }
        }
        return true;
    }

    /** 判断指定技能触发器是否匹配当前释放的技能编号或标签。 */
    private static boolean matchesSpecifiedSkill(CompiledSkillPart triggerPart, CompiledSkill skill) {
        if (triggerPart == null || skill == null) {
            return false;
        }
        if (triggerPart.strval() != null && triggerPart.strval().contains(skill.id())) {
            return true;
        }
        if (triggerPart.strvalTexts() != null && !triggerPart.strvalTexts().isEmpty()) {
            String idText = String.valueOf(skill.id());
            String label = skill.label();
            for (String entry : triggerPart.strvalTexts()) {
                if (entry == null || entry.isBlank()) {
                    continue;
                }
                if (entry.equals(idText) || (label != null && !label.isBlank() && entry.equals(label))) {
                    return true;
                }
            }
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
     * 消耗当前子回合计数：OD 回合递减剩余回合；无续接 OD 时触发 OVER_DRIVE_END 清理。
     */
    private void consumeSubTurnCounters(
            BattleContext ctx, MutableBattleState st, TurnKind currentTurnKind) {
        if (currentTurnKind == TurnKind.OD && st.odTurnsRemaining() > 0) {
            int remaining = st.odTurnsRemaining() - 1;
            st.setOdTurnsRemaining(remaining);
            if (remaining == 0) {
                st.setActiveOdLevel(0);
                if (st.pendingOdCount() == 0) {
                    onOverDriveEnd(ctx, st);
                }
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
            // 技能冷却（interval_turn）按玩家行动回合推进，EXTRA 回合同样递减一次冷却。
            st.decrementSkillCooldowns();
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
                "执行完整敌方回合"));
        EnemyTurnHitSnapshot enemyTurnSnapshot = hasAnyAdditionalHitStatus(ctx, st)
                ? EnemyTurnHitSnapshot.capture(ctx, st)
                : null;
        EnemyTurnExecutor.executeEnemyTurn(
                ctx, st, statusEngine, defaultStatusEngine, effectApplier, currentTurnKind, log);
        onEnemyTurnEnd(ctx, st);
        if (enemyTurnSnapshot != null) {
            processEnemyTurnAdditionalHitTriggers(ctx, st, currentTurnKind, enemyTurnSnapshot, log);
        }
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
}
