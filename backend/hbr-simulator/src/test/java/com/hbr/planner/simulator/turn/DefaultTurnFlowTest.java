package com.hbr.planner.simulator.turn;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.MemberStats;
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
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/**
 * {@link DefaultTurnFlow} 的单元测试。
 *
 * <p>全部依赖都使用轻量级 fake，仅记录调用轨迹与参数，不引入任何真实结算实现。
 */
class DefaultTurnFlowTest {

    /** 敌方目标索引。 */
    private static final int ENEMY = BattleRuntimeState.ENEMY_TARGET_INDEX;

    // ------------------------------------------------------------------
    // fake SPI 实现
    // ------------------------------------------------------------------

    /** 记录调用轨迹的状态引擎。 */
    private static final class RecordingStatusEngine implements StatusEngine {

        private final List<String> trace;

        final List<TurnKind> playerTurnEndKinds = new ArrayList<>();

        final List<Integer> playerTurnEndMasks = new ArrayList<>();

        int enemyTurnEndCount;

        int attackSkillUsedCount;

        RecordingStatusEngine(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void apply(BattleContext ctx, MutableBattleState st, StatusApplication application) {
            trace.add("apply");
        }

        @Override
        public ModifierSnapshot modifiersFor(
                BattleContext ctx, MutableBattleState st, int attackerIndex, AttackProfile profile) {
            return ModifierSnapshot.empty();
        }

        @Override
        public void onAttackSkillUsed(
                BattleContext ctx, MutableBattleState st, int attackerIndex, AttackProfile profile) {
            attackSkillUsedCount++;
            trace.add("onAttackSkillUsed");
        }

        @Override
        public void onPlayerTurnEnd(
                BattleContext ctx, MutableBattleState st, TurnKind turnKind, int actorMask) {
            playerTurnEndKinds.add(turnKind);
            playerTurnEndMasks.add(actorMask);
            trace.add("onPlayerTurnEnd:" + turnKind + ":" + actorMask);
        }

        @Override
        public void onEnemyTurnEnd(BattleContext ctx, MutableBattleState st) {
            enemyTurnEndCount++;
            trace.add("onEnemyTurnEnd");
        }

        @Override
        public int dispel(
                BattleContext ctx,
                MutableBattleState st,
                int targetIndex,
                boolean buffs,
                boolean debuffs,
                int maxCount) {
            return 0;
        }
    }

    /** 记录调用顺序的行动结算器。 */
    private static final class RecordingActionResolver implements ActionResolver {

        private final List<String> trace;

        final List<ActionChoice> validated = new ArrayList<>();

        final List<ActionChoice> resolved = new ArrayList<>();

        final List<int[]> ordersAtValidate = new ArrayList<>();

        /** 非空时让 validate 返回该错误。 */
        String validationError;

        /** 非空时让 resolve 强制返回该结果。 */
        ActionOutcome forcedOutcome;

        /** 每次 resolve 之后对工作状态做的副作用。 */
        Consumer<MutableBattleState> onResolve;

        RecordingActionResolver(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public Optional<String> validate(BattleContext ctx, MutableBattleState st, ActionChoice choice) {
            validated.add(choice);
            ordersAtValidate.add(st.order());
            trace.add("validate:" + choice.memberIndex());
            return validationError == null ? Optional.empty() : Optional.of(validationError);
        }

        @Override
        public ActionOutcome resolve(
                BattleContext ctx,
                MutableBattleState st,
                ActionChoice choice,
                List<TurnLogEntry> log) {
            resolved.add(choice);
            trace.add("resolve:" + choice.memberIndex());
            if (onResolve != null) {
                onResolve.accept(st);
            }
            // 结算器自行写日志，流程不得重复追加
            log.add(new ActionLog(
                    choice.memberIndex(), choice.skillId(), choice.targetIndex(),
                    0.0, 0.0, 0.0, 0.0, 0.0, 0, 0, "fake"));
            return forcedOutcome != null
                    ? forcedOutcome
                    : new ActionOutcome(true, "", null, 0.0, false, false);
        }
    }

    /** 记录被动效果应用轨迹的效果应用器。 */
    private static final class RecordingEffectApplier implements EffectApplier {

        private final List<String> trace;

        final List<EffectSource> sources = new ArrayList<>();

        final List<CompiledSkillPart> parts = new ArrayList<>();

        RecordingEffectApplier(List<String> trace) {
            this.trace = trace;
        }

        @Override
        public void applyPart(
                BattleContext ctx,
                MutableBattleState st,
                EffectSource source,
                CompiledSkillPart part,
                List<TurnLogEntry> log) {
            sources.add(source);
            parts.add(part);
            trace.add("applyPart:" + source.ownerIndex() + ":" + source.skillId());
        }
    }

    /** 一组被测流程与 fake 依赖。 */
    private record Fixture(
            BattleContext ctx,
            DefaultTurnFlow flow,
            RecordingStatusEngine statusEngine,
            RecordingActionResolver actionResolver,
            RecordingEffectApplier effectApplier,
            List<String> trace) {

        static Fixture of(BattleContext ctx) {
            List<String> trace = new ArrayList<>();
            RecordingStatusEngine statusEngine = new RecordingStatusEngine(trace);
            RecordingActionResolver actionResolver = new RecordingActionResolver(trace);
            RecordingEffectApplier effectApplier = new RecordingEffectApplier(trace);
            return new Fixture(
                    ctx,
                    new DefaultTurnFlow(statusEngine, actionResolver, effectApplier),
                    statusEngine,
                    actionResolver,
                    effectApplier,
                    trace);
        }
    }

