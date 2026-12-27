package com.hbr.planner.simulator.turn;

import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SwapOp;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.spi.ActionOutcome;
import com.hbr.planner.simulator.spi.ActionResolver;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.StatusEngine;
import com.hbr.planner.simulator.spi.TurnFlow;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Phase 3 回合流程默认实现。
 *
 * <p>本类以纯函数方式推进一个子回合：入参 {@link BattleRuntimeState} 永不被修改，
 * 所有变更都落在 {@link MutableBattleState} 工作副本上，结束时冻结为新状态返回。
 *
 * <p>单个 {@link #step} 的执行顺序固定为：
 * 自然回 SP → 回合开始被动 → 前置 OD → 换位 → 行动结算 → 我方回合结束钩子 →
 * 后置 OD → 消耗子回合计数 → 决定下一子回合（或执行 V1 简化敌方回合）。
 *
 * <p>若在 {@link TurnKind#EXTRA} 回合内开启前置 OD，则当前回合切换为 {@link TurnKind#OD}；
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

    /** 前置 OD 阶段名。 */
    private static final String PHASE_PRE_OD = "PRE_OD";

    /** 后置 OD 阶段名。 */
    private static final String PHASE_POST_OD = "POST_OD";

    private final StatusEngine statusEngine;
    private final ActionResolver actionResolver;
    private final EffectApplier effectApplier;

    public DefaultTurnFlow(
            StatusEngine statusEngine,
            ActionResolver actionResolver,
            EffectApplier effectApplier) {
        this.statusEngine = Objects.requireNonNull(statusEngine, "statusEngine must not be null");
        this.actionResolver = Objects.requireNonNull(actionResolver, "actionResolver must not be null");
        this.effectApplier = Objects.requireNonNull(effectApplier, "effectApplier must not be null");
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
        List<TurnLogEntry> log = new ArrayList<>();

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

        int actorMask = 0;
        for (ActionChoice action : decision.actions()) {
            int bit = 1 << action.memberIndex();
            if ((actorMask & bit) != 0) {
                throw new IllegalArgumentException("同一回合内成员不能重复行动: " + action.memberIndex());
            }
            if (!isFrontRow(st, action.memberIndex())) {
                throw new IllegalArgumentException("行动成员不在前排: " + action.memberIndex());
            }
            Optional<String> validationError = actionResolver.validate(ctx, st, action);
            if (validationError != null && validationError.isPresent()) {
                throw new IllegalArgumentException("行动校验失败: " + validationError.get());
            }
            // resolve 自行写入日志，流程不得重复追加 outcome.log()
            ActionOutcome outcome = actionResolver.resolve(ctx, st, action, log);
            if (outcome != null && !outcome.valid()) {
                throw new IllegalArgumentException("行动结算失败: " + outcome.reason());
            }
            if (outcome != null) {
                processAdditionalHitTriggers(ctx, st, currentTurnKind, action.memberIndex(), outcome.dpBroken(), log);
            }
            actorMask |= bit;
        }

        statusEngine.onPlayerTurnEnd(ctx, st, currentTurnKind, actorMask);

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

        consumeSubTurnCounters(st, currentTurnKind, enteringExtraTurnMask);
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
        if (decision.actions().size() > BattleRuntimeState.FRONT_SLOTS) {
            throw new IllegalArgumentException(
                    "单回合行动数不得超过 " + BattleRuntimeState.FRONT_SLOTS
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
    }

    /**
     * 返回当前模式允许的最大 OD 档位。
     */
    private static int maxOdLevel(BattleContext ctx) {
        return ctx.mode() == BattleMode.EX ? 5 : 3;
    }

    /**
     * 自然回复 SP：仅普通回合回复，OD 与追加回合回复为 0。
     */
    private static void recoverSp(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind enteringTurnKind,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        int recovery = enteringTurnKind == TurnKind.NORMAL ? ctx.config().spRecoveryPerTurn() : 0;
        int maxSp = ctx.config().maxSp();
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            st.setSp(memberIndex, Math.min(maxSp, st.sp(memberIndex) + recovery));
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
            List<CompiledPassive> passives = member.passives();
            if (passives.isEmpty()) {
                continue;
            }
            for (CompiledPassive passive : passives) {
                if (passive == null) {
                    continue;
                }
                EffectTiming timing = passive.timing();
                if (timing != EffectTiming.ON_EVERY_TURN && timing != EffectTiming.ON_PLAYER_TURN_START) {
                    continue;
                }
                if (member.limitBreak() < passive.requiredLimitBreak()) {
                    continue;
                }
                String condition = passive.condition();
                if (condition != null && !condition.isBlank()) {
                    BattleDslState dslState = DslStateAdapter.toDslState(ctx, st, member.index());
                    if (!DSL_EVALUATOR.evaluate(condition, dslState)) {
                        continue;
                    }
                }
                List<CompiledSkillPart> parts = passive.parts();
                if (parts != null) {
                    for (CompiledSkillPart part : parts) {
                        if (part == null) {
                            continue;
                        }
                        EffectSource source = new EffectSource(
                                member.index(), passive.id(), 1, member.index(), timing, true);
                        effectApplier.applyPart(ctx, st, source, part, log);
                    }
                }
                log.add(new TurnEventLog(
                        "PASSIVE_TRIGGER",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "触发回合开始被动: 成员 " + member.index() + ", 被动 " + passive.id()));
            }
        }
    }

    private void triggerOverdriveStartPassives(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            PartyMember member = ctx.party().get(memberIndex);
            List<CompiledPassive> passives = member.passives();
            if (passives.isEmpty()) {
                continue;
            }
            for (CompiledPassive passive : passives) {
                if (passive == null || passive.timing() != EffectTiming.ON_OVERDRIVE_START) {
                    continue;
                }
                if (member.limitBreak() < passive.requiredLimitBreak()) {
                    continue;
                }
                String condition = passive.condition();
                if (condition != null && !condition.isBlank()) {
                    BattleDslState dslState = DslStateAdapter.toDslState(ctx, st, member.index());
                    if (!DSL_EVALUATOR.evaluate(condition, dslState)) {
                        continue;
                    }
                }
                List<CompiledSkillPart> parts = passive.parts();
                if (parts != null) {
                    for (CompiledSkillPart part : parts) {
                        if (part == null) {
                            continue;
                        }
                        EffectSource source = new EffectSource(
                                member.index(), passive.id(), 1, member.index(),
                                EffectTiming.ON_OVERDRIVE_START, true);
                        effectApplier.applyPart(ctx, st, source, part, log);
                    }
                }
                log.add(new TurnEventLog(
                        "PASSIVE_TRIGGER",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "触发 OD 开始被动: 成员 " + member.index() + ", 被动 " + passive.id()));
            }
        }
    }

    private static void processAdditionalHitTriggers(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            int actorIndex,
            boolean dpBroken,
            List<TurnLogEntry> log) {
        if (st.statusCount() == 0) {
            return;
        }
        boolean hasZone = st.zoneElement() != null && !st.zoneElement().isBlank();
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) != actorIndex) {
                continue;
            }
            SpecialStatusIr ir = ctx.statusCatalog().findById(st.statusId(index)).orElse(null);
            if (ir == null) {
                continue;
            }
            String type = ir.type();
            boolean fired = ("AdditionalHitOnBreaking".equals(type) && dpBroken)
                    || ("AdditionalHitOnZone".equals(type) && hasZone);
            if (fired) {
                double bonusOd = ctx.config().baseHitOdPercent();
                st.setOdGauge(st.odGauge() + bonusOd);
                log.add(new TurnEventLog(
                        "ADDITIONAL_HIT_TRIGGER",
                        st.turn(),
                        st.subTurn(),
                        currentTurnKind,
                        "触发追击监听器 " + type + ": 成员 " + actorIndex + ", OD +" + bonusOd + "%"));
            }
        }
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
        int maxSp = ctx.config().maxSp();
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            st.setSp(memberIndex, Math.min(maxSp, st.sp(memberIndex) + effectiveSpGain));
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
     * 消耗当前子回合计数：OD 回合递减剩余回合，追加回合消费进入时的掩码位。
     */
    private static void consumeSubTurnCounters(
            MutableBattleState st, TurnKind currentTurnKind, int enteringExtraTurnMask) {
        if (currentTurnKind == TurnKind.OD && st.odTurnsRemaining() > 0) {
            int remaining = st.odTurnsRemaining() - 1;
            st.setOdTurnsRemaining(remaining);
            if (remaining == 0) {
                st.setActiveOdLevel(0);
            }
        }
        if (currentTurnKind == TurnKind.EXTRA) {
            // 当前步骤确属追加回合时才消费进入时的掩码；中途开启 OD 已切换为 OD 回合。
            st.setExtraTurnMask(st.extraTurnMask() & ~enteringExtraTurnMask);
        }
    }

    /**
     * 决定下一子回合：剩余 OD 回合 &gt; 待执行 OD 队列 &gt; 追加回合 &gt; 敌方回合。
     */
    private void advanceTurn(
            BattleContext ctx,
            MutableBattleState st,
            TurnKind currentTurnKind,
            List<TurnLogEntry> log) {
        if (st.odTurnsRemaining() > 0) {
            st.setSubTurn(st.subTurn() + 1);
            st.setTurnKind(TurnKind.OD);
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
            log.add(new TurnEventLog(
                    "TURN_ADVANCE",
                    st.turn(),
                    st.subTurn(),
                    TurnKind.OD,
                    "激活待执行 OD " + nextOdLevel + " 档，跳过敌方回合"));
            return;
        }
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

        log.add(new TurnEventLog(
                "ENEMY_TURN",
                st.turn(),
                st.subTurn(),
                currentTurnKind,
                "执行 V1 简化敌方回合"));
        statusEngine.onEnemyTurnEnd(ctx, st);
        st.setTurn(st.turn() + 1);
        st.setSubTurn(0);
        st.setTurnKind(TurnKind.NORMAL);
        log.add(new TurnEventLog(
                "TURN_ADVANCE",
                st.turn(),
                st.subTurn(),
                TurnKind.NORMAL,
                "敌方回合结束，推进到下一主回合"));
    }
}
