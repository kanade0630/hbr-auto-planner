package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.SpModifyMode;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.golden.GoldenRotationLoader;
import com.hbr.planner.simulator.golden.GoldenRotationSpec;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** 针对 EX107（314.2w）差距分析中三项模拟器机制修复的回归测试。 */
class Ex107GapFixesTest {

    private static final int HYMN_BLESSING_STATUS_ID = 244000228;
    private static final int REDUCE_SP_STATUS_ID = 244000118;

    private static GoldenRotationSpec loadEx107Spec() throws IOException {
        Path moduleDir = Path.of("../../data/golden-rotations-parsed").normalize();
        Path rootDir = Path.of("data/golden-rotations-parsed").normalize();
        Path dir = Files.isDirectory(moduleDir) ? moduleDir : rootDir;
        List<GoldenRotationSpec> specs = GoldenRotationLoader.loadDirectory(dir);
        return specs.stream()
                .filter(spec -> "ex107-314.2w".equals(spec.id()))
                .findFirst()
                .orElseThrow(() -> new IllegalStateException("未找到 ex107-314.2w.json"));
    }

    @Test
    void initialDualBossSetupActivatesBothSlots() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);

        assertEquals(1, ctx.initialExtraEnemies().size(), "EX107 应装配 1 名开局额外在场 Boss");
        assertEquals(
                "BigotryGatePhantasm_scoreattack107_EX_b",
                ctx.initialExtraEnemies().getFirst().label());

        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState state = simulator.initialState(ctx);
        assertEquals(2, state.aliveEnemyCount(), "开局应同时激活双 Boss");
        assertTrue(state.enemyAlive(0));
        assertTrue(state.enemyAlive(1));
        assertEquals("BigotryGatePhantasm_scoreattack107_EX_a", state.enemyLabel(0));
        assertEquals("BigotryGatePhantasm_scoreattack107_EX_b", state.enemyLabel(1));
    }

    @Test
    void machinaDemonAltAbilitySupportsThreeUsesPerBattleAndAddsDualBossOd() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);

        // 成员 1 为 BIYamawaki08（styleId=1003108，携带 Passive.Machina_Demon 与 DRIVE 耳环+6）
        assertEquals(3, initial.machinaDemonRemaining(1));
        assertEquals(0, initial.machinaDemonRemaining(0));

        // 同一回合连续发动 2 次魔界骑兵启动且无普通行动：不推进回合；
        // BIYamawakiSkill55b 为 6-hit 独立指令，EX107 per_hit=100（1.0%/hit），双 Boss 单次 +12.0% OD，2 次合计 +24.0% OD
        TurnResult afterTwo = simulator.stepTurn(
                ctx, initial, new TurnDecision(0, List.of(), List.of(), 0, List.of(1, 1)));
        assertEquals(initial.turn(), afterTwo.state().turn(), "单独发动 Alt 不应推进回合");
        assertEquals(initial.subTurn(), afterTwo.state().subTurn());
        assertEquals(1, afterTwo.state().machinaDemonRemaining(1));
        double twoUsesOdGain = afterTwo.state().odGauge() - initial.odGauge();
        assertEquals(24.0, twoUsesOdGain, 1e-6);

        // 确认双 Boss 均被施加 FearOfDevil（244000185），并在紧随其后的敌方回合跳过行动（0 伤害、0 受击 OD）
        int fearCount = 0;
        for (int i = 0; i < afterTwo.state().statusCount(); i++) {
            if (afterTwo.state().statusId(i) == 244000185) {
                fearCount++;
            }
        }
        assertEquals(2, fearCount, "魔界骑兵启动应对双 Boss 各施加 1 层 FearOfDevil");
        double dpBeforeEnemyTurn = afterTwo.state().dp(0) + afterTwo.state().dp(1) + afterTwo.state().dp(2);
        double odBeforeEnemyTurn = afterTwo.state().odGauge();
        TurnResult afterEnemySkip = simulator.stepTurn(ctx, afterTwo.state(), TurnDecision.empty());
        double dpAfterEnemyTurn = afterEnemySkip.state().dp(0) + afterEnemySkip.state().dp(1) + afterEnemySkip.state().dp(2);
        assertEquals(dpBeforeEnemyTurn, dpAfterEnemyTurn, 1e-6, "FearOfDevil 生效期间敌方回合应跳过攻击，我方 0 伤害");
        assertEquals(odBeforeEnemyTurn, afterEnemySkip.state().odGauge(), 1e-6, "敌方跳过行动不应增加受击 OD");

        // 第 3 次发动：同一回合连续 3 次合计 +36.0% OD，剩余次数归零
        TurnResult afterThree = simulator.stepTurn(
                ctx, initial, new TurnDecision(0, List.of(), List.of(), 0, List.of(1, 1, 1)));
        assertEquals(0, afterThree.state().machinaDemonRemaining(1));
        assertEquals(36.0, afterThree.state().odGauge() - initial.odGauge(), 1e-6);

        // 第 4 次发动应被拒绝
        assertThrows(
                IllegalArgumentException.class,
                () -> simulator.stepTurn(
                        ctx, afterThree.state(), new TurnDecision(0, List.of(), List.of(), 0, List.of(1))));
    }

    @Test
    void hymnBlessingAndReduceSpLowerRegularSpSkillCost() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);

        // 查找成员 0 身上消耗 >= 10 的常规 SP 技能用于验证减耗
        int memberIndex = 0;
        PartyMember member = ctx.party().get(memberIndex);
        CompiledSkill targetSkill = member.skills().stream()
                .map(SkillLoadout::skill)
                .filter(s -> s.consumeType() == ConsumeType.SP && s.spCost() >= 10)
                .findFirst()
                .orElseThrow();
        int baseCost = targetSkill.spCost();

        // 剥离队伍自带的开局常驻 ReduceSp，隔离验证单个状态的减耗效果
        MutableBattleState cleanBase = initial.toMutable();
        for (int i = cleanBase.statusCount() - 1; i >= 0; i--) {
            if (cleanBase.statusTarget(i) == memberIndex && cleanBase.statusId(i) == REDUCE_SP_STATUS_ID) {
                cleanBase.removeStatus(i);
            }
        }
        BattleRuntimeState cleanInitial = cleanBase.freeze();

        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier effectApplier = new DefaultEffectApplier(statusEngine);
        DefaultActionResolver resolver = new DefaultActionResolver(statusEngine, effectApplier);
        ActionChoice choice = new ActionChoice(memberIndex, targetSkill.id(), 0, "", false);

        // SP 恰好等于 baseCost - 3：无圣歌的祝福时校验失败
        MutableBattleState stWithoutBuff = cleanInitial.toMutable();
        stWithoutBuff.setSp(memberIndex, baseCost - 3);
        Optional<String> errWithoutBuff = resolver.validate(ctx, stWithoutBuff, choice);
        assertTrue(errWithoutBuff.isPresent(), "缺少圣歌的祝福时 SP 不足应校验失败");

        // 附加圣歌的祝福（HymnBlessing -3 SP）后校验通过，施放后扣除 baseCost - 3 SP，且回合型祝福保持存活
        MutableBattleState stWithHymn = cleanInitial.toMutable();
        stWithHymn.setSp(memberIndex, baseCost - 3);
        stWithHymn.addStatus(
                HYMN_BLESSING_STATUS_ID, 3.0, 2, 2, memberIndex, false, EffectExitCond.PLAYER_TURN_END);
        assertTrue(resolver.validate(ctx, stWithHymn, choice).isEmpty(), "持有圣歌的祝福后应允许施放");
        resolver.resolve(ctx, stWithHymn, choice, new ArrayList<>());
        assertEquals(0, stWithHymn.sp(memberIndex));
        boolean hymnStillPresent = false;
        for (int i = 0; i < stWithHymn.statusCount(); i++) {
            if (stWithHymn.statusTarget(i) == memberIndex && stWithHymn.statusId(i) == HYMN_BLESSING_STATUS_ID) {
                hymnStillPresent = true;
                break;
            }
        }
        assertTrue(hymnStillPresent, "回合型圣歌的祝福不应在单次施法后被按次移除");

        // 附加按次型 ReduceSp（-2 SP，remaining=1）：施放后扣除 baseCost - 2 SP，并消耗该 ReduceSp 层数
        MutableBattleState stWithReduceSp = cleanInitial.toMutable();
        stWithReduceSp.setSp(memberIndex, baseCost - 2);
        stWithReduceSp.addStatus(
                REDUCE_SP_STATUS_ID, 2.0, 1, 2, memberIndex, false, EffectExitCond.COUNT);
        assertTrue(resolver.validate(ctx, stWithReduceSp, choice).isEmpty(), "持有 ReduceSp 后应允许施放");
        resolver.resolve(ctx, stWithReduceSp, choice, new ArrayList<>());
        assertEquals(0, stWithReduceSp.sp(memberIndex));
        boolean reduceSpStillPresent = false;
        for (int i = 0; i < stWithReduceSp.statusCount(); i++) {
            if (stWithReduceSp.statusTarget(i) == memberIndex && stWithReduceSp.statusId(i) == REDUCE_SP_STATUS_ID) {
                reduceSpStillPresent = true;
                break;
            }
        }
        assertFalse(reduceSpStillPresent, "按次型 ReduceSp 在施法后应被消耗移除");

        // 同时存在 HymnBlessing 与 100250804 写入的 ReduceSp(3) + 三乡 ReduceSp(1) 时，合计减耗为 4（不重复叠加为 7）
        MutableBattleState stNoDoubleCount = cleanInitial.toMutable();
        stNoDoubleCount.setSp(memberIndex, baseCost); // 初始 SP = baseCost
        stNoDoubleCount.addStatus(
                HYMN_BLESSING_STATUS_ID, 0.0, 2, 2, memberIndex, false, EffectExitCond.PLAYER_TURN_END);
        stNoDoubleCount.addStatus(
                REDUCE_SP_STATUS_ID, 3.0, 1, 2, memberIndex, true, EffectExitCond.PLAYER_TURN_END);
        stNoDoubleCount.addStatus(
                REDUCE_SP_STATUS_ID, 1.0, 99, 5, memberIndex, true, EffectExitCond.ETERNAL);
        resolver.resolve(ctx, stNoDoubleCount, choice, new ArrayList<>());
        assertEquals(4, stNoDoubleCount.sp(memberIndex),
                "HymnBlessing 与 100250804 的 ReduceSp(3) 共存时不得双重减耗，应与三乡 -1 合计减耗 4");
    }

    @Test
    void byakkoDoubleActionExecutesAttackSkillTwiceAndTriggersExSpHealTwice() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);

        // m0（Byakko06）满 DP 时触发 100260600 双动：施放 EX 攻击技能 46002611（暗影狂暴，开启限伤）
        MutableBattleState fullDpStart = initial.toMutable();
        fullDpStart.setSp(0, 20);
        fullDpStart.setSp(1, 10);
        fullDpStart.setSp(2, 10);
        TurnResult fullDpTurn = simulator.stepTurn(
                ctx,
                fullDpStart.freeze(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, 46002611, 0, "", true)), 0));

        // m0 残 DP 时不触发 100260600 双动：对照组
        MutableBattleState lowDpStart = initial.toMutable();
        lowDpStart.setDp(0, ctx.party().get(0).stats().maxDp() - 100.0);
        lowDpStart.setSp(0, 20);
        lowDpStart.setSp(1, 10);
        lowDpStart.setSp(2, 10);
        TurnResult lowDpTurn = simulator.stepTurn(
                ctx,
                lowDpStart.freeze(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, 46002611, 0, "", true)), 0));

        double fullDpDmg = fullDpTurn.log().stream()
                .filter(ActionLog.class::isInstance)
                .map(ActionLog.class::cast)
                .mapToDouble(ActionLog::damage)
                .sum();
        double lowDpDmg = lowDpTurn.log().stream()
                .filter(ActionLog.class::isInstance)
                .map(ActionLog.class::cast)
                .mapToDouble(ActionLog::damage)
                .sum();
        assertTrue(fullDpDmg >= lowDpDmg * 2.0,
                "满 DP 双动应使攻击技能执行 2 次（含第 2 次叠加前置效果），总伤害应不低于单动 2 倍: "
                        + fullDpDmg + " vs 2*" + lowDpDmg);
        assertEquals(lowDpTurn.state().sp(0), fullDpTurn.state().sp(0), "双动只应扣除一次技能 SP 消耗");
        assertEquals(lowDpTurn.state().skillUse(0), fullDpTurn.state().skillUse(0), "双动只应扣除一次技能次数");
        assertEquals(lowDpTurn.state().sp(1) + 2, fullDpTurn.state().sp(1),
                "满 DP 双动 EX 技能应触发 2 次 100260601，比单动多给队友 +2 SP");
        assertEquals(lowDpTurn.state().sp(2) + 2, fullDpTurn.state().sp(2),
                "满 DP 双动 EX 技能应触发 2 次 100260601，比单动多给队友 +2 SP");
    }

    @Test
    void overdriveStartPassiveSpHealAllowsOvercapAboveMaxSp() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);

        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(statusEngine);

        CompiledSkillPart healFourSp = new CompiledSkillPart(
                "TestOdStartSpHeal",
                new EffectPrimitive.ModifySp("HealSp", SpModifyMode.HEAL, false),
                TargetType.SELF,
                "",
                List.of(),
                List.of(4.0, 4.0),
                List.of(0.0, 0.0),
                List.of(),
                0,
                0,
                null,
                null,
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                null);

        // 1. ON_OVERDRIVE_START 时机下，已超过自然上限 20（如 23 SP）仍应继续叠加 +4 -> 27
        MutableBattleState odStartState = initial.toMutable();
        odStartState.setSp(0, 23);
        EffectSource odStartSource = new EffectSource(
                0, 9999001, 1, 0, EffectTiming.ON_OVERDRIVE_START, true, "");
        applier.applyPart(ctx, odStartState, odStartSource, healFourSp, new ArrayList<>());
        assertEquals(27, odStartState.sp(0), "OD 启动瞬间被动回复的 SP 应允许突破自然上限 20");

        // 2. 非 OD 启动时机（ON_PLAYER_TURN_START）仍受 maxSp=20 约束，不继续抬高已超上限的 SP
        MutableBattleState normalTurnState = initial.toMutable();
        normalTurnState.setSp(0, 23);
        EffectSource turnStartSource = new EffectSource(
                0, 9999002, 1, 0, EffectTiming.ON_PLAYER_TURN_START, true, "");
        applier.applyPart(ctx, normalTurnState, turnStartSource, healFourSp, new ArrayList<>());
        assertEquals(23, normalTurnState.sp(0), "常规回合开始的 SP 回复仍应遵守 maxSp=20 自然上限");
    }

    @Test
    void diagnoseEx107Turn1StartSp() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);

        StringBuilder sb = new StringBuilder();
        sb.append("=== EX107 INIT DIAGNOSTIC ===\n");
        sb.append("INIT SP: [");
        for (int i = 0; i < ctx.partySize(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(initial.sp(i));
        }
        sb.append("]\nINIT DarkMark: [");
        for (int i = 0; i < ctx.partySize(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(initial.darkMark(i));
        }
        sb.append("]\nINIT Statuses on party:\n");
        StatusCatalog catalog = ctx.statusCatalog();
        for (int i = 0; i < initial.statusCount(); i++) {
            int target = initial.statusTarget(i);
            if (target >= 0 && target < ctx.partySize()) {
                int id = initial.statusId(i);
                var ir = catalog.rawById(id);
                sb.append("  m").append(target)
                        .append(" id=").append(id)
                        .append(" typeId=").append(ir != null ? ir.typeId() : -1)
                        .append(" type=").append(ir != null ? ir.type() : "UNKNOWN")
                        .append(" label=").append(ir != null ? ir.label() : "UNKNOWN")
                        .append(" val=").append(initial.statusValue(i))
                        .append(" passive=").append(initial.statusIsPassive(i))
                        .append('\n');
            }
        }
        sb.append("Active passives for m0..m5:\n");
        for (int m = 0; m < ctx.partySize(); m++) {
            PartyMember member = ctx.party().get(m);
            sb.append("  m").append(m).append(' ').append(member.characterLabel())
                    .append(" (styleId=").append(member.styleId()).append(", LB=").append(member.limitBreak()).append("):\n");
            for (var p : PassiveTriggerSupport.activePassives(member)) {
                sb.append("    passive ").append(p.id()).append(' ').append(p.label())
                        .append(" timing=").append(p.timing())
                        .append(" reqLB=").append(p.requiredLimitBreak())
                        .append(" cond=").append(p.condition()).append('\n');
                for (var part : p.parts()) {
                    sb.append("      part prim=").append(part.primitive())
                            .append(" target=").append(part.targetType())
                            .append(" elems=").append(part.elements())
                            .append(" power=").append(part.power())
                            .append(" val=").append(part.value())
                            .append(" strval=").append(part.strval())
                            .append(" cond=").append(part.cond())
                            .append(" targetCond=").append(part.targetCondition())
                            .append(" statusLabels=").append(part.specialStatusLabels()).append('\n');
                }
            }
        }
        sb.append("All ElementGauge passives in master data:\n");
        for (var p : data.passives()) {
            boolean match = p.label().contains("Gauge") || p.label().contains("ElementGauge")
                    || p.parts().stream().anyMatch(pt -> pt.primitive().toString().contains("ElementGauge"));
            if (match) {
                sb.append("  passive ").append(p.id()).append(' ').append(p.label())
                        .append(" timing=").append(p.timing())
                        .append(" cond=").append(p.condition()).append('\n');
                for (var part : p.parts()) {
                    sb.append("    part prim=").append(part.primitive())
                            .append(" target=").append(part.targetType())
                            .append(" elems=").append(part.elements())
                            .append(" power=").append(part.power())
                            .append(" val=").append(part.value())
                            .append(" strval=").append(part.strval())
                            .append(" statusLabels=").append(part.specialStatusLabels()).append('\n');
                }
            }
        }
        TurnResult t1NoAction = simulator.stepTurn(
                ctx, initial, new TurnDecision(0, List.of(), List.of(), 0, List.of()));
        sb.append("T1 SP (after recoverSp + turnStartPassives, no actions): [");
        for (int i = 0; i < ctx.partySize(); i++) {
            if (i > 0) {
                sb.append(", ");
            }
            sb.append(t1NoAction.state().sp(i));
        }
        sb.append("]\nT1 PASSIVE_TRIGGER logs:\n");
        for (TurnLogEntry entry : t1NoAction.log()) {
            if (entry instanceof TurnEventLog event && "PASSIVE_TRIGGER".equals(event.phase())) {
                sb.append("  ").append(event.message()).append('\n');
            }
        }
        System.out.println(sb);
        assertEquals(15, t1NoAction.state().sp(0));
        assertEquals(10, t1NoAction.state().sp(1));
        assertEquals(10, t1NoAction.state().sp(2));
        assertEquals(8, t1NoAction.state().sp(3));
        assertEquals(8, t1NoAction.state().sp(4));
        assertEquals(8, t1NoAction.state().sp(5));
    }

    @Test
    void replayEx107FullAndCompare() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState state = simulator.initialState(ctx);
        StringBuilder sb = new StringBuilder();
        sb.append("=== EX107 FULL REPLAY ===\n");
        sb.append(String.format("ENEMY odRate: e0(%s)=%d, e1(%s)=%d\n",
                ctx.enemy().label(),
                ctx.enemy().odRate(),
                ctx.initialExtraEnemies().isEmpty() ? "none" : ctx.initialExtraEnemies().getFirst().label(),
                ctx.initialExtraEnemies().isEmpty() ? -1 : ctx.initialExtraEnemies().getFirst().odRate()));
        int completedSteps = 0;
        double s00Od = -1.0;
        int s10M2Sp = -1;
        double s22Damage = 0.0;
        for (int i = 0; i < spec.steps().size(); i++) {
            GoldenRotationSpec.StepSpec step = spec.steps().get(i);
            TurnDecision decision = new TurnDecision(
                    step.preOdLevel(),
                    step.swaps().stream()
                            .map(swap -> new SwapOp(swap.posA(), swap.posB()))
                            .toList(),
                    step.actions().stream()
                            .map(action -> new ActionChoice(
                                    action.memberIndex(),
                                    action.skillId(),
                                    action.targetIndex(),
                                    action.selectedElement(),
                                    action.damageLimiterOn()))
                            .toList(),
                    step.postOdLevel(),
                    step.roleAbilityActivations());
            try {
                TurnResult turn = simulator.stepTurn(ctx, state, decision);
                state = turn.state();
                completedSteps++;
                double turnDamage = 0.0;
                for (TurnLogEntry entry : turn.log()) {
                    if (entry instanceof ActionLog actionLog) {
                        turnDamage += actionLog.damage();
                    }
                }
                if (i == 0) {
                    s00Od = state.odGauge();
                } else if (i == 10) {
                    s10M2Sp = state.sp(2);
                } else if (i == 22) {
                    s22Damage = turnDamage;
                }
                List<Integer> actualSp = List.of(
                        state.sp(0), state.sp(1), state.sp(2), state.sp(3), state.sp(4), state.sp(5));
                GoldenRotationSpec.StepExpectation exp =
                        i < spec.expectations().size() ? spec.expectations().get(i) : null;
                sb.append(String.format(
                        "S%02d T%d.%d(%s) SP=%s (exp=%s) OD=%.1f%% (exp=%s) dmg=%.0f e0=(%.0f/%.0f) e1=(%.0f/%.0f)\n",
                        step.stepIndex(),
                        state.turn(),
                        state.subTurn(),
                        state.turnKind().name(),
                        actualSp,
                        exp != null ? exp.sp() : "N/A",
                        state.odGauge(),
                        exp != null ? String.format("%.1f%%", exp.odGauge()) : "N/A",
                        turnDamage,
                        state.enemyDp(0),
                        state.enemyHp(0),
                        state.enemyDp(1),
                        state.enemyHp(1)));
                if (i == 0) {
                    sb.append("  --- S00 LOGS ---\n");
                    for (TurnLogEntry entry : turn.log()) {
                        sb.append("    ").append(entry).append('\n');
                    }
                    sb.append("  --- S00 SKILLS ---\n");
                    for (int sid : List.of(46003115, 46002515, 46001138)) {
                        CompiledSkill sk = data.skills().stream()
                                .filter(s -> s.id() == sid)
                                .findFirst()
                                .orElse(null);
                        if (sk != null) {
                            sb.append("    skill ").append(sk.id()).append(' ').append(sk.label())
                                    .append(" cost=").append(sk.spCost())
                                    .append(" costMod=").append(sk.costModifier())
                                    .append(" hits=").append(sk.hitCount())
                                    .append(" skillHits=").append(sk.skillHits().size()).append('\n');
                            for (var p : sk.preEffects()) {
                                sb.append("      [pre] prim=").append(p.primitive())
                                        .append(" target=").append(p.targetType())
                                        .append(" cond=").append(p.cond())
                                        .append(" power=").append(p.power())
                                        .append(" val=").append(p.value())
                                        .append(" hits=").append(p.hits().size()).append('\n');
                            }
                            for (var p : sk.attackParts()) {
                                sb.append("      [atk] prim=").append(p.primitive())
                                        .append(" target=").append(p.targetType())
                                        .append(" cond=").append(p.cond())
                                        .append(" power=").append(p.power())
                                        .append(" val=").append(p.value())
                                        .append(" hits=").append(p.hits().size()).append('\n');
                            }
                            for (var p : sk.postEffects()) {
                                sb.append("      [post] prim=").append(p.primitive())
                                        .append(" target=").append(p.targetType())
                                        .append(" cond=").append(p.cond())
                                        .append(" power=").append(p.power())
                                        .append(" val=").append(p.value())
                                        .append(" hits=").append(p.hits().size()).append('\n');
                            }
                        }
                    }
                } else if (i == 3 || i == 4 || i == 5 || i == 10 || i == 12 || i == 22) {
                    sb.append(String.format("  --- S%02d LOGS ---\n", i));
                    for (TurnLogEntry entry : turn.log()) {
                        sb.append("    ").append(entry).append('\n');
                    }
                    if (i == 22) {
                        sb.append(String.format("  S22 breakRate: e0=%.4f e1=%.4f defeated: e0=%s e1=%s\n",
                                state.enemyBreakRate(0), state.enemyBreakRate(1),
                                state.enemyHp(0) <= 0.0, state.enemyHp(1) <= 0.0));
                    }
                }
            } catch (RuntimeException ex) {
                sb.append(String.format("S%02d FAILED: %s: %s\n",
                        step.stepIndex(), ex.getClass().getSimpleName(), ex.getMessage()));
                for (var act : step.actions()) {
                    CompiledSkill sk = data.skills().stream()
                            .filter(s -> s.id() == act.skillId())
                            .findFirst()
                            .orElse(null);
                    sb.append(String.format("  action m%d skill=%d(%s) cond=[%s]\n",
                            act.memberIndex(), act.skillId(), sk != null ? sk.label() : "?",
                            sk != null ? sk.cond() : "?"));
                }
                StringBuilder servants = new StringBuilder();
                for (int idx = 0; idx < state.statusCount(); idx++) {
                    if (state.statusId(idx) == 244000155) {
                        servants.append("m").append(state.statusTarget(idx)).append(" ");
                    }
                }
                sb.append("  BIYamawakiServant holders: ").append(servants).append('\n');
                break;
            }
        }
        System.out.println(sb);
        assertEquals(23, completedSteps, "EX107 全轴 23 步应全部零异常通过");
        assertTrue(s00Od >= 110.0 && s00Od <= 120.0, "S00 OD 应贴近视频 114.0%，实际=" + s00Od);
        assertEquals(4, s10M2Sp, "S10 m2(梢) SP 应精确对齐视频 4");
        assertTrue(state.enemyHp(0) <= 0.0 && state.enemyHp(1) <= 0.0, "S22 终局应击杀双 Boss");
        assertTrue(state.enemyBreakRate(0) >= 8.9, "S22 破坏率应不低于 8.9，实际=" + state.enemyBreakRate(0));
        assertTrue(s22Damage > 2_000_000_000.0, "S22 单回合总伤应超过 20 亿，实际=" + s22Damage);
    }

    @Test
    void specifiedSkillPassivesTriggerMoraleAndAdditionalTurn() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);

        // 1. 梢（m2）携带 100250801：施放 46002515（寂靜之鐮）后全队士气 +2（2 -> 4）
        MutableBattleState seed = initial.toMutable();
        seed.swapOrder(0, 2);
        seed.setSp(2, 15);
        int moraleBefore = initial.morale(2);
        TurnResult afterSilence = simulator.stepTurn(
                ctx,
                seed.freeze(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(2, 46002515, -2, "", true)), 0));
        assertEquals(moraleBefore + 2, afterSilence.state().morale(2),
                "100250801 应在施放 46002515 后使全队士气 +2");

        // 2. 朝仓（m4）携带 100151001：施放 46001527（桑納托斯之鐮）后获得追加回合（extraTurnMask 含 m4）
        MutableBattleState karenSeed = initial.toMutable();
        karenSeed.swapOrder(0, 4);
        karenSeed.setSp(4, 15);
        TurnResult afterThanatos = simulator.stepTurn(
                ctx,
                karenSeed.freeze(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(4, 46001527, 0, "", true)), 0));
        assertEquals(TurnKind.EXTRA, afterThanatos.state().turnKind(),
                "100151001 应在施放 46001527 后触发追加回合");
        assertTrue((afterThanatos.state().extraTurnMask() & (1 << 4)) != 0
                || afterThanatos.log().stream().anyMatch(e -> e instanceof TurnEventLog t
                        && "ADDITIONAL_HIT_TRIGGER".equals(t.phase())
                        && t.message().contains("100151001")),
                "应记录朝仓指定技能追击被动 100151001 触发");
    }

    @Test
    void additionalHitOnExtraSkillIgnoresNonExRestrictedSkill() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);

        // 破损白虎满 DP 以关闭双动，单独验证技能是否为 EX 触发 100260601 给队友 +2 SP
        MutableBattleState base = initial.toMutable();
        base.setDp(0, ctx.party().get(0).stats().maxDp() - 100.0);
        base.setSp(0, 20);
        base.setSp(1, 10);
        base.setSp(2, 10);
        BattleRuntimeState ready = base.freeze();

        // 46002610（ByakkoSkill07）虽然 restricted=true，但属于 Skill01..Skill49 常规专属技，不应触发 100260601
        TurnResult nonExTurn = simulator.stepTurn(
                ctx,
                ready,
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, 46002610, -1, "", true)), 0));
        assertFalse(nonExTurn.log().stream().anyMatch(e -> e instanceof TurnEventLog t
                        && "ADDITIONAL_HIT_TRIGGER".equals(t.phase())
                        && t.message().contains("100260601")),
                "非 EX 的 ByakkoSkill07 不应触发 AdditionalHitOnExtraSkill");

        // 46002611（ByakkoSkill53）属于 Skill50+ EX 技能，应正常触发 100260601
        TurnResult exTurn = simulator.stepTurn(
                ctx,
                ready,
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, 46002611, 0, "", true)), 0));
        assertTrue(exTurn.log().stream().anyMatch(e -> e instanceof TurnEventLog t
                        && "ADDITIONAL_HIT_TRIGGER".equals(t.phase())
                        && t.message().contains("100260601")),
                "真正的 EX 技能 ByakkoSkill53 应触发 AdditionalHitOnExtraSkill");
        assertEquals(nonExTurn.state().sp(1) + 2, exTurn.state().sp(1),
                "触发 100260601 后队友应比释放非 EX 技多回复 +2 SP");
    }

    @Test
    void exOdOverrideScalesHitOdAndUsesFixedPerHitTaken() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        assertEquals(0.4, ctx.effectiveHitOdScale(0.0), 1e-6);
        assertEquals(20.0, ctx.effectiveEnemyHitTakenOdPercent(0.0), 1e-6);

        // 1. 攻击技能 OD：S00 中 m3 茅森释放 46001138（5-hit 全体打双 Boss，无 DRIVE 耳环，+超越满槽 100%）：
        //    5 hit × 2 Boss × 1.0% = +10.0%（而非标准 2.5% 的 +25.0%）
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);
        TurnResult afterS00 = simulator.stepTurn(
                ctx,
                initial,
                new TurnDecision(
                        0,
                        List.of(new SwapOp(0, 3)),
                        List.of(
                                new ActionChoice(1, 46003115, 2, "", false),
                                new ActionChoice(2, 46002515, -2, "", true),
                                new ActionChoice(3, 46001138, 0, "", true)),
                        0));
        assertTrue(afterS00.state().odGauge() >= 113.0 && afterS00.state().odGauge() <= 116.0,
                "EX107 per_hit=100 下 S00 OD 应约为 114.3%，实际=" + afterS00.state().odGauge());

        // 2. 敌方受击 OD：单体多段攻击仅固定 +20.0% / 技能；全体攻击命中 3 名角色固定 +60.0% / 技能
        MutableBattleState emptyTurnSeed = initial.toMutable();
        emptyTurnSeed.setOdGauge(0.0);
        TurnResult afterEnemyT1 = simulator.stepTurn(ctx, emptyTurnSeed.freeze(), TurnDecision.empty());
        // EX107 双 Boss T1 均为单体攻击（1hit + 3hit），合计固定 +40.0%
        assertEquals(40.0, afterEnemyT1.state().odGauge(), 1e-6,
                "EX107 T1 两发单体攻击（1hit+3hit）受击回 OD 应合计 +40.0%");
    }

    @Test
    void activeFunnelSelectsSingleStrongestWithoutStackingWhileKeepingPassiveFunnel() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);

        int funnelId = ctx.statusCatalog().findByLabel("SpecialStatus.Funnel").orElseThrow().id();
        MutableBattleState st = initial.toMutable();
        // 清理成员 0 原有状态后注入：被动 Funnel（2×0.12）、弱主动 Funnel（5×0.12=0.60）、强主动 Funnel（3×0.50=1.50）×2
        for (int i = st.statusCount() - 1; i >= 0; i--) {
            if (st.statusTarget(i) == 0 && st.statusId(i) == funnelId) {
                st.removeStatus(i);
            }
        }
        st.addStatus(funnelId, DefaultStatusEngine.encodeFunnelValue(2, 0.12), 99, 0, 0, true, EffectExitCond.ETERNAL);
        st.addStatus(funnelId, DefaultStatusEngine.encodeFunnelValue(5, 0.12), 5, 2, 0, false, EffectExitCond.PLAYER_TURN_END);
        st.addStatus(funnelId, DefaultStatusEngine.encodeFunnelValue(3, 0.50), 3, 0, 0, false, EffectExitCond.PLAYER_TURN_END);
        st.addStatus(funnelId, DefaultStatusEngine.encodeFunnelValue(3, 0.50), 3, 0, 0, false, EffectExitCond.PLAYER_TURN_END);

        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        AttackProfile darkAttack = new AttackProfile(
                46002611, "Stab", List.of("Dark"), 5, false, BattleRuntimeState.ENEMY_TARGET_INDEX);
        ModifierSnapshot mods = statusEngine.modifiersFor(ctx, st, 0, darkAttack);
        assertEquals(6, mods.superChain(), "主动普通 Funnel 应叠加数值最高的 2 层（3×0.50 + 3×0.50）");
        assertEquals(2, mods.midChain(), "弱主动 Funnel（5×0.12=0.60）应被截断，被动 Funnel（2×0.12）应保留");
    }

    @Test
    void elementTranscendenceGaugeChargesTriggersOdAndAppliesBurstModifiers() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        assertTrue(ctx.elementTranscendence().isActive(), "EX107 应由三乡初始被动自动激活暗属性超越量表");
        assertEquals("Dark", ctx.elementTranscendence().element());
        assertEquals(90.0, ctx.elementTranscendence().initialGauge(), 1e-6);

        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);
        assertEquals(90.0, initial.elementTranscendenceGauge(), 1e-6);
        assertFalse(initial.elementTranscendenceBurstActive());
        assertFalse(initial.elementTranscendenceFullOdGranted());

        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        AttackProfile darkAttack = new AttackProfile(
                46003116, "Slash", List.of("Dark"), 1, false, BattleRuntimeState.ENEMY_TARGET_INDEX);
        ModifierSnapshot beforeBurst = statusEngine.modifiersFor(ctx, initial.toMutable(), 1, darkAttack);

        // 执行 EX107 S00（3 名暗属性成员行动）：90% + 3×4% -> 100%，触发爆裂与一次性 +100% OD
        GoldenRotationSpec.StepSpec s00 = spec.steps().getFirst();
        TurnDecision d00 = new TurnDecision(
                s00.preOdLevel(),
                s00.swaps().stream().map(s -> new SwapOp(s.posA(), s.posB())).toList(),
                s00.actions().stream()
                        .map(a -> new ActionChoice(
                                a.memberIndex(), a.skillId(), a.targetIndex(),
                                a.selectedElement(), a.damageLimiterOn()))
                        .toList(),
                s00.postOdLevel(),
                s00.roleAbilityActivations());
        TurnResult afterS00 = simulator.stepTurn(ctx, initial, d00);
        assertEquals(100.0, afterS00.state().elementTranscendenceGauge(), 1e-6);
        assertTrue(afterS00.state().elementTranscendenceBurstActive());
        assertTrue(afterS00.state().elementTranscendenceFullOdGranted());
        assertTrue(afterS00.state().odGauge() >= 110.0, "EX107 per_hit=100 下满超越量表应额外回复 +100% OD（合计约 114.3%）");

        // 验证满 100% 后的乘区增量：被动加攻 +300%、破坏率上升量 +10%、必定暴击、加攻/减益效果量 +20%
        MutableBattleState burstState = initial.toMutable();
        burstState.setElementTranscendenceGauge(100.0);
        burstState.setElementTranscendenceBurstActive(true);
        ModifierSnapshot afterBurst = statusEngine.modifiersFor(ctx, burstState, 1, darkAttack);
        assertEquals(300.0, afterBurst.passiveAtk() - beforeBurst.passiveAtk(), 1e-6);
        assertEquals(0.10, afterBurst.breakRateBonus() - beforeBurst.breakRateBonus(), 1e-6);
        assertTrue(afterBurst.forceCrit(), "爆裂状态下对应属性攻击应必定暴击");
        assertEquals(
                1.20,
                DefaultStatusEngine.consumeAndComputeAmplifier(ctx, burstState, 1, true, false, false)
                        .valueMultiplier(),
                1e-6);
        assertEquals(
                1.20,
                DefaultStatusEngine.consumeAndComputeAmplifier(ctx, burstState, 1, false, false, true)
                        .valueMultiplier(),
                1e-6);
    }

    @Test
    void tokenSetByAttackedGrantsTokenOnLandedHitAndSkipsDodgedHit() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);

        int tokenByAttackedId = ctx.statusCatalog()
                .findByLabel("SpecialStatus.TokenSetByAttacked")
                .orElseThrow()
                .id();
        assertEquals(244000094, tokenByAttackedId);
        int invincibleId = ctx.statusCatalog()
                .findByLabel("SpecialStatus.Invincible")
                .orElseThrow()
                .id();
        int maxToken = ctx.config().maxToken();

        // 1. EX107 双 Boss T1 共发动两发单体攻击（1 hit + 3 hit），每次受击技能仅 +1 Token，合计 +2（不按 4 hit 叠加）
        MutableBattleState hitSeed = initial.toMutable();
        hitSeed.setToken(0, 0);
        hitSeed.addStatus(tokenByAttackedId, 1.0, 0, 0, 0, true, EffectExitCond.ETERNAL);
        TurnResult afterHit = simulator.stepTurn(ctx, hitSeed.freeze(), TurnDecision.empty());
        assertEquals(2, afterHit.state().token(0),
                "两发单体攻击（1hit+3hit）命中持有 TokenSetByAttacked 的成员后应恰好 +2 Token");

        // 2. Token 接近上限时应夹紧至 maxToken
        MutableBattleState capSeed = initial.toMutable();
        capSeed.setToken(0, maxToken - 1);
        capSeed.addStatus(tokenByAttackedId, 1.0, 0, 0, 0, true, EffectExitCond.ETERNAL);
        TurnResult afterCap = simulator.stepTurn(ctx, capSeed.freeze(), TurnDecision.empty());
        assertEquals(maxToken, afterCap.state().token(0),
                "TokenSetByAttacked 回复后不应超过 maxToken");

        // 3. 被无敌完全拦截（landedHits == 0）时不触发受击回 Token
        MutableBattleState dodgedSeed = initial.toMutable();
        dodgedSeed.setToken(0, 0);
        dodgedSeed.addStatus(tokenByAttackedId, 1.0, 0, 0, 0, true, EffectExitCond.ETERNAL);
        dodgedSeed.addStatus(invincibleId, 1.0, 10, 0, 0, false, EffectExitCond.COUNT);
        TurnResult afterDodged = simulator.stepTurn(ctx, dodgedSeed.freeze(), TurnDecision.empty());
        assertEquals(0, afterDodged.state().token(0),
                "攻击被无敌完全拦截（landedHits=0）时不应增加 Token");
    }

    @Test
    void mindEyeAndActiveFunnelStackTwoLayersAndDamageRateResistMultiplies() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState initial = simulator.initialState(ctx);
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();

        int mindEyeId = ctx.statusCatalog().findByLabel("SpecialStatus.MindEye").orElseThrow().id();
        int funnelId = ctx.statusCatalog().findByLabel("SpecialStatus.Funnel").orElseThrow().id();
        int drResistUpId = ctx.statusCatalog().findByLabel("SpecialStatus.DamageRateResistUp").orElseThrow().id();

        AttackProfile darkAttack = new AttackProfile(1, "slash", List.of("Dark"), 1, false,
                BattleRuntimeState.ENEMY_TARGET_INDEX);
        ModifierSnapshot baseline = statusEngine.modifiersFor(ctx, initial.toMutable(), 1, darkAttack);
        MutableBattleState st = initial.toMutable();
        st.addStatus(mindEyeId, 60.0, 2, 0, 1, false, EffectExitCond.COUNT);
        st.addStatus(mindEyeId, 60.0, 2, 0, 1, false, EffectExitCond.COUNT);
        st.addStatus(funnelId, 2.25, 2, 0, 1, false, EffectExitCond.COUNT);
        st.addStatus(funnelId, 1.50, 2, 0, 1, false, EffectExitCond.COUNT);
        st.addStatus(drResistUpId, 0.30, 0, BattleRuntimeState.ENEMY_TARGET_INDEX,
                BattleRuntimeState.ENEMY_TARGET_INDEX, false, EffectExitCond.ETERNAL);

        ModifierSnapshot mods = statusEngine.modifiersFor(ctx, st, 1, darkAttack);
        assertEquals(120.0, mods.mindEyeBonus(), 1e-6, "2 层普通心眼应叠加为 120%");
        assertEquals(2, mods.bigChain(), "普通主动连击第 1 层应计入 bigChain");
        assertEquals(1, mods.superChain(), "普通主动连击第 2 层应计入 superChain");
        assertEquals(0.30, mods.enemyDrResist(), 1e-6, "敌人破坏率耐性应走独立字段乘算");
        assertEquals(baseline.breakRateBonus(), mods.breakRateBonus(), 1e-6, "敌人破坏率耐性不应与 breakRateBonus 加减抵消");
    }

    @Test
    void whiteStatHelpersIncludeMoraleAndEnemyDebuff() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        GoldenRotationSpec spec = loadEx107Spec();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();
        MutableBattleState st = simulator.initialState(ctx).toMutable();
        st.setMorale(1, 6);
        int disasterId = ctx.statusCatalog().findByLabel("SpecialStatus.Disaster").orElseThrow().id();
        st.addStatus(disasterId, 20.0, 2, 0, BattleRuntimeState.ENEMY_TARGET_INDEX, false, EffectExitCond.ENEMY_TURN_END);

        double memberBonus = DefaultStatusEngine.memberWhiteStatBonus(ctx, st, 1);
        double enemyDebuff = DefaultStatusEngine.enemyWhiteStatDebuff(ctx, st, BattleRuntimeState.ENEMY_TARGET_INDEX);
        assertTrue(memberBonus >= 30.0, "6 层士气至少提供 +30 全属性白值增益");
        assertEquals(20.0, enemyDebuff, 1e-6, "灾厄应提供 20 点敌方白值减益");
    }
}