    // ------------------------------------------------------------------
    // 夹具构造
    // ------------------------------------------------------------------

    private static BattleConfigIr config(
            int initialSp,
            int spRecoveryPerTurn,
            int maxSp,
            List<Integer> normalOdSpRecovery,
            List<Integer> exOdSpRecovery,
            List<Integer> normalOdTurnCounts,
            List<Integer> exOdTurnCounts) {
        return new BattleConfigIr(
                initialSp,
                spRecoveryPerTurn,
                maxSp,
                10,
                10,
                2.5,
                List.of(1.1, 1.2, 1.3),
                List.of(1.5, 2.5, 3.0, 3.5, 4.0),
                normalOdSpRecovery,
                exOdSpRecovery,
                normalOdTurnCounts,
                exOdTurnCounts,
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
    }

    private static BattleConfigIr defaultConfig() {
        return config(
                1,
                2,
                20,
                List.of(5, 12, 20),
                List.of(5, 12, 20, 20, 20),
                List.of(1, 2, 3),
                List.of(1, 2, 3, 3, 3));
    }

    private static BattleConfigIr noRecoveryConfig() {
        return config(
                1,
                0,
                20,
                List.of(5, 12, 20),
                List.of(5, 12, 20, 20, 20),
                List.of(1, 2, 3),
                List.of(1, 2, 3, 3, 3));
    }

    private static PartyMember member(int index, List<CompiledPassive> passives, int limitBreak) {
        return new PartyMember(
                index,
                "member-" + index,
                index,
                "",
                "",
                "",
                new MemberStats(100, 100, 100, 100, 100, 100, 10_000L, 10_000L),
                List.of(),
                passives,
                new EquipmentConfig(false, false, false, 0),
                limitBreak);
    }

    private static List<PartyMember> party(int size) {
        List<PartyMember> members = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            members.add(member(index, List.of(), 0));
        }
        return members;
    }

    private static CompiledSkillPart part(String label) {
        return new CompiledSkillPart(
                label,
                new EffectPrimitive.NormalAttack("test"),
                null,
                null,
                null,
                null,
                null,
                null,
                0,
                0,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null);
    }

    private static CompiledPassive passive(
            int id,
            EffectTiming timing,
            String condition,
            int requiredLimitBreak,
            List<CompiledSkillPart> parts) {
        return new CompiledPassive(
                id,
                "passive-" + id,
                new LocalizedText("", "", ""),
                new LocalizedText("", "", ""),
                timing,
                condition,
                100,
                0,
                requiredLimitBreak,
                "",
                parts);
    }

    private static BattleContext context(BattleMode mode, BattleConfigIr config, List<PartyMember> party) {
        BattleContext base = BattleContext.dummy(mode, 10, 1_000.0, 2_000.0);
        return new BattleContext(
                mode, config, party, base.enemy(), base.activeRules(), base.statusCatalog(), 10);
    }

    private static BattleContext context(BattleMode mode) {
        return context(mode, defaultConfig(), party(6));
    }

    private static BattleRuntimeState state(BattleContext ctx, Consumer<MutableBattleState> customizer) {
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        if (customizer != null) {
            customizer.accept(st);
        }
        return st.freeze();
    }

    private static ActionChoice action(int memberIndex, int skillId, int targetIndex) {
        return new ActionChoice(memberIndex, skillId, targetIndex);
    }

    private static List<TurnEventLog> events(TurnResult result, String phase) {
        List<TurnEventLog> events = new ArrayList<>();
        for (TurnLogEntry entry : result.log()) {
            if (entry instanceof TurnEventLog event && phase.equals(event.phase())) {
                events.add(event);
            }
        }
        return events;
    }

    private static int indexOfPhase(TurnResult result, String phase) {
        for (int index = 0; index < result.log().size(); index++) {
            if (result.log().get(index) instanceof TurnEventLog event
                    && phase.equals(event.phase())) {
                return index;
            }
        }
        return -1;
    }

    private static int firstActionLogIndex(TurnResult result) {
        for (int index = 0; index < result.log().size(); index++) {
            if (result.log().get(index) instanceof ActionLog) {
                return index;
            }
        }
        return -1;
    }

    private static long actionLogCount(TurnResult result) {
        return result.log().stream().filter(ActionLog.class::isInstance).count();
    }

    private static void assertChineseMessage(Executable executable, String keyword) {
        IllegalArgumentException exception = assertThrows(IllegalArgumentException.class, executable);
        String message = exception.getMessage();
        assertTrue(
                message != null && message.contains(keyword),
                "异常信息应包含关键字 [" + keyword + "]，实际为: " + message);
    }

    // ------------------------------------------------------------------
    // 1. 自然回 SP
    // ------------------------------------------------------------------

    @Test
    void naturalSpRecoveryAppliesOnlyOnNormalTurns() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);

