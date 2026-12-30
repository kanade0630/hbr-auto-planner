package com.hbr.planner.simulator.turn;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.SpModifyMode;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.SwapOp;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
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
        // 18 + 2 = 20，开 OD1 允许突破自然上限再 + normalOdSpRecovery[0] = 5 -> 25
        assertArrayEquals(new int[] {25, 8, 8, 8, 8, 8}, result.state().sp());
        assertEquals(1, events(result, "PRE_OD").size());
        assertEquals(TurnKind.OD, events(result, "PRE_OD").getFirst().turnKind());
        // OD1 只有 1 个行动回合，本步消耗完 OD 后恢复同一主回合（turn=0, subTurn=1），暂不执行敌方回合
        assertEquals(0, result.state().activeOdLevel());
        assertEquals(0, result.state().odTurnsRemaining());
        assertEquals(0, result.state().turn());
        assertEquals(1, result.state().subTurn());
        assertEquals(TurnKind.NORMAL, result.state().turnKind());
        assertFalse(result.state().suspendedNormalTurn());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);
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
        assertTrue(first.state().suspendedNormalTurn());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);

        TurnResult second = fixture.flow().step(ctx, first.state(), TurnDecision.empty());

        // OD2 结束后先恢复挂起的主回合（turn=0, subTurn=2），敌方回合延后到主回合行动完毕
        assertEquals(0, second.state().activeOdLevel());
        assertEquals(0, second.state().odTurnsRemaining());
        assertEquals(0, second.state().turn());
        assertEquals(2, second.state().subTurn());
        assertEquals(TurnKind.NORMAL, second.state().turnKind());
        assertFalse(second.state().suspendedNormalTurn());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);

        TurnResult third = fixture.flow().step(ctx, second.state(), TurnDecision.empty());
        assertEquals(1, third.state().turn());
        assertEquals(0, third.state().subTurn());
        assertEquals(TurnKind.NORMAL, third.state().turnKind());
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
        // 1 + 2 + exOdSpRecovery[4] = 20，开 OD 允许突破 maxSp = 20 -> 23
        assertArrayEquals(new int[] {23, 23, 23, 23, 23, 23}, result.state().sp());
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

        // 重复授予同一位与其他位：进入位在行动前消费，行动期间新授予的位（含同位连锁）必须保留
        Fixture same = Fixture.of(ctx);
        same.actionResolver().onResolve = st -> st.setExtraTurnMask(st.extraTurnMask() | 0b011);
        TurnResult sameResult = same.flow().step(
                ctx, entering, new TurnDecision(0, List.of(), List.of(action(0, 1, ENEMY)), 0));
        assertEquals(0b011, sameResult.state().extraTurnMask());
        assertEquals(TurnKind.EXTRA, sameResult.state().turnKind());
        assertEquals(1, sameResult.state().subTurn());
        assertEquals(0, same.statusEngine().enemyTurnEndCount);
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

        // 追加回合中开启前置 OD：本步切换为 OD 并消耗 1 个 OD 回合，进入掩码暂不消费；
        // V2 优先级下 EXTRA 高于剩余 OD，故步末先进入追加回合继续消费掩码。
        assertEquals(TurnKind.EXTRA, result.state().turnKind());
        assertEquals(2, result.state().activeOdLevel());
        assertEquals(1, result.state().odTurnsRemaining());
        assertEquals(1, result.state().extraTurnMask());
        assertEquals(1, result.state().subTurn());

        TurnResult second = fixture.flow().step(ctx, result.state(), TurnDecision.empty());

        // 追加回合真正执行并消费进入掩码后，回到尚未结束的剩余 OD 回合
        assertEquals(TurnKind.OD, second.state().turnKind());
        assertEquals(2, second.state().activeOdLevel());
        assertEquals(1, second.state().odTurnsRemaining());
        assertEquals(0, second.state().extraTurnMask());
        assertEquals(2, second.state().subTurn());

        TurnResult third = fixture.flow().step(ctx, second.state(), TurnDecision.empty());

        // 剩余 OD 结束后队列与挂起主回合均为空，进入敌方回合并推进到下一主回合
        assertEquals(0, third.state().activeOdLevel());
        assertEquals(0, third.state().odTurnsRemaining());
        assertEquals(0, third.state().extraTurnMask());
        assertEquals(TurnKind.NORMAL, third.state().turnKind());
        assertEquals(1, third.state().turn());
        assertEquals(0, third.state().subTurn());
        assertEquals(1, fixture.statusEngine().enemyTurnEndCount);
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
                                action(3, 1, ENEMY),
                                action(4, 1, ENEMY),
                                action(5, 1, ENEMY),
                                action(0, 2, ENEMY)),
                        0),
                "行动数");

        assertChineseMessage(
                () -> fixture.flow().step(
                        ctx,
                        input,
                        new TurnDecision(
                                0,
                                List.of(),
                                List.of(
                                        action(0, 1, ENEMY),
                                        action(1, 1, ENEMY),
                                        action(2, 1, ENEMY),
                                        action(3, 1, ENEMY)),
                                0)),
                "不在前排");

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

        // 第 4 步：OD 队列清空后先恢复最初挂起的主回合（turn=0, subTurn=4），不立即进入敌方回合
        TurnResult fourth = fixture.flow().step(ctx, third.state(), TurnDecision.empty());
        assertEquals(0, fourth.state().activeOdLevel());
        assertEquals(0, fourth.state().odTurnsRemaining());
        assertEquals(0, fourth.state().turn());
        assertEquals(4, fourth.state().subTurn());
        assertEquals(TurnKind.NORMAL, fourth.state().turnKind());
        assertFalse(fourth.state().suspendedNormalTurn());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);
        assertEquals(0, fixture.statusEngine().attackSkillUsedCount);

        // 第 5 步：恢复的主回合执行完毕后进入敌方回合，推进至下一主回合
        TurnResult fifth = fixture.flow().step(ctx, fourth.state(), TurnDecision.empty());
        assertEquals(1, fifth.state().turn());
        assertEquals(0, fifth.state().subTurn());
        assertEquals(TurnKind.NORMAL, fifth.state().turnKind());
        assertEquals(1, fixture.statusEngine().enemyTurnEndCount);
    }

    // ------------------------------------------------------------------
    // 11. EX#106 P0 回归测试
    // ------------------------------------------------------------------

    @Test
    void odSpOvercapCapsAt99AndNormalRecoveryPreservesOverflow() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, st -> {
            st.setOdGauge(300.0);
            st.setSp(0, 90);
            st.setSp(1, 25);
        });

        // 成员 0：90 (>= maxSp=20) 自然回复保留 90，开 OD3 (+20) 封顶至 99
        // 成员 1：25 (>= maxSp=20) 自然回复保留 25，开 OD3 (+20) -> 45
        TurnResult odStep = fixture.flow().step(ctx, input, new TurnDecision(3, List.of(), List.of(), 0));
        assertEquals(99, odStep.state().sp(0));
        assertEquals(45, odStep.state().sp(1));

        // 回到普通回合后，自然回 SP 不得将已突破上限的 99 / 45 截断回 maxSp=20
        BattleRuntimeState nextNormalInput = odStep.state().toMutable().freeze();
        TurnResult secondOd = fixture.flow().step(ctx, nextNormalInput, TurnDecision.empty());
        assertEquals(99, secondOd.state().sp(0));
        assertEquals(45, secondOd.state().sp(1));

        TurnResult thirdOd = fixture.flow().step(ctx, secondOd.state(), TurnDecision.empty());
        assertEquals(99, thirdOd.state().sp(0));
        assertEquals(45, thirdOd.state().sp(1));
        // 第三次推进消耗完 OD3 最后一回合后，恢复挂起的主回合（turn=0, subTurn=3）
        assertEquals(0, thirdOd.state().turn());
        assertEquals(3, thirdOd.state().subTurn());
        assertEquals(TurnKind.NORMAL, thirdOd.state().turnKind());

        // 执行恢复的挂起主回合：subTurn > 0 不触发自然回 SP，步末进入敌方回合推进至 turn=1
        TurnResult normalTurn = fixture.flow().step(ctx, thirdOd.state(), TurnDecision.empty());
        assertEquals("自然回复 SP: 0", events(normalTurn, "SP_RECOVERY").getFirst().message());
        assertEquals(1, normalTurn.state().turn());
        assertEquals(0, normalTurn.state().subTurn());
        assertEquals(TurnKind.NORMAL, normalTurn.state().turnKind());
        assertEquals(99, normalTurn.state().sp(0));
        assertEquals(45, normalTurn.state().sp(1));
        // 成员 2：初始 1 + 自然回 2 + OD3(+20) = 23，后续普通回合保留 23
        assertEquals(23, normalTurn.state().sp(2));

        // 敌方回合后的新主回合（subTurn == 0）恢复自然回 SP 日志
        TurnResult nextFreshNormal = fixture.flow().step(ctx, normalTurn.state(), TurnDecision.empty());
        assertEquals("自然回复 SP: 2", events(nextFreshNormal, "SP_RECOVERY").getFirst().message());
        assertEquals(99, nextFreshNormal.state().sp(0));
        assertEquals(45, nextFreshNormal.state().sp(1));
    }

    @Test
    void lb3UpgradePassiveOverridesLowerLbSamePrefixPassive() {
        CompiledSkillPart heal2 = new CompiledSkillPart(
                "sp2",
                new EffectPrimitive.ModifySp("HealSp", SpModifyMode.HEAL, false),
                TargetType.SELF, "", List.of(), List.of(2.0), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        CompiledSkillPart heal5 = new CompiledSkillPart(
                "sp5",
                new EffectPrimitive.ModifySp("HealSp", SpModifyMode.HEAL, false),
                TargetType.SELF, "", List.of(), List.of(5.0), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));

        CompiledPassive lb2 = new CompiledPassive(
                101, "p-lb2",
                new LocalizedText("闪光(小)", "", ""),
                new LocalizedText("", "", ""),
                EffectTiming.ON_BATTLE_START, "", 100, 0, 2, "", List.of(heal2));
        CompiledPassive lb3 = new CompiledPassive(
                102, "p-lb3",
                new LocalizedText("闪光[アビリティ強化]", "", ""),
                new LocalizedText("", "", ""),
                EffectTiming.ON_BATTLE_START, "", 100, 0, 3, "", List.of(heal5));

        BattleSimulator sim = new BattleSimulator();
        BattleContext lb2Ctx = context(BattleMode.NORMAL, defaultConfig(),
                List.of(member(0, List.of(lb2, lb3), 2)));
        // LB2 时未解锁 LB3，仍保留 LB2：1 + 2 = 3
        assertEquals(3, sim.initialState(lb2Ctx).sp(0));

        BattleContext lb3Ctx = context(BattleMode.NORMAL, defaultConfig(),
                List.of(member(0, List.of(lb2, lb3), 3)));
        // LB3 时 [アビリティ強化] 覆盖同前缀低破被动，不应叠加为 1 + 2 + 5 = 8
        assertEquals(6, sim.initialState(lb3Ctx).sp(0));
    }

    @Test
    void additionalHitTriggerPassiveRegistersWithoutImmediatePayloadAndFiresOnBreak() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());

        CompiledSkillPart listenerPart = new CompiledSkillPart(
                "listener",
                new EffectPrimitive.AdditionalHitTrigger("AdditionalHitOnBreaking", "Breaking"),
                TargetType.SELF, "", List.of(), List.of(0.0), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.ETERNAL, List.of()));
        CompiledSkillPart payloadOd = new CompiledSkillPart(
                "payload-od",
                new EffectPrimitive.ModifyOverDrive("OverDrivePointUp", OdModifyMode.POINT_UP, false),
                TargetType.SELF, "", List.of(), List.of(0.25), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));

        CompiledPassive breakingPassive = passive(
                501,
                EffectTiming.ON_BATTLE_START,
                "",
                0,
                List.of(listenerPart, payloadOd));
        CompiledPassive turnStartDupGuardPassive = passive(
                502,
                EffectTiming.ON_PLAYER_TURN_START,
                "",
                0,
                List.of(listenerPart, payloadOd));

        PartyMember m0 = new PartyMember(
                0, "m0", 1, "", "Fire", "Slash",
                new MemberStats(400, 400, 200, 200, 200, 200, 10_000L, 10_000L),
                List.of(),
                List.of(breakingPassive, turnStartDupGuardPassive),
                new EquipmentConfig(false, false, false, 1),
                0);
        BattleContext ctx = new BattleContext(
                BattleMode.NORMAL,
                defaultConfig(),
                List.of(m0),
                EnemySetup.dummy(10.0, 10_000.0),
                List.of(),
                catalog,
                10);
        BattleSimulator sim = new BattleSimulator();

        BattleRuntimeState init = sim.initialState(ctx);
        // 开战只注册监听状态，绝不立即执行 payload（odGauge 仍为 0）
        assertEquals(1, init.statusCount());
        assertEquals(0.0, init.odGauge(), 1e-9);

        // 第 1 回合空过：ON_PLAYER_TURN_START 再次经过时不得重复注册监听器，且不触发载荷
        TurnResult idle = sim.stepTurn(ctx, init, TurnDecision.empty());
        assertEquals(1, idle.state().statusCount());
        assertEquals(0.0, idle.state().odGauge(), 1e-9);

        // 第 2 回合破盾：执行 payload（+25% OD）并记录 ADDITIONAL_HIT_TRIGGER 日志
        TurnResult brokenTurn = sim.stepTurn(
                ctx, idle.state(), new TurnDecision(0, List.of(), List.of(new ActionChoice(0, -1, -1)), 0));
        assertTrue(brokenTurn.state().broken());
        assertTrue(brokenTurn.state().odGauge() >= 25.0,
                "破盾后应执行被动载荷增加 25% OD，实际为: " + brokenTurn.state().odGauge());
        assertTrue(brokenTurn.log().stream()
                .anyMatch(entry -> entry instanceof TurnEventLog event
                        && "ADDITIONAL_HIT_TRIGGER".equals(event.phase())));
    }

    @Test
    void additionalHitOnHealedSpWithoutSelfHealTriggersOnAllyActiveSkillOnly() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = StatusCatalog.from(data.specialStatuses());

        CompiledSkillPart spHealListener = new CompiledSkillPart(
                "listener-healed-sp",
                new EffectPrimitive.AdditionalHitTrigger(
                        "AdditionalHitOnHealedSpWithoutSelfHeal", "HealedSpWithoutSelfHeal"),
                TargetType.SELF, "", List.of(), List.of(0.0), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.ETERNAL, List.of()));
        CompiledSkillPart payloadSelfSp = new CompiledSkillPart(
                "payload-self-sp",
                new EffectPrimitive.ModifySp("HealSp", SpModifyMode.HEAL, false),
                TargetType.SELF, "", List.of(), List.of(3.0), List.of(30.0), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        CompiledSkillPart payloadOd = new CompiledSkillPart(
                "payload-od",
                new EffectPrimitive.ModifyOverDrive("OverDrivePointUp", OdModifyMode.POINT_UP, false),
                TargetType.SELF, "", List.of(), List.of(0.25), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));

        CompiledPassive selfBonusPassive = passive(
                601, EffectTiming.ON_FIRST_BATTLE_START, "", 0, List.of(spHealListener, payloadSelfSp));
        CompiledPassive odBonusPassive = passive(
                602, EffectTiming.ON_FIRST_BATTLE_START, "", 3, List.of(spHealListener, payloadOd));

        CompiledSkillPart allyHealPart = new CompiledSkillPart(
                "ally-heal-sp",
                new EffectPrimitive.ModifySp("HealSp", SpModifyMode.HEAL, false),
                TargetType.ALLY_ALL, "", List.of(), List.of(4.0), List.of(30.0), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        CompiledSkill allyHealSkill = new CompiledSkill(
                7001, "TestAllyHealSp", new LocalizedText("", "", ""), new LocalizedText("", "", ""),
                0, TargetType.ALLY_ALL, ConsumeType.SP, 0, 1, 0, false, false,
                List.of(-1), null, "", "", "", List.of(), List.of(allyHealPart), List.of(), List.of());

        PartyMember healer = new PartyMember(
                0, "healer", 1, "", "Light", "Stab",
                new MemberStats(400, 400, 200, 200, 200, 200, 10_000L, 10_000L),
                List.of(new SkillLoadout(allyHealSkill, 1, -1)),
                List.of(),
                new EquipmentConfig(false, false, false, 1),
                0);
        PartyMember listenerSelf = new PartyMember(
                1, "listener", 2, "", "Light", "Stab",
                new MemberStats(400, 400, 200, 200, 200, 200, 10_000L, 10_000L),
                List.of(new SkillLoadout(allyHealSkill, 1, -1)),
                List.of(selfBonusPassive, odBonusPassive),
                new EquipmentConfig(false, false, false, 1),
                3);
        BattleContext ctx = new BattleContext(
                BattleMode.NORMAL,
                defaultConfig(),
                List.of(healer, listenerSelf),
                EnemySetup.dummy(1000.0, 10_000.0),
                List.of(),
                catalog,
                10);
        BattleSimulator sim = new BattleSimulator();

        BattleRuntimeState init = sim.initialState(ctx);
        assertEquals(0.0, init.odGauge(), 1e-9);

        // 自己释放回 SP 技能不得触发 AdditionalHitOnHealedSpWithoutSelfHeal（WithoutSelfHeal）
        TurnResult selfHealTurn = sim.stepTurn(ctx, init, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(1, 7001, 1)), 0));
        assertEquals(1 + 2 + 4, selfHealTurn.state().sp(1),
                "自回 SP 不应触发自身额外 +3 SP 追击");
        assertEquals(0.0, selfHealTurn.state().odGauge(), 1e-9,
                "自回 SP 不应触发 OD +25% 追击");

        // 队友释放主动回 SP 技能时，应同时触发两个受他人回 SP 被动（SP +4 再额外 +3，且 OD +25%）
        TurnResult allyHealTurn = sim.stepTurn(ctx, selfHealTurn.state(), new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, 7001, 1)), 0));
        assertEquals(7 + 2 + 4 + 3, allyHealTurn.state().sp(1),
                "队友主动回 SP 后应触发额外 +3 SP 追击");
        assertEquals(25.0, allyHealTurn.state().odGauge(), 1e-9,
                "队友主动回 SP 后应触发 OD +25% 追击");
        long triggerLogs = allyHealTurn.log().stream()
                .filter(entry -> entry instanceof TurnEventLog event
                        && "ADDITIONAL_HIT_TRIGGER".equals(event.phase())
                        && event.message().contains("AdditionalHitOnHealedSpWithoutSelfHeal"))
                .count();
        assertEquals(2L, triggerLogs, "单成员持有的两个同类型受他人回 SP 被动应各自记录触发日志");
    }

    @Test
    void partyMemberInitialSpBonusAppliesInInitialState() {
        PartyMember withBonus = new PartyMember(
                0, "bonus", 1, "", "", "",
                new MemberStats(100, 100, 100, 100, 100, 100, 10_000L, 10_000L),
                List.of(), List.of(), new EquipmentConfig(false, false, false, 0), 0, 5);
        PartyMember withoutBonus = member(1, List.of(), 0);
        BattleContext ctx = context(BattleMode.NORMAL, defaultConfig(), List.of(withBonus, withoutBonus));

        BattleRuntimeState init = new BattleSimulator().initialState(ctx);
        assertEquals(defaultConfig().initialSp() + 5, init.sp(0));
        assertEquals(defaultConfig().initialSp(), init.sp(1));
    }

    // ------------------------------------------------------------------
    // 12. 特殊回合被动时机
    // ------------------------------------------------------------------

    @Test
    void includeSpecialTimingTriggersOnEveryTurnKind() {
        List<PartyMember> party = List.of(
                member(0, List.of(passive(1, EffectTiming.ON_EVERY_TURN_INCLUDE_SPECIAL, "", 0,
                        List.of(part("a")))), 0));
        BattleContext ctx = context(BattleMode.NORMAL, defaultConfig(), party);

        for (TurnKind kind : List.of(TurnKind.NORMAL, TurnKind.OD, TurnKind.EXTRA)) {
            Fixture fixture = Fixture.of(ctx);
            BattleRuntimeState input = state(ctx, st -> {
                st.setTurnKind(kind);
                if (kind == TurnKind.OD) {
                    st.setActiveOdLevel(1);
                    st.setOdTurnsRemaining(1);
                }
            });

            TurnResult result = fixture.flow().step(ctx, input, TurnDecision.empty());

            assertEquals(1, fixture.effectApplier().sources.size(), "回合类型应触发: " + kind);
            assertEquals(1, events(result, "PASSIVE_TRIGGER").size(), "回合类型应触发: " + kind);
        }
    }

    @Test
    void additionalTurnStartTimingTriggersOnlyOnExtraTurns() {
        List<PartyMember> party = List.of(
                member(0, List.of(passive(1, EffectTiming.ON_ADDITIONAL_TURN_START, "", 0,
                        List.of(part("a")))), 0));
        BattleContext ctx = context(BattleMode.NORMAL, defaultConfig(), party);

        for (TurnKind kind : List.of(TurnKind.NORMAL, TurnKind.OD)) {
            Fixture fixture = Fixture.of(ctx);
            BattleRuntimeState input = state(ctx, st -> {
                st.setTurnKind(kind);
                if (kind == TurnKind.OD) {
                    st.setActiveOdLevel(1);
                    st.setOdTurnsRemaining(1);
                }
            });

            TurnResult result = fixture.flow().step(ctx, input, TurnDecision.empty());

            assertTrue(fixture.effectApplier().sources.isEmpty(), "非追加回合不应触发: " + kind);
            assertTrue(events(result, "PASSIVE_TRIGGER").isEmpty(), "非追加回合不应触发: " + kind);
        }

        Fixture extraFixture = Fixture.of(ctx);
        BattleRuntimeState extra = state(ctx, st -> st.setTurnKind(TurnKind.EXTRA));
        TurnResult extraResult = extraFixture.flow().step(ctx, extra, TurnDecision.empty());

        assertEquals(1, extraFixture.effectApplier().sources.size());
        assertEquals(1, events(extraResult, "PASSIVE_TRIGGER").size());
    }

    // ------------------------------------------------------------------
    // 13. 角色能力激活（神威状态）
    // ------------------------------------------------------------------

    @Test
    void divineMightActivationRunsBetweenSwapsAndActions() {
        BattleContext ctx = context(BattleMode.NORMAL, defaultConfig(), partyWithDivineMightMember());
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, st -> st.setToken(0, 10));

        TurnResult result = fixture.flow().step(ctx, input, new TurnDecision(
                0,
                List.of(new SwapOp(1, 4)),
                List.of(action(0, 1, ENEMY)),
                0,
                List.of(0)));

        assertTrue(result.state().divineMightMode(0));
        assertEquals(1, events(result, "ROLE_ABILITY").size());
        assertEquals("激活神威状态: 成员 0", events(result, "ROLE_ABILITY").getFirst().message());
        // 激活时机必须落在换位之后、行动结算之前
        assertTrue(indexOfPhase(result, "SWAP") < indexOfPhase(result, "ROLE_ABILITY"));
        assertTrue(indexOfPhase(result, "ROLE_ABILITY") < firstActionLogIndex(result));
    }

    @Test
    void divineMightActivationRejectsIllegalRequests() {
        BattleContext ctx = context(BattleMode.NORMAL, defaultConfig(), partyWithDivineMightMember());
        BattleRuntimeState input = state(ctx, st -> st.setToken(0, 10));

        Fixture wrongStyle = Fixture.of(ctx);
        assertChineseMessage(
                () -> wrongStyle.flow().step(ctx, input, new TurnDecision(
                        0, List.of(), List.of(), 0, List.of(1))),
                "神威");

        Fixture shortToken = Fixture.of(ctx);
        BattleRuntimeState lowToken = state(ctx, st -> st.setToken(0, 9));
        assertChineseMessage(
                () -> shortToken.flow().step(ctx, lowToken, new TurnDecision(
                        0, List.of(), List.of(), 0, List.of(0))),
                "Token 不足");

        Fixture alreadyActive = Fixture.of(ctx);
        BattleRuntimeState active = state(ctx, st -> {
            st.setToken(0, 10);
            st.setDivineMightMode(0, true);
        });
        assertChineseMessage(
                () -> alreadyActive.flow().step(ctx, active, new TurnDecision(
                        0, List.of(), List.of(), 0, List.of(0))),
                "已处于神威状态");

        Fixture outOfRange = Fixture.of(ctx);
        assertChineseMessage(
                () -> outOfRange.flow().step(ctx, input, new TurnDecision(
                        0, List.of(), List.of(), 0, List.of(6))),
                "角色能力激活成员索引越界");

        Fixture duplicate = Fixture.of(ctx);
        assertChineseMessage(
                () -> duplicate.flow().step(ctx, input, new TurnDecision(
                        0, List.of(), List.of(), 0, List.of(0, 0))),
                "角色能力激活成员重复");
    }

    // ------------------------------------------------------------------
    // 14. V2 主回合挂起与恢复时序
    // ------------------------------------------------------------------

    @Test
    void normalPreOdLv2InterleavesExtraBeforeOd2AndResumesWithoutDoubleSpButDecrementsCooldown() {
        List<PartyMember> baseParty = party(6);
        List<PartyMember> partyWithSkill = new ArrayList<>(baseParty);
        partyWithSkill.set(0, new PartyMember(
                0, "member-0", 0, "", "", "",
                new MemberStats(100, 100, 100, 100, 100, 100, 10_000L, 10_000L),
                List.of(new SkillLoadout(cooldownSlotSkill(), 1, -1)),
                List.of(),
                new EquipmentConfig(false, false, false, 0),
                0));
        BattleContext ctx = context(BattleMode.NORMAL, defaultConfig(), partyWithSkill);
        Fixture fixture = Fixture.of(ctx);
        // 仅在 OD1 步骤的行动中授予 m1 的追加回合掩码（0b010），后续空过步骤不会再次授予
        fixture.actionResolver().onResolve = st -> st.setExtraTurnMask(st.extraTurnMask() | 0b010);

        BattleRuntimeState input = state(ctx, st -> {
            st.setOdGauge(200.0);
            st.setSp(0, 0);
            st.setSp(1, 1);
            // m0 位于前排且持有 6 级属性印记：正常主回合自然回 2+1=3 SP，恢复主回合两者都不得回复
            st.setFireMark(0, 6);
            st.setSkillCooldown(0, 0, 5);
        });

        // 步骤 1：NORMAL(subTurn=0) 开启 PRE_OD Lv2，本步消耗 OD1（剩余 OD2 的 1 回合），OD1 内授予 EXTRA
        TurnResult afterPreOd = fixture.flow().step(
                ctx, input, new TurnDecision(2, List.of(), List.of(action(0, 7002, ENEMY)), 0));
        assertPosition(afterPreOd, 0, 1, TurnKind.EXTRA);
        assertTrue(afterPreOd.state().suspendedNormalTurn());
        assertEquals(2, afterPreOd.state().activeOdLevel());
        assertEquals(1, afterPreOd.state().odTurnsRemaining());
        assertEquals(0b010, afterPreOd.state().extraTurnMask());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);
        // 主回合开头自然回 SP 已结算一次（m0 含印记 +3，OD2 档再 +12），冷却未递减
        assertEquals("自然回复 SP: 2", events(afterPreOd, "SP_RECOVERY").getFirst().message());
        assertEquals(15, afterPreOd.state().sp(0));
        assertEquals(15, afterPreOd.state().sp(1));
        assertEquals(5, afterPreOd.state().skillCooldown(0, 0),
                "EXTRA 优先于剩余 OD 插入时不得递减技能冷却");

        // 步骤 2：先执行穿插的 EXTRA（消费掩码，不消耗剩余 OD 回合计数），随后推进到 OD2
        TurnResult afterExtra = fixture.flow().step(ctx, afterPreOd.state(), TurnDecision.empty());
        assertPosition(afterExtra, 0, 2, TurnKind.OD);
        assertTrue(afterExtra.state().suspendedNormalTurn());
        assertEquals(2, afterExtra.state().activeOdLevel());
        assertEquals(1, afterExtra.state().odTurnsRemaining());
        assertEquals(0, afterExtra.state().extraTurnMask());
        assertEquals("自然回复 SP: 0", events(afterExtra, "SP_RECOVERY").getFirst().message());
        assertEquals(15, afterExtra.state().sp(0));
        assertEquals(4, afterExtra.state().skillCooldown(0, 0),
                "进入 OD2 时应递减一次技能冷却（EXTRA 本身不递减）");

        // 步骤 3：执行 OD2 后 OD 结束，恢复挂起的主回合（同一 turn=0），作为非 EXTRA 回合递减一次冷却
        TurnResult resumedNormal = fixture.flow().step(ctx, afterExtra.state(), TurnDecision.empty());
        assertPosition(resumedNormal, 0, 3, TurnKind.NORMAL);
        assertFalse(resumedNormal.state().suspendedNormalTurn());
        assertEquals(0, resumedNormal.state().activeOdLevel());
        assertEquals(0, resumedNormal.state().odTurnsRemaining());
        assertEquals(15, resumedNormal.state().sp(0));
        assertEquals(15, resumedNormal.state().sp(1));
        assertEquals(3, resumedNormal.state().skillCooldown(0, 0),
                "恢复挂起的主回合作为非 EXTRA 回合应递减一次技能冷却（4 -> 3）");
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);
        assertTrue(events(resumedNormal, "TURN_ADVANCE").stream()
                .anyMatch(event -> event.message().contains("恢复挂起的主回合")));

        // 步骤 4：执行恢复的挂起主回合（subTurn=3 > 0）——自然回 SP 与 6 级印记加成均为 0，随后敌方回合递减冷却至 2
        TurnResult afterResumed = fixture.flow().step(ctx, resumedNormal.state(), TurnDecision.empty());
        TurnEventLog resumedRecovery = events(afterResumed, "SP_RECOVERY").getFirst();
        assertEquals("自然回复 SP: 0", resumedRecovery.message());
        assertEquals(TurnKind.NORMAL, resumedRecovery.turnKind());
        assertEquals(3, resumedRecovery.subTurn());
        assertEquals(15, afterResumed.state().sp(0),
                "恢复的挂起主回合不得重复回复基础 SP 或属性印记 SP");
        assertEquals(15, afterResumed.state().sp(1),
                "恢复的挂起主回合不得为无印记成员重复回复自然 SP");
        assertPosition(afterResumed, 1, 0, TurnKind.NORMAL);
        assertEquals(1, fixture.statusEngine().enemyTurnEndCount);
        assertEquals(2, afterResumed.state().skillCooldown(0, 0),
                "恢复主回合后的敌方回合应再递减一次冷却（3 -> 2）");
    }

    @Test
    void normalPreOdRunsPendingOdQueueBeforeResumingSuspendedMainTurn() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        BattleRuntimeState input = state(ctx, st -> st.setOdGauge(500.0));

        // 前置 OD2（2 回合）立即开启，后置 OD1 进入 pendingOdQueue
        TurnResult first = fixture.flow().step(ctx, input, new TurnDecision(2, List.of(), List.of(), 1));
        assertPosition(first, 0, 1, TurnKind.OD);
        assertEquals(2, first.state().activeOdLevel());
        assertEquals(1, first.state().odTurnsRemaining());
        assertEquals(1, first.state().pendingOdCount());
        assertTrue(first.state().suspendedNormalTurn());

        // OD2 第二回合结束后，先激活 pendingOdQueue 中的 OD1，而不是先恢复主回合
        TurnResult second = fixture.flow().step(ctx, first.state(), TurnDecision.empty());
        assertPosition(second, 0, 2, TurnKind.OD);
        assertEquals(1, second.state().activeOdLevel());
        assertEquals(1, second.state().odTurnsRemaining());
        assertEquals(0, second.state().pendingOdCount());
        assertTrue(second.state().suspendedNormalTurn());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);

        // 待执行 OD 队列清空后，才恢复挂起的主回合
        TurnResult resumed = fixture.flow().step(ctx, second.state(), TurnDecision.empty());
        assertPosition(resumed, 0, 3, TurnKind.NORMAL);
        assertEquals(0, resumed.state().activeOdLevel());
        assertEquals(0, resumed.state().odTurnsRemaining());
        assertFalse(resumed.state().suspendedNormalTurn());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);

        // 恢复的主回合行动完毕后才进入敌方回合，推进到下一主回合
        TurnResult afterEnemy = fixture.flow().step(ctx, resumed.state(), TurnDecision.empty());
        assertPosition(afterEnemy, 1, 0, TurnKind.NORMAL);
        assertEquals(1, fixture.statusEngine().enemyTurnEndCount);
        assertEquals("自然回复 SP: 0", events(afterEnemy, "SP_RECOVERY").getFirst().message());
    }

    @Test
    void preOdInsideExtraWithSuspendedMainTurnPreservesSuspendAndExtraMask() {
        BattleContext ctx = context(BattleMode.NORMAL);
        Fixture fixture = Fixture.of(ctx);
        fixture.actionResolver().onResolve = st -> st.setExtraTurnMask(st.extraTurnMask() | 0b001);
        BattleRuntimeState input = state(ctx, st -> st.setOdGauge(400.0));

        // NORMAL 开启 PRE_OD1 挂起主回合，OD1 内授予 EXTRA，本步结束进入 EXTRA
        TurnResult extraTurn = fixture.flow().step(
                ctx, input, new TurnDecision(1, List.of(), List.of(action(0, 7002, ENEMY)), 0));
        assertPosition(extraTurn, 0, 1, TurnKind.EXTRA);
        assertEquals(1, extraTurn.state().extraTurnMask());
        assertTrue(extraTurn.state().suspendedNormalTurn());

        // 在 EXTRA 内再次开启 PRE_OD1：步骤切换为 OD 执行并消耗 1 个 OD 回合，随后因保留的掩码回到 EXTRA
        TurnResult afterNestedPreOd = fixture.flow().step(
                ctx, extraTurn.state(), new TurnDecision(1, List.of(), List.of(), 0));
        assertEquals(TurnKind.OD, events(afterNestedPreOd, "PRE_OD").getFirst().turnKind(),
                "EXTRA 内开启前置 OD 应将当前步骤切换为 OD");
        assertPosition(afterNestedPreOd, 0, 2, TurnKind.EXTRA);
        assertEquals(0, afterNestedPreOd.state().odTurnsRemaining());
        assertEquals(1, afterNestedPreOd.state().extraTurnMask(),
                "EXTRA 内开启前置 OD 时进入的追加回合掩码应保留到 OD 结束后");
        assertTrue(afterNestedPreOd.state().suspendedNormalTurn(),
                "EXTRA 内开启前置 OD 不得覆盖或清除已有的挂起主回合标记");
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);

        // 继续执行被保留的 EXTRA：消费掩码后恢复挂起的主回合
        TurnResult resumed = fixture.flow().step(ctx, afterNestedPreOd.state(), TurnDecision.empty());
        assertPosition(resumed, 0, 3, TurnKind.NORMAL);
        assertEquals(0, resumed.state().extraTurnMask());
        assertFalse(resumed.state().suspendedNormalTurn());
        assertEquals(0, fixture.statusEngine().enemyTurnEndCount);

        // 恢复主回合结束后再进入下一主回合
        TurnResult nextNormal = fixture.flow().step(ctx, resumed.state(), TurnDecision.empty());
        assertPosition(nextNormal, 1, 0, TurnKind.NORMAL);
        assertEquals(1, fixture.statusEngine().enemyTurnEndCount);
    }

    @Test
    void suspendedNormalTurnAffectsEqualityHashAndSurvivesCopyAndFreeze() {
        BattleContext ctx = context(BattleMode.NORMAL);
        BattleRuntimeState base = state(ctx, st -> st.setSuspendedNormalTurn(false));
        MutableBattleState modified = base.toMutable();
        modified.setSuspendedNormalTurn(true);
        BattleRuntimeState suspended = modified.freeze();

        assertFalse(base.suspendedNormalTurn());
        assertTrue(suspended.suspendedNormalTurn());
        assertNotEquals(base, suspended);
        assertNotEquals(base.hashCode(), suspended.hashCode());
        assertNotEquals(base.stateHash(), suspended.stateHash());

        assertTrue(suspended.copy().suspendedNormalTurn());
        assertEquals(suspended, suspended.copy());
        assertEquals(suspended.hashCode(), suspended.copy().hashCode());
        assertTrue(suspended.toMutable().freeze().suspendedNormalTurn());
        assertEquals(suspended, suspended.toMutable().freeze());
        assertEquals(suspended.stateHash(), suspended.toMutable().freeze().stateHash());

        // 清零挂起标记后应与基准状态重新相等
        MutableBattleState cleared = suspended.toMutable();
        cleared.setSuspendedNormalTurn(false);
        assertEquals(base, cleared.freeze());
        assertEquals(base.stateHash(), cleared.freeze().stateHash());
    }

    private static void assertPosition(TurnResult result, int turn, int subTurn, TurnKind turnKind) {
        assertEquals(turn, result.state().turn(), "turn 不符");
        assertEquals(subTurn, result.state().subTurn(), "subTurn 不符");
        assertEquals(turnKind, result.state().turnKind(), "turnKind 不符");
    }

    /** 构造仅用于占用技能槽以支持冷却数组读写的简单技能（结算由 fake 处理）。 */
    private static CompiledSkill cooldownSlotSkill() {
        return new CompiledSkill(
                7002, "TestCooldownSlot", new LocalizedText("", "", ""), new LocalizedText("", "", ""),
                0, TargetType.SINGLE, ConsumeType.SP, 0, 1, 1, false, false,
                List.of(-1), null, "", "", "", List.of(), List.of(), List.of(), List.of());
    }

    /** 构造首位成员样式编号为 1004208 的 6 人队伍。 */
    private static List<PartyMember> partyWithDivineMightMember() {
        List<PartyMember> party = new ArrayList<>(party(6));
        party.set(0, new PartyMember(
                0,
                "member-0",
                1004208,
                "",
                "",
                "",
                new MemberStats(100, 100, 100, 100, 100, 100, 10_000L, 10_000L),
                List.of(),
                List.of(),
                new EquipmentConfig(false, false, false, 0),
                0));
        return party;
    }
}