        BattleRuntimeState normal = state(ctx, st -> {
            st.setSp(0, 19);
            st.setSp(1, 1);
        });
        TurnResult normalResult = fixture.flow().step(ctx, normal, TurnDecision.empty());
        assertArrayEquals(new int[] {20, 3, 3, 3, 3, 3}, normalResult.state().sp());
        TurnEventLog recovery = events(normalResult, "SP_RECOVERY").getFirst();
        assertEquals("自然回复 SP: 2", recovery.message());
        assertEquals(TurnKind.NORMAL, recovery.turnKind());

        BattleRuntimeState od = state(ctx, st -> {
            st.setTurnKind(TurnKind.OD);
            st.setActiveOdLevel(1);
            st.setOdTurnsRemaining(1);
            st.setSp(0, 7);
        });
        TurnResult odResult = fixture.flow().step(ctx, od, TurnDecision.empty());
        assertEquals(7, odResult.state().sp(0));
        assertEquals(1, odResult.state().sp(1));
        assertEquals("自然回复 SP: 0", events(odResult, "SP_RECOVERY").getFirst().message());

        BattleRuntimeState extra = state(ctx, st -> {
            st.setTurnKind(TurnKind.EXTRA);
            st.setSp(0, 9);
        });
        TurnResult extraResult = fixture.flow().step(ctx, extra, TurnDecision.empty());
        assertEquals(9, extraResult.state().sp(0));
        assertEquals(1, extraResult.state().sp(1));
        assertEquals("自然回复 SP: 0", events(extraResult, "SP_RECOVERY").getFirst().message());
    }

    // ------------------------------------------------------------------
    // 2. 回合开始被动
    // ------------------------------------------------------------------

    @Test
    void turnStartPassivesRespectTimingLimitBreakAndCondition() {
        List<PartyMember> party = List.of(
                member(0, List.of(
                        passive(1, EffectTiming.ON_EVERY_TURN, "", 0, List.of(part("a"), part("b"))),
                        passive(2, EffectTiming.ON_PLAYER_TURN_START, "", 0, List.of(part("c"))),
                        passive(3, EffectTiming.ON_BATTLE_START, "", 0, List.of(part("d"))),
                        passive(4, EffectTiming.NONE, "", 0, List.of(part("e"))),
                        passive(5, EffectTiming.ON_EVERY_TURN, "", 1, List.of(part("f"))),
                        passive(6, EffectTiming.ON_EVERY_TURN, "Sp() >= 100", 0, List.of(part("g")))), 0),
                member(1, List.of(passive(7, EffectTiming.ON_EVERY_TURN, "Sp() >= 5", 0, List.of(part("h")))), 0),
                member(2, List.of(
                        passive(8, EffectTiming.ON_PLAYER_TURN_START, "Turn() == 0", 0, List.of(part("i")))), 0),
                member(3, List.of(passive(9, EffectTiming.ON_EVERY_TURN, "Turn() == 5", 0, List.of(part("j")))), 0),
                member(4, List.of(passive(10, EffectTiming.ON_EVERY_TURN, "", 2, List.of(part("k")))), 2),
                member(5, List.of(passive(11, EffectTiming.ON_EVERY_TURN, "   ", 0, List.of(part("l")))), 0));

        BattleContext ctx = context(BattleMode.NORMAL, defaultConfig(), party);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, st -> st.setSp(1, 5));

        TurnResult result = fixture.flow().step(ctx, input, TurnDecision.empty());

        List<EffectSource> sources = fixture.effectApplier().sources;
        assertEquals(7, sources.size());
        assertEquals(List.of(1, 1, 2, 7, 8, 10, 11),
                sources.stream().map(EffectSource::skillId).toList());
        assertEquals(List.of(0, 0, 0, 1, 2, 4, 5),
                sources.stream().map(EffectSource::ownerIndex).toList());
        assertEquals(List.of(0, 0, 0, 1, 2, 4, 5),
                sources.stream().map(EffectSource::targetIndex).toList());
        assertEquals(List.of(1, 1, 1, 1, 1, 1, 1),
                sources.stream().map(EffectSource::skillLevel).toList());
        assertTrue(sources.stream().allMatch(EffectSource::fromPassive));
        assertEquals(
                List.of(
                        EffectTiming.ON_EVERY_TURN,
                        EffectTiming.ON_EVERY_TURN,
                        EffectTiming.ON_PLAYER_TURN_START,
                        EffectTiming.ON_EVERY_TURN,
                        EffectTiming.ON_PLAYER_TURN_START,
                        EffectTiming.ON_EVERY_TURN,
                        EffectTiming.ON_EVERY_TURN),
                sources.stream().map(EffectSource::timing).toList());
        assertEquals(
                List.of("a", "b", "c", "h", "i", "k", "l"),
                fixture.effectApplier().parts.stream().map(CompiledSkillPart::label).toList());

        assertEquals(6, events(result, "PASSIVE_TRIGGER").size());
        assertTrue(indexOfPhase(result, "SP_RECOVERY") < indexOfPhase(result, "PASSIVE_TRIGGER"));
    }

    @Test
    void passiveConditionEvaluatesWithMemberAsSubject() {
        List<PartyMember> party = List.of(
                member(0, List.of(passive(1, EffectTiming.ON_EVERY_TURN, "Sp() >= 5", 0, List.of(part("a")))), 0),
                member(1, List.of(passive(2, EffectTiming.ON_EVERY_TURN, "Sp() >= 5", 0, List.of(part("b")))), 0));
        BattleContext ctx = context(BattleMode.NORMAL, noRecoveryConfig(), party);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, st -> {
            st.setSp(0, 5);
            st.setSp(1, 4);
        });

        TurnResult result = fixture.flow().step(ctx, input, TurnDecision.empty());

        assertEquals(1, fixture.effectApplier().sources.size());
        assertEquals(0, fixture.effectApplier().sources.getFirst().ownerIndex());
        assertEquals(1, fixture.effectApplier().sources.getFirst().skillId());
        assertEquals(1, events(result, "PASSIVE_TRIGGER").size());
    }

    // ------------------------------------------------------------------
    // 3. 前置 OD
    // ------------------------------------------------------------------

    @Test
    void preOdDiscardsOverflowAndGrantsConfiguredSp() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, st -> {
            st.setOdGauge(350.0);
            st.setSp(0, 18);
        });

        TurnResult result = fixture.flow().step(ctx, input, new TurnDecision(1, List.of(), List.of(), 0));

        // 350% 溢出丢弃为 300%，开 OD1 消耗 100%
        assertEquals(200.0, result.state().odGauge());
        // 18 + 2 = 20，再 + normalOdSpRecovery[0] = 5 仍被 maxSp 截断
        assertArrayEquals(new int[] {20, 8, 8, 8, 8, 8}, result.state().sp());
        assertEquals(1, events(result, "PRE_OD").size());
        assertEquals(TurnKind.OD, events(result, "PRE_OD").getFirst().turnKind());
        // OD1 只有 1 个行动回合，本步结束后 OD 结束并进入敌方回合
        assertEquals(0, result.state().activeOdLevel());
        assertEquals(0, result.state().odTurnsRemaining());
        assertEquals(1, result.state().turn());
        assertEquals(0, result.state().subTurn());
        assertEquals(TurnKind.NORMAL, result.state().turnKind());
        assertEquals(1, fixture.statusEngine().enemyTurnEndCount);
    }

    @Test
    void preOdMultiTurnSkipsEnemyTurnUntilOdEnds() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, st -> st.setOdGauge(300.0));

        TurnResult first = fixture.flow().step(ctx, input, new TurnDecision(2, List.of(), List.of(), 0));

        assertEquals(100.0, first.state().odGauge());
        assertEquals(2, first.state().activeOdLevel());
        assertEquals(1, first.state().odTurnsRemaining());
        assertEquals(0, first.state().turn());
        assertEquals(1, first.state().subTurn());
        assertEquals(TurnKind.OD, first.state().turnKind());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);

        TurnResult second = fixture.flow().step(ctx, first.state(), TurnDecision.empty());

        assertEquals(0, second.state().activeOdLevel());
        assertEquals(0, second.state().odTurnsRemaining());
        assertEquals(1, second.state().turn());
        assertEquals(0, second.state().subTurn());
        assertEquals(TurnKind.NORMAL, second.state().turnKind());
        assertEquals(1, fixture.statusEngine().enemyTurnEndCount);
    }

    @Test
    void exModeSupportsFifthOdLevel() {
        BattleContext ctx = context(BattleMode.EX);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, st -> st.setOdGauge(500.0));

        TurnResult result = fixture.flow().step(ctx, input, new TurnDecision(5, List.of(), List.of(), 0));

        assertEquals(0.0, result.state().odGauge());
        assertEquals(5, result.state().activeOdLevel());
        // exOdTurnCounts[4] = 3，本步消耗 1
        assertEquals(2, result.state().odTurnsRemaining());
        // 1 + 2 + exOdSpRecovery[4] = 20，被 maxSp = 20 截断
        assertArrayEquals(new int[] {20, 20, 20, 20, 20, 20}, result.state().sp());
        assertEquals(TurnKind.OD, result.state().turnKind());
        assertEquals(1, result.state().subTurn());
        assertEquals(0, result.state().turn());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);
    }

    // ------------------------------------------------------------------
    // 4. 后置 OD
    // ------------------------------------------------------------------

    @Test
    void postOdConsumesGaugeChargedDuringActionsAndActivatesNextSubTurn() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        fixture.actionResolver().onResolve = st -> st.setOdGauge(st.odGauge() + 100.0);
        BattleRuntimeState input = state(ctx, st -> st.setOdGauge(50.0));

        TurnResult result = fixture.flow().step(
                ctx, input, new TurnDecision(0, List.of(), List.of(action(0, 1, ENEMY)), 1));

        // 行动充能 100% 后才够开 OD1，扣槽后剩 50%
        assertEquals(50.0, result.state().odGauge());
        assertEquals(1, result.state().activeOdLevel());
        assertEquals(1, result.state().odTurnsRemaining());
        assertEquals(0, result.state().pendingOdCount());
        assertEquals(0, result.state().turn());
        assertEquals(1, result.state().subTurn());
        assertEquals(TurnKind.OD, result.state().turnKind());
        assertEquals(1, events(result, "POST_OD").size());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);
    }

    @Test
    void postOdUsesSameSettlementAsPreOd() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, st -> st.setOdGauge(300.0));

        TurnResult result = fixture.flow().step(ctx, input, new TurnDecision(0, List.of(), List.of(), 2));

        assertEquals(100.0, result.state().odGauge());
        assertEquals(2, result.state().activeOdLevel());
        assertEquals(2, result.state().odTurnsRemaining());
        assertEquals(TurnKind.OD, result.state().turnKind());
        assertEquals(1, result.state().subTurn());
        assertEquals(0, result.state().turn());
        // 1 + 2 + normalOdSpRecovery[1] = 12
        assertEquals(15, result.state().sp(0));
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);
    }

    // ------------------------------------------------------------------
    // 5. 换位与行动顺序
    // ------------------------------------------------------------------

    @Test
    void swapsApplyBeforeActionsAndActionsRunLeftToRight() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, null);

        TurnResult result = fixture.flow().step(
                ctx,
                input,
                new TurnDecision(
                        0,
                        List.of(new SwapOp(0, 3)),
                        List.of(action(3, 11, ENEMY), action(1, 12, ENEMY)),
                        0));

        assertArrayEquals(new int[] {3, 1, 2, 0, 4, 5}, result.state().order());
        // 换位必须先于行动校验生效
        assertArrayEquals(new int[] {3, 1, 2, 0, 4, 5},
                fixture.actionResolver().ordersAtValidate.getFirst());
        assertEquals(
                List.of("validate:3", "resolve:3", "validate:1", "resolve:1"),
                fixture.trace().stream()
                        .filter(entry -> entry.startsWith("validate") || entry.startsWith("resolve"))
                        .toList());
        assertEquals(List.of(3, 1),
                fixture.actionResolver().validated.stream().map(ActionChoice::memberIndex).toList());
        assertEquals(List.of(3, 1),
                fixture.actionResolver().resolved.stream().map(ActionChoice::memberIndex).toList());
        assertEquals(List.of(10), fixture.statusEngine().playerTurnEndMasks);
        assertEquals(List.of(TurnKind.NORMAL), fixture.statusEngine().playerTurnEndKinds);
        assertEquals(0, fixture.statusEngine().attackSkillUsedCount);
        assertEquals(1, events(result, "SWAP").size());
        assertTrue(indexOfPhase(result, "SWAP") < firstActionLogIndex(result));
        // resolve 已自行写日志，流程不得重复追加 outcome.log()
        assertEquals(2L, actionLogCount(result));
    }

    @Test
    void actorMaskIsPassedForOdAndExtraTurns() {
        BattleContext ctx = context(BattleMode.NORMAL);

        Fixture odFixture = Fixture.of(ctx);
        BattleRuntimeState od = state(ctx, st -> {
            st.setTurnKind(TurnKind.OD);
            st.setActiveOdLevel(1);
            st.setOdTurnsRemaining(2);
        });
        odFixture.flow().step(ctx, od, new TurnDecision(
                0,
                List.of(),
                List.of(action(0, 1, ENEMY), action(1, 1, ENEMY), action(2, 1, ENEMY)),
                0));
        assertEquals(List.of(7), odFixture.statusEngine().playerTurnEndMasks);
        assertEquals(List.of(TurnKind.OD), odFixture.statusEngine().playerTurnEndKinds);
        assertEquals(0, odFixture.statusEngine().attackSkillUsedCount);

        Fixture extraFixture = Fixture.of(ctx);
        BattleRuntimeState extra = state(ctx, st -> {
            st.setTurnKind(TurnKind.EXTRA);
            st.setExtraTurnMask(0b001);
        });
        extraFixture.flow().step(ctx, extra, new TurnDecision(
                0, List.of(), List.of(action(2, 1, ENEMY)), 0));
        assertEquals(List.of(4), extraFixture.statusEngine().playerTurnEndMasks);
        assertEquals(List.of(TurnKind.EXTRA), extraFixture.statusEngine().playerTurnEndKinds);
        assertEquals(0, extraFixture.statusEngine().attackSkillUsedCount);
    }

    // ------------------------------------------------------------------
    // 6. 追加回合
    // ------------------------------------------------------------------

    @Test
    void extraTurnGrantedDuringNormalTurnSkipsEnemyTurn() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        fixture.actionResolver().onResolve = st -> st.setExtraTurnMask(st.extraTurnMask() | 0b010);
        BattleRuntimeState input = state(ctx, null);

        TurnResult result = fixture.flow().step(
                ctx, input, new TurnDecision(0, List.of(), List.of(action(0, 1, ENEMY)), 0));

        assertEquals(TurnKind.EXTRA, result.state().turnKind());
        assertEquals(1, result.state().subTurn());
        assertEquals(0, result.state().turn());
        assertEquals(0b010, result.state().extraTurnMask());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);
    }

    @Test
    void extraTurnConsumesEnteringMaskAndKeepsNewlyGrantedBits() {
        BattleContext ctx = context(BattleMode.NORMAL);
        BattleRuntimeState entering = state(ctx, st -> {
            st.setTurnKind(TurnKind.EXTRA);
            st.setExtraTurnMask(0b001);
        });

        // 空过：消费进入位后必须落到敌方回合，不能死循环
        Fixture idle = Fixture.of(ctx);
        TurnResult idleResult = idle.flow().step(ctx, entering, TurnDecision.empty());
        assertEquals(0, idleResult.state().extraTurnMask());
        assertEquals(TurnKind.NORMAL, idleResult.state().turnKind());
        assertEquals(1, idleResult.state().turn());
        assertEquals(0, idleResult.state().subTurn());
        assertEquals(1, idle.statusEngine().enemyTurnEndCount);

        // 本回合新授予的其他位必须保留
        Fixture granted = Fixture.of(ctx);
        granted.actionResolver().onResolve = st -> st.setExtraTurnMask(st.extraTurnMask() | 0b010);
        TurnResult grantedResult = granted.flow().step(
                ctx, entering, new TurnDecision(0, List.of(), List.of(action(0, 1, ENEMY)), 0));
        assertEquals(0b010, grantedResult.state().extraTurnMask());
        assertEquals(TurnKind.EXTRA, grantedResult.state().turnKind());
        assertEquals(1, grantedResult.state().subTurn());
        assertEquals(0, grantedResult.state().turn());
        assertEquals(0, granted.statusEngine().enemyTurnEndCount);

        // 重复授予同一位：按进入位消费，避免死循环
        Fixture same = Fixture.of(ctx);
        same.actionResolver().onResolve = st -> st.setExtraTurnMask(st.extraTurnMask() | 0b001);
        TurnResult sameResult = same.flow().step(
                ctx, entering, new TurnDecision(0, List.of(), List.of(action(0, 1, ENEMY)), 0));
        assertEquals(0, sameResult.state().extraTurnMask());
        assertEquals(TurnKind.NORMAL, sameResult.state().turnKind());
        assertEquals(1, same.statusEngine().enemyTurnEndCount);
    }

    @Test
    void preOdInsideExtraTurnDefersEnteringMaskUntilOdCompletes() {
        BattleContext ctx = context(BattleMode.NORMAL);
        BattleRuntimeState entering = state(ctx, st -> {
            st.setTurnKind(TurnKind.EXTRA);
            st.setExtraTurnMask(0b001);
            st.setOdGauge(200.0);
        });
        Fixture fixture = Fixture.of(ctx);

        TurnResult result = fixture.flow().step(
                ctx, entering, new TurnDecision(2, List.of(), List.of(), 0));

        // 追加回合中开启前置 OD：本步切换为 OD 并消耗 1 个 OD 回合，进入掩码暂不消费
        assertEquals(TurnKind.OD, result.state().turnKind());
        assertEquals(2, result.state().activeOdLevel());
        assertEquals(1, result.state().odTurnsRemaining());
        assertEquals(1, result.state().extraTurnMask());

        TurnResult second = fixture.flow().step(ctx, result.state(), TurnDecision.empty());

        // OD 结束回到原追加回合，进入掩码仍未消费
        assertEquals(TurnKind.EXTRA, second.state().turnKind());
        assertEquals(0, second.state().activeOdLevel());
        assertEquals(0, second.state().odTurnsRemaining());
        assertEquals(1, second.state().extraTurnMask());

        TurnResult third = fixture.flow().step(ctx, second.state(), TurnDecision.empty());

        // 追加回合真正执行后才消费进入掩码并回到普通回合
        assertEquals(0, third.state().extraTurnMask());
        assertEquals(TurnKind.NORMAL, third.state().turnKind());
    }

    // ------------------------------------------------------------------
    // 7. 敌方回合门控
    // ------------------------------------------------------------------

    @Test
    void enemyTurnRunsOnlyWhenNoPendingWorkRemains() {
        BattleContext ctx = context(BattleMode.NORMAL);

        Fixture od = Fixture.of(ctx);
        BattleRuntimeState odState = state(ctx, st -> {
            st.setTurnKind(TurnKind.OD);
            st.setActiveOdLevel(2);
            st.setOdTurnsRemaining(2);
        });
        od.flow().step(ctx, odState, TurnDecision.empty());
        assertEquals(0, od.statusEngine().enemyTurnEndCount);

        Fixture pending = Fixture.of(ctx);
        BattleRuntimeState pendingState = state(ctx, st -> st.enqueuePendingOd(1));
        TurnResult pendingResult = pending.flow().step(ctx, pendingState, TurnDecision.empty());
        assertEquals(0, pending.statusEngine().enemyTurnEndCount);
        assertEquals(TurnKind.OD, pendingResult.state().turnKind());

        Fixture extra = Fixture.of(ctx);
        BattleRuntimeState extraState = state(ctx, st -> st.setExtraTurnMask(0b100));
        extra.flow().step(ctx, extraState, TurnDecision.empty());
        assertEquals(0, extra.statusEngine().enemyTurnEndCount);

        Fixture idle = Fixture.of(ctx);
        idle.flow().step(ctx, state(ctx, null), TurnDecision.empty());
        assertEquals(1, idle.statusEngine().enemyTurnEndCount);
    }

    // ------------------------------------------------------------------
    // 8. 非法决策拒绝
    // ------------------------------------------------------------------

    @Test
    void nullArgumentsAreRejected() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, null);

        assertChineseMessage(
                () -> fixture.flow().step(null, input, TurnDecision.empty()), "战斗上下文不能为空");
        assertChineseMessage(
                () -> fixture.flow().step(ctx, null, TurnDecision.empty()), "战斗状态不能为空");
        assertChineseMessage(
                () -> fixture.flow().step(ctx, input, null), "回合决策不能为空");
    }

    @Test
    void odLevelOutOfRangeIsRejected() {
        BattleContext normal = context(BattleMode.NORMAL);
        Fixture normalFixture = Fixture.of(normal);
        BattleRuntimeState normalState = state(normal, st -> st.setOdGauge(300.0));
        assertChineseMessage(
                () -> normalFixture.flow().step(
                        normal, normalState, new TurnDecision(4, List.of(), List.of(), 0)),
                "前置 OD 档位越界");

        BattleContext ex = context(BattleMode.EX);
        Fixture exFixture = Fixture.of(ex);
        BattleRuntimeState exState = state(ex, st -> st.setOdGauge(500.0));
        assertChineseMessage(
                () -> exFixture.flow().step(
                        ex, exState, new TurnDecision(0, List.of(), List.of(), 6)),
                "后置 OD 档位越界");

        // 负数档位由 TurnDecision 自身拒绝
        assertChineseMessage(() -> new TurnDecision(-1, List.of(), List.of(), 0), "OD");
    }

    @Test
    void tooManyActionsAndIllegalSwapsAreRejected() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, null);

        assertChineseMessage(
                () -> new TurnDecision(
                        0,
                        List.of(),
                        List.of(
                                action(0, 1, ENEMY),
                                action(1, 1, ENEMY),
                                action(2, 1, ENEMY),
                                action(0, 2, ENEMY)),
                        0),
                "行动数");

        assertChineseMessage(
                () -> fixture.flow().step(
                        ctx, input, new TurnDecision(0, List.of(new SwapOp(-1, 0)), List.of(), 0)),
                "交换位置");
        assertChineseMessage(
                () -> fixture.flow().step(
                        ctx, input, new TurnDecision(0, List.of(new SwapOp(0, 6)), List.of(), 0)),
                "交换位置");
        assertChineseMessage(
                () -> fixture.flow().step(
                        ctx, input, new TurnDecision(0, List.of(new SwapOp(2, 2)), List.of(), 0)),
                "交换位置");
    }

    @Test
    void memberIndexOutOfPartyIsRejected() {
        BattleContext ctx = context(BattleMode.NORMAL, defaultConfig(), party(3));
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, null);

        assertChineseMessage(
                () -> fixture.flow().step(
                        ctx, input, new TurnDecision(0, List.of(), List.of(action(3, 1, ENEMY)), 0)),
                "行动成员索引越界");
    }

    @Test
    void invalidActionsAreRejected() {
        BattleContext ctx = context(BattleMode.NORMAL);
        BattleRuntimeState input = state(ctx, null);

        Fixture duplicate = Fixture.of(ctx);
        assertChineseMessage(
                () -> duplicate.flow().step(
                        ctx,
                        input,
                        new TurnDecision(
                                0, List.of(), List.of(action(0, 1, ENEMY), action(0, 2, ENEMY)), 0)),
                "重复行动");

        Fixture backRow = Fixture.of(ctx);
        assertChineseMessage(
                () -> backRow.flow().step(
                        ctx, input, new TurnDecision(0, List.of(), List.of(action(3, 1, ENEMY)), 0)),
                "不在前排");

        Fixture invalid = Fixture.of(ctx);
        invalid.actionResolver().validationError = "SP 不足";
        assertChineseMessage(
                () -> invalid.flow().step(
                        ctx, input, new TurnDecision(0, List.of(), List.of(action(0, 1, ENEMY)), 0)),
                "行动校验失败");

        Fixture failed = Fixture.of(ctx);
        failed.actionResolver().forcedOutcome =
                new ActionOutcome(false, "目标非法", null, 0.0, false, false);
        assertChineseMessage(
                () -> failed.flow().step(
                        ctx, input, new TurnDecision(0, List.of(), List.of(action(0, 1, ENEMY)), 0)),
                "行动结算失败");
    }

    @Test
    void insufficientOdGaugeIsRejected() {
        BattleContext ctx = context(BattleMode.NORMAL);

        Fixture pre = Fixture.of(ctx);
        BattleRuntimeState low = state(ctx, st -> st.setOdGauge(50.0));
        assertChineseMessage(
                () -> pre.flow().step(ctx, low, new TurnDecision(1, List.of(), List.of(), 0)),
                "OD 槽余额不足");

        Fixture post = Fixture.of(ctx);
        BattleRuntimeState partial = state(ctx, st -> st.setOdGauge(200.0));
        assertChineseMessage(
                () -> post.flow().step(ctx, partial, new TurnDecision(0, List.of(), List.of(), 3)),
                "OD 槽余额不足");

        // 溢出截断后依然足够
        Fixture overflow = Fixture.of(ctx);
        BattleRuntimeState overflowState = state(ctx, st -> st.setOdGauge(350.0));
        TurnResult overflowResult = overflow.flow().step(
                ctx, overflowState, new TurnDecision(3, List.of(), List.of(), 0));
        assertEquals(0.0, overflowResult.state().odGauge());

        // 截断后依然不足
        Fixture shortAfterCap = Fixture.of(ctx);
        BattleRuntimeState shortState = state(ctx, st -> st.setOdGauge(250.0));
        assertChineseMessage(
                () -> shortAfterCap.flow().step(
                        ctx, shortState, new TurnDecision(3, List.of(), List.of(), 0)),
                "OD 槽余额不足");
    }

    // ------------------------------------------------------------------
    // 9. 纯函数不可变性
    // ------------------------------------------------------------------

    @Test
    void stepNeverMutatesInputState() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        fixture.actionResolver().onResolve = st -> {
            st.setSp(0, 15);
            st.addStatus(99, 9.0, 1, 0, 0, false, EffectExitCond.NONE);
            st.setOdGauge(st.odGauge() + 25.0);
        };

        BattleRuntimeState input = state(ctx, st -> {
            st.setTurnKind(TurnKind.OD);
            st.setSp(0, 7);
            st.setOdGauge(320.0);
            st.setActiveOdLevel(1);
            st.setOdTurnsRemaining(2);
            st.setExtraTurnMask(0b100);
            st.enqueuePendingOd(3);
            st.addStatus(11, 1.5, 2, 0, 0, false, EffectExitCond.NONE);
            st.addStatus(12, 2.5, 3, 1, ENEMY, true, EffectExitCond.COUNT);
            st.setTotalDamage(123.0);
            st.setEnemyDp(500.0);
        });

        BattleRuntimeState snapshot = input.copy();
        long hashBefore = input.stateHash();
        int[] spBefore = input.sp();
        int[] orderBefore = input.order();
        int[] statusIdsBefore = input.statusIds();
        double[] statusValuesBefore = input.statusValues();

        TurnResult result = fixture.flow().step(
                ctx,
                input,
                new TurnDecision(
                        1,
                        List.of(new SwapOp(1, 4)),
                        List.of(action(0, 1, ENEMY), action(2, 2, ENEMY)),
                        0));

        assertEquals(snapshot, input);
        assertEquals(hashBefore, input.stateHash());
        assertArrayEquals(spBefore, input.sp());
        assertArrayEquals(orderBefore, input.order());
        assertArrayEquals(statusIdsBefore, input.statusIds());
        assertArrayEquals(statusValuesBefore, input.statusValues());
        assertEquals(320.0, input.odGauge());
        assertEquals(0b100, input.extraTurnMask());
        assertEquals(2, input.statusCount());
        assertEquals(123.0, input.totalDamage());
        assertEquals(500.0, input.enemyDp());
        assertEquals(1, input.activeOdLevel());
        assertEquals(2, input.odTurnsRemaining());
        assertEquals(1, input.pendingOdCount());

        assertNotEquals(input, result.state());
        assertArrayEquals(new int[] {0, 4, 2, 3, 1, 5}, result.state().order());
        assertEquals(250.0, result.state().odGauge());
    }

    // ------------------------------------------------------------------
    // 10. 嵌套 OD
    // ------------------------------------------------------------------

    @Test
    void nestedOdIsQueuedAndExecutedInFifoOrder() {
        BattleContext ctx = context(BattleMode.EX);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, st -> st.setOdGauge(500.0));

        // 第 1 步：前置 OD1 立即生效，后置 OD2 排入队列并在下一子回合激活
        TurnResult first = fixture.flow().step(ctx, input, new TurnDecision(1, List.of(), List.of(), 2));
        assertEquals(200.0, first.state().odGauge());
        assertEquals(2, first.state().activeOdLevel());
        assertEquals(2, first.state().odTurnsRemaining());
        assertEquals(0, first.state().pendingOdCount());
        assertEquals(1, first.state().subTurn());
        assertEquals(0, first.state().turn());
        assertEquals(TurnKind.OD, first.state().turnKind());

        // 第 2 步：OD 回合内再开前置 OD1，不得覆盖当前档位
        TurnResult second = fixture.flow().step(
                ctx, first.state(), new TurnDecision(1, List.of(), List.of(), 0));
        assertEquals(100.0, second.state().odGauge());
        assertEquals(2, second.state().activeOdLevel());
        assertEquals(1, second.state().odTurnsRemaining());
        assertEquals(1, second.state().pendingOdCount());
        assertEquals(2, second.state().subTurn());
        assertEquals(0, second.state().turn());
        assertEquals(TurnKind.OD, second.state().turnKind());

        // 第 3 步：当前 OD 结束后按 FIFO 激活排队的 OD1
        TurnResult third = fixture.flow().step(ctx, second.state(), TurnDecision.empty());
        assertEquals(1, third.state().activeOdLevel());
        assertEquals(1, third.state().odTurnsRemaining());
        assertEquals(0, third.state().pendingOdCount());
        assertEquals(3, third.state().subTurn());
        assertEquals(0, third.state().turn());
        assertEquals(TurnKind.OD, third.state().turnKind());

        // 第 4 步：队列清空后执行敌方回合
        TurnResult fourth = fixture.flow().step(ctx, third.state(), TurnDecision.empty());
        assertEquals(0, fourth.state().activeOdLevel());
        assertEquals(0, fourth.state().odTurnsRemaining());
        assertEquals(1, fourth.state().turn());
        assertEquals(0, fourth.state().subTurn());
        assertEquals(TurnKind.NORMAL, fourth.state().turnKind());
        assertEquals(1, fixture.statusEngine().enemyTurnEndCount);
        assertEquals(0, fixture.statusEngine().attackSkillUsedCount);
    }
}
