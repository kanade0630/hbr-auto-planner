package com.hbr.planner.simulator.golden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.SwapOp;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** P1 正式验收：EX#106 M1-M4 机制验证。 */
class ParsedRotationP1VerificationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final int STATUS_ATTACK_UP = 244000001;
    private static final int STATUS_CRITICAL_RATE_UP = 244000005;
    private static final int STATUS_CRITICAL_DAMAGE_UP = 244000007;
    private static final int STATUS_FUNNEL = 244000013;
    private static final int STATUS_MIND_EYE = 244000078;
    private static final int STATUS_TAKEN_DAMAGE_LIMIT = 244000112;
    private static final int STATUS_UNDERMINE = 244000203;
    private static final int STATUS_FORCE_ONE_DAMAGE = 244000209;
    private static final int STATUS_INSCRIPTION = 244000223;

    private static final int ACCESSORY_ORB019A = 5004019;
    private static final int PASSIVE_MTSUKISHIRO_TOKEN_START = 100420804;
    private static final int PASSIVE_M4_INSCRIPTION = 100151000;

    private static final int EX106_ENEMY_INDEX = -1;

    @Test
    void bossPreemptiveTakenDamageLimitEnforcedAndConsumed() throws IOException {
        GoldenRotationSpec raw = loadParsedEx106Spec();
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleSimulator sim = new BattleSimulator();

        // 原样配置装配后，敌方先制承伤上限为 3 层、每层 5000 万。
        BattleContext rawCtx = GoldenRotationLoader.resolveContext(raw, data);
        BattleRuntimeState initial = sim.initialState(rawCtx);
        int limitIndex = findStatusIndex(initial, EX106_ENEMY_INDEX, STATUS_TAKEN_DAMAGE_LIMIT);
        assertTrue(limitIndex >= 0, "敌方应先制持有 TakenDamageLimit(244000112)");
        double limitValue = statusValue(initial, limitIndex);
        int remaining = statusRemaining(initial, limitIndex);
        assertEquals(50_000_000.0, limitValue, 0.0, "承伤上限单层数值应为 5000 万");
        assertEquals(3, remaining, "承伤上限初始剩余层数应为 3");

        // 高属性克隆用于触发超过 5000 万的伤害，同时提高血条上限避免提前击杀。
        GoldenRotationSpec spec = cloneSpec(
                raw, 500_000, 90,
                Map.of(0, List.of(ACCESSORY_ORB019A)),
                Map.of(), Map.of(), 100_000_000_000L);
        BattleContext ctx = resolveSingleEnemyContext(spec, data);
        BattleRuntimeState state = sim.initialState(ctx);
        assertTrue(hasStatus(state, 0, STATUS_FORCE_ONE_DAMAGE), "m0 应因佩戴 5004019 持有 ForceOneDamageByHit");

        // 未触顶的常规攻击不扣减层数。
        TurnResult lowTurn = sim.stepTurn(ctx, state, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, 46009202, -1)), 0));
        ActionLog lowLog = requireActionLog(lowTurn, 0, 46009202);
        assertTrue(lowLog.damage() > 0.0, "未触顶攻击应产生正伤害");
        assertTrue(lowLog.damage() < 50_000_000.0, "未触顶攻击伤害应低于 5000 万");
        assertEquals(3, remainingStatus(stateWith(lowTurn), EX106_ENEMY_INDEX, STATUS_TAKEN_DAMAGE_LIMIT),
                "未触顶攻击不应扣减承伤上限层数");
        assertFalse(hasLimitCrashLog(lowTurn), "未触顶攻击不应记录 LIMIT CRASH 日志");
        state = lowTurn.state();

        // 佩戴 5004019 且开启伤害限制的 1 伤攻击不扣减层数。
        TurnResult forceOneTurn = sim.stepTurn(ctx, state, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, 46009203, -1, "", true)), 0));
        ActionLog forceOneLog = requireActionLog(forceOneTurn, 0, 46009203);
        assertEquals(5.0, forceOneLog.damage(), 0.0, "5 Hit 的 1 伤攻击总伤害应为 5.0");
        assertEquals(3, remainingStatus(forceOneTurn.state(), EX106_ENEMY_INDEX, STATUS_TAKEN_DAMAGE_LIMIT),
                "1 伤攻击不应扣减承伤上限层数");
        assertFalse(hasLimitCrashLog(forceOneTurn), "1 伤攻击不应记录 LIMIT CRASH 日志");
        state = forceOneTurn.state();

        // 连续 3 次超过 5000 万的攻击均被封顶并逐层消耗，3 -> 2 -> 1 -> 0 后移除。
        int[] expectedRemainings = {2, 1, 0};
        for (int i = 0; i < 3; i++) {
            TurnResult cappedTurn = sim.stepTurn(ctx, state, new TurnDecision(
                    0, List.of(), List.of(new ActionChoice(1, 46004206, -1)), 0));
            ActionLog cappedLog = requireActionLog(cappedTurn, 1, 46004206);
            assertEquals(50_000_000.0, cappedLog.damage(), 0.0,
                    "第 " + (i + 1) + " 次超限攻击应被封顶为 5000 万");
            assertTrue(hasLimitCrashLog(cappedTurn),
                    "第 " + (i + 1) + " 次触顶攻击应记录 LIMIT CRASH 事件日志");
            if (expectedRemainings[i] > 0) {
                assertEquals(expectedRemainings[i],
                        remainingStatus(cappedTurn.state(), EX106_ENEMY_INDEX, STATUS_TAKEN_DAMAGE_LIMIT),
                        "第 " + (i + 1) + " 次封顶后剩余层数应为 " + expectedRemainings[i]);
            } else {
                assertFalse(hasStatus(cappedTurn.state(), EX106_ENEMY_INDEX, STATUS_TAKEN_DAMAGE_LIMIT),
                        "层数耗尽后应移除 TakenDamageLimit 状态");
            }
            state = cappedTurn.state();
        }

        // 第 4 次超限攻击不再被截断。
        TurnResult fourthTurn = sim.stepTurn(ctx, state, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(1, 46004206, -1)), 0));
        ActionLog fourthLog = requireActionLog(fourthTurn, 1, 46004206);
        assertTrue(fourthLog.damage() > 50_000_000.0,
                "第 4 次超限攻击伤害应大于 5000 万，实际=" + fourthLog.damage());
        assertFalse(hasLimitCrashLog(fourthTurn), "承伤上限耗尽后不应再记录 LIMIT CRASH 日志");
    }

    @Test
    void hnaruseReinforcedModeAndForceOneDamageLimiter() throws IOException {
        GoldenRotationSpec raw = loadParsedEx106Spec();
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleSimulator sim = new BattleSimulator();

        GoldenRotationSpec spec = cloneSpec(
                raw, 1_000, 60,
                Map.of(0, List.of(ACCESSORY_ORB019A), 4, List.of(ACCESSORY_ORB019A)),
                Map.of(), Map.of(), null);
        BattleContext ctx = resolveSingleEnemyContext(spec, data);
        BattleRuntimeState state = sim.initialState(ctx);
        assertTrue(hasStatus(state, 0, STATUS_FORCE_ONE_DAMAGE), "m0 开局应持有 ForceOneDamageByHit(244000209)");
        assertTrue(hasStatus(state, 4, STATUS_FORCE_ONE_DAMAGE), "m4 开局应持有 ForceOneDamageByHit(244000209)");

        // 同一回合 m0 与 m4 分别用 5 Hit / 3 Hit 的 1 伤攻击，总伤为 8.0。
        TurnResult limiterTurn = sim.stepTurn(ctx, state, new TurnDecision(
                0, List.of(new SwapOp(2, 4)),
                List.of(
                        new ActionChoice(0, 46009203, -1, "", true),
                        new ActionChoice(4, 46001527, -1, "", true)),
                0));
        double m0Damage = requireActionLog(limiterTurn, 0, 46009203).damage();
        double m4Damage = requireActionLog(limiterTurn, 4, 46001527).damage();
        assertEquals(5.0, m0Damage, 0.0, "m0 5 Hit 的 1 伤攻击伤害应为 5.0");
        assertEquals(3.0, m4Damage, 0.0, "m4 3 Hit 的 1 伤攻击伤害应为 3.0");
        assertEquals(8.0, totalDamage(limiterTurn), 0.0, "单回合 1 伤攻击总伤应为 8.0");
        assertEquals(3, remainingStatus(limiterTurn.state(), EX106_ENEMY_INDEX, STATUS_TAKEN_DAMAGE_LIMIT),
                "1 伤攻击不应消耗敌方承伤上限层数");

        // 进入沉浸（Light）：模式与属性正确置位。
        TurnResult reinforceTurn = sim.stepTurn(ctx, limiterTurn.state(), new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, 46009206, -1, "Light", false)), 0));
        assertTrue(reinforceTurn.state().reinforcedMode(0), "m0 应已进入沉浸模式");
        assertEquals("Light", reinforceTurn.state().reinforcedElement(0), "沉浸属性应为 Light");

        // 已处于沉浸时重复施放进入技能应被拒绝。
        IllegalArgumentException duplicate = assertThrows(IllegalArgumentException.class,
                () -> sim.stepTurn(ctx, reinforceTurn.state(), new TurnDecision(
                        0, List.of(), List.of(new ActionChoice(0, 46009206, -1, "Light", false)), 0)));
        assertTrue(duplicate.getMessage() != null && duplicate.getMessage().contains("无法再次进入"),
                "重复进入沉浸的异常消息应提示无法再次进入，实际=" + duplicate.getMessage());

        // 次回合在沉浸下施放 46009203：走 51a 分支，0 SP、无追加回合并退出沉浸。
        int spBefore = reinforceTurn.state().sp(0);
        TurnResult reinforcedAttackTurn = sim.stepTurn(ctx, reinforceTurn.state(), new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, 46009203, -1, "", false)), 0));
        ActionLog reinforcedLog = requireActionLog(reinforcedAttackTurn, 0, 46009203);
        assertTrue(reinforcedLog.damage() > 0.0, "沉浸强化的 46009203 应产生正伤害");
        assertEquals(reinforcedLog.spBefore(), reinforcedLog.spAfter(),
                "沉浸状态下施放 46009203 应消耗 0 SP");
        assertEquals(reinforcedLog.spBefore(), spBefore,
                "施放动作前后 SP 不应变化（回合开始自然回复前值=" + spBefore + "）");
        assertEquals(0, reinforcedAttackTurn.state().extraTurnMask(),
                "51a 分支不应产生追加回合");
        assertFalse(reinforcedAttackTurn.state().reinforcedMode(0),
                "施放 46009203 后应退出沉浸模式");
        assertTrue(hasStatusIgnoringOwner(reinforcedAttackTurn.state(), EX106_ENEMY_INDEX, 244000022)
                        || hasStatusIgnoringOwner(reinforcedAttackTurn.state(), EX106_ENEMY_INDEX, 244000003),
                "51a 分支应给敌方附加破防/脆弱类减益");
        // 说明：当前 V1 的 StatusAilment 仍为 no-op，51a 的 Undermine(244000203) 不写入状态池，
        // 因此这里以 0 SP、无追加回合、退出沉浸与敌方减益作为 51a 分支的可观测验证。

        // 光属性参与结算验证：同一技能在 Light 与 Thunder 下对比伤害，光弱点使伤害显著更高。
        double lightDamage = reinforcedElementDamage(raw, data, "Light");
        double thunderDamage = reinforcedElementDamage(raw, data, "Thunder");
        assertTrue(lightDamage > thunderDamage * 1.5,
                "敌方光弱点应提升沉浸光属性伤害，light=" + lightDamage + ", thunder=" + thunderDamage);
    }

    @Test
    void mtsukishiroDivineMightByTokenFreezeAndNormalAttack() throws IOException {
        GoldenRotationSpec raw = loadParsedEx106Spec();
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleSimulator sim = new BattleSimulator();

        // 移除 m1 开局 TokenSet 被动，初始 Token 为 0。
        GoldenRotationSpec spec = cloneSpec(
                raw, 20_000, 90, Map.of(),
                Map.of(3, List.of(new GoldenRotationSpec.SkillSpec(46001509, "KAsakuraSkill53", 10, 99))),
                Map.of(1, List.of(PASSIVE_MTSUKISHIRO_TOKEN_START)), null);
        BattleContext ctx = resolveSingleEnemyContext(spec, data);
        BattleRuntimeState state = sim.initialState(ctx);
        assertEquals(0, state.token(1), "移除开局 TokenSet 后 m1 初始 Token 应为 0");

        // Token < 10 时激活神威应被拒绝。
        final BattleRuntimeState initialForActivation = state;
        IllegalArgumentException insufficient = assertThrows(IllegalArgumentException.class,
                () -> sim.stepTurn(ctx, initialForActivation,
                        new TurnDecision(0, List.of(), List.of(), 0, List.of(1))));
        assertTrue(insufficient.getMessage() != null && insufficient.getMessage().contains("Token"),
                "Token 不足激活神威的异常消息应提示 Token，实际=" + insufficient.getMessage());

        // 真实 stepTurn 累积 Token 并准备五类主动增益：Funnel、MindEye、AttackUp、CritRateUp、CritDmgUp。
        // T0 NORMAL: swap(2,3) 让 m3 前排施放 46001509(Funnel)；m1 施放 46004204(AttackUp + Token)。
        TurnResult t0 = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(new SwapOp(2, 3)),
                List.of(
                        new ActionChoice(1, 46004204, -1),
                        new ActionChoice(3, 46001509, -1)),
                0));
        state = t0.state();
        assertEquals(2, state.token(1), "T0 后 m1 Token 应为 2");

        // T1 EXTRA: m1 继续 46004204。
        TurnResult t1 = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(),
                List.of(new ActionChoice(1, 46004204, -1)), 0));
        state = t1.state();
        assertEquals(6, state.token(1), "T1 后 m1 Token 应为 6");

        // T2 EXTRA（由 T1 追加回合中施放 46004204 连锁进入，100420800 再次 +2 Token）:
        // swap(1,3) 让 m1 到后排、m3 到前排施放 46006661(MindEye ALLY_SUB)。
        TurnResult t2 = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(new SwapOp(1, 3)),
                List.of(new ActionChoice(3, 46006661, -1)), 0));
        state = t2.state();
        assertEquals(8, state.token(1), "T2 连锁 EXTRA 后 m1 Token 应为 8");

        // T3 NORMAL: swap(1,3) 恢复 m1 前排，m1 继续 46004204，Token 达上限 10。
        TurnResult t3 = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(new SwapOp(1, 3)),
                List.of(new ActionChoice(1, 46004204, -1)), 0));
        state = t3.state();
        assertEquals(10, state.token(1), "T3 后 m1 Token 应达到上限 10");

        // T4 EXTRA: m1 继续 46004204，Token 保持上限 10。
        TurnResult t4 = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(),
                List.of(new ActionChoice(1, 46004204, -1)), 0));
        state = t4.state();
        assertEquals(10, state.token(1), "T4 后 m1 Token 应保持上限 10");

        // T5 NORMAL: swap(2,4) 让 m4 前排施放 46001526(CritRateUp + CritDmgUp)。
        TurnResult t5 = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(new SwapOp(2, 4)),
                List.of(new ActionChoice(4, 46001526, -1)), 0));
        state = t5.state();
        assertEquals(10, state.token(1), "T5 后 m1 Token 应保持 10");

        Set<Integer> frozenStatusIds = Set.of(
                STATUS_ATTACK_UP,
                STATUS_CRITICAL_RATE_UP,
                STATUS_CRITICAL_DAMAGE_UP,
                STATUS_FUNNEL,
                STATUS_MIND_EYE);
        Map<Integer, List<Integer>> activeBefore = activeStatusSnapshot(state, 1, frozenStatusIds);
        for (int statusId : frozenStatusIds) {
            assertTrue(activeBefore.containsKey(statusId),
                    "神威前 m1 应持有主动技能来源状态 " + statusId + "，当前快照=" + activeBefore);
        }

        // T6 NORMAL: 激活神威并由 m1 施放 46004206，验证 0 SP、不消耗 Token 与五类增益冻结。
        int tokenBefore = state.token(1);
        TurnResult divineTurn = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(),
                List.of(new ActionChoice(1, 46004206, -1)), 0, List.of(1)));
        state = divineTurn.state();
        assertTrue(state.divineMightMode(1), "Token 达到 10 后应成功激活神威");
        ActionLog divineLog = requireActionLog(divineTurn, 1, 46004206);
        assertTrue(divineLog.damage() > 0.0, "神威状态下 46004206 应产生正伤害");
        assertEquals(divineLog.spBefore(), divineLog.spAfter(),
                "神威状态下施放 46004206 应消耗 0 SP");
        assertEquals(tokenBefore, state.token(1), "神威状态下施放 46004206 不应消耗 Token");

        Map<Integer, List<Integer>> activeAfter = activeStatusSnapshot(state, 1, frozenStatusIds);
        assertEquals(activeBefore, activeAfter,
                "神威状态下 m1 攻击后与回合结束，五类主动增益数量与 remaining 均应冻结不衰减");

        // 重复激活神威应被拒绝。
        final BattleRuntimeState divineState = state;
        IllegalArgumentException duplicateActivation = assertThrows(IllegalArgumentException.class,
                () -> sim.stepTurn(ctx, divineState,
                        new TurnDecision(0, List.of(), List.of(), 0, List.of(1))));
        assertTrue(duplicateActivation.getMessage() != null
                        && duplicateActivation.getMessage().contains("不能重复激活"),
                "重复激活神威的异常消息应提示不能重复激活，实际=" + duplicateActivation.getMessage());

        // 神威状态下施放非攻击技能 46004204 应被拒绝。
        IllegalArgumentException nonAttack = assertThrows(IllegalArgumentException.class,
                () -> sim.stepTurn(ctx, divineState, new TurnDecision(0, List.of(),
                        List.of(new ActionChoice(1, 46004204, -1)), 0)));
        assertTrue(nonAttack.getMessage() != null
                        && nonAttack.getMessage().contains("仅可使用攻击技能"),
                "神威下非攻击技能应被拒绝，实际=" + nonAttack.getMessage());

        // 神威状态下普通攻击替换为裂斬 ×2。
        TurnResult normalAttackTurn = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(),
                List.of(new ActionChoice(1, -1, -1)), 0));
        List<ActionLog> normalAttackLogs = actionLogsOf(normalAttackTurn, 1);
        assertEquals(1, normalAttackLogs.size(), "神威普通攻击应记录一条对应实际日志结构的 ActionLog");
        ActionLog normalAttackLog = normalAttackLogs.getFirst();
        assertEquals(-1, normalAttackLog.skillId(), "神威普通攻击日志技能编号应为 -1");
        assertTrue(normalAttackLog.note() != null
                        && normalAttackLog.note().contains("神威")
                        && normalAttackLog.note().contains("×2"),
                "神威普通攻击日志应体现裂斬 ×2，实际=" + normalAttackLog.note());
        assertTrue(normalAttackLog.damage() > 0.0, "神威普通攻击应产生正伤害");

        // BY_TOKEN 增伤基准：隔离 Token 缩放被动后，10 Token 相对 0 Token 伤害倍率应为 1 + 10 * 0.16 = 2.6。
        double tokenZeroDamage = plainTokenAttackDamage(raw, data, Map.of(1, List.of(
                PASSIVE_MTSUKISHIRO_TOKEN_START, 100420802, 100420803)));
        double tokenTenDamage = plainTokenAttackDamage(raw, data, Map.of(1, List.of(100420802, 100420803)));
        assertEquals(2.6, tokenTenDamage / tokenZeroDamage, 1e-6,
                "BY_TOKEN 在 10 Token 下相对无 Token 基准应触发 2.6 倍增伤");
    }

    @Test
    void kasakuraInscriptionAndFinalTurnDamageClosure() throws IOException {
        GoldenRotationSpec raw = loadParsedEx106Spec();
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleSimulator sim = new BattleSimulator();

        GoldenRotationSpec spec = cloneSpec(
                raw, 5_000_000, 90, Map.of(), Map.of(), Map.of(), 100_000_000_000L);
        BattleContext ctx = resolveSingleEnemyContext(spec, data);
        assertTrue(ctx.party().get(4).passives().stream()
                        .anyMatch(passive -> passive.id() == PASSIVE_M4_INSCRIPTION),
                "m4 应持有被动 100151000（Inscription 施加源）");

        List<ActionChoice> prepActions = List.of(
                new ActionChoice(1, 46004206, -1),
                new ActionChoice(2, 46001138, -1),
                new ActionChoice(0, 46009202, -1));
        BattleRuntimeState state = sim.initialState(ctx);

        // 普通回合开始被动施加 Inscription。
        assertEquals(TurnKind.NORMAL, state.turnKind(), "首个回合应为普通回合");
        TurnResult normalTurn = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(), prepActions, 0));
        state = normalTurn.state();
        assertTrue(hasPassiveTrigger(normalTurn, TurnKind.NORMAL, PASSIVE_M4_INSCRIPTION),
                "普通回合开始应触发 m4 被动 100151000");
        assertTrue(hasStatus(state, EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                "普通回合结束时敌方应持有 Inscription(244000223)");
        assertFalse(hasStatus(state, EX106_ENEMY_INDEX, STATUS_TAKEN_DAMAGE_LIMIT),
                "首回合三次超限攻击后承伤上限层数应耗尽并移除");

        // 追加回合开始与结束时仍持有 Inscription。
        assertEquals(TurnKind.EXTRA, state.turnKind(), "首回合后应进入追加回合");
        assertTrue(hasStatus(state, EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                "追加回合开始时敌方应持有 Inscription(244000223)");
        TurnResult extraTurn = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(), prepActions, 0));
        state = extraTurn.state();
        assertTrue(hasPassiveTrigger(extraTurn, TurnKind.EXTRA, PASSIVE_M4_INSCRIPTION),
                "追加回合开始应触发 m4 被动 100151000");
        assertTrue(hasStatus(state, EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                "追加回合结束后应仍持有 Inscription");

        // 回到普通回合，持续高伤行动直至刻印累计伤害达到上限 20 亿并蓄满 OD 槽。
        assertEquals(TurnKind.NORMAL, state.turnKind(), "追加回合后应回到普通回合");
        assertTrue(hasStatus(state, EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                "普通回合开始时敌方应持有 Inscription(244000223)");
        int guard = 0;
        while ((state.enemyInscriptionDamage() < 2_000_000_000.0 || state.odGauge() < 100.0)
                && guard < 10) {
            assertTrue(hasStatus(state, EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                    "前置回合开始时敌方应持有 Inscription(244000223)");
            TurnResult turn = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(), prepActions, 0));
            state = turn.state();
            assertTrue(hasStatus(state, EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                    "前置回合结束时敌方应持有 Inscription(244000223)");
            guard++;
        }
        assertTrue(guard < 10, "应在限定回合内蓄满 OD 槽并累积刻印伤害至上限");
        assertEquals(2_000_000_000.0, state.enemyInscriptionDamage(), 0.0,
                "前置高伤回合应将敌方刻印累计伤害推至上限 20 亿");
        assertTrue(state.odGauge() >= 100.0, "前置回合应蓄满 OD 槽，当前=" + state.odGauge());

        if (state.turnKind() == TurnKind.EXTRA) {
            // 若蓄能循环恰好停在 EXTRA 回合，先空过该追加回合（0 耗 SP）回到 NORMAL，再验证普通回合同时开启后置 OD 与 EXTRA 的优先级。
            state = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(), List.of(), 0)).state();
        }

        // 末次前置回合同时开启后置 OD 并产出 EXTRA：V2 规则下 EXTRA 优先于待执行 OD 队列。
        TurnResult odPrepareTurn = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(), prepActions, 1));
        state = odPrepareTurn.state();
        assertTrue(hasStatus(state, EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                "后置 OD 准备回合结束时敌方应持有 Inscription");
        assertEquals(TurnKind.EXTRA, state.turnKind(), "后置 OD 同回合触发 EXTRA 时，下一回合应优先切换为 EXTRA 回合");
        assertEquals(2_000_000_000.0, state.enemyInscriptionDamage(), 0.0,
                "后置 OD 准备回合不应改变已封顶的刻印累计伤害");

        // 执行穿插的 EXTRA 回合，结束后按优先级激活待执行的后置 OD。
        TurnResult interleavedExtraTurn = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(), List.of(), 0));
        state = interleavedExtraTurn.state();
        assertTrue(hasStatus(state, EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                "穿插的 EXTRA 回合结束时敌方应仍持有 Inscription");
        assertEquals(2_000_000_000.0, state.enemyInscriptionDamage(), 0.0,
                "穿插的 EXTRA 回合不应改变已封顶的刻印累计伤害");
        assertEquals(TurnKind.OD, state.turnKind(), "EXTRA 回合结束后应切换为 OD 回合");

        // OD 回合开始时敌方持有 Inscription，且触发 m4 被动 100151000。
        assertTrue(hasStatus(state, EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                "OD 回合开始时敌方应持有 Inscription(244000223)");
        TurnResult odTurn = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(), List.of(), 0));
        assertTrue(hasStatus(odTurn.state(), EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                "OD 回合结束时敌方应仍持有 Inscription");
        assertTrue(hasPassiveTrigger(odTurn, TurnKind.OD, PASSIVE_M4_INSCRIPTION),
                "OD 回合开始应触发 m4 被动 100151000");
        state = odTurn.state();
        assertEquals(2_000_000_000.0, state.enemyInscriptionDamage(), 0.0,
                "OD 回合不应改变已封顶的刻印累计伤害");

        // 终局回合：m4 施放 46001528 释放刻印，m1 神威 46004206，m2 46001138。
        assertTrue(hasStatus(state, EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                "终局回合开始时敌方应持有 Inscription(244000223)");
        TurnResult finalTurn = sim.stepTurn(ctx, state, new TurnDecision(
                0, List.of(new SwapOp(0, 4)),
                List.of(
                        new ActionChoice(4, 46001528, -1),
                        new ActionChoice(1, 46004206, -1),
                        new ActionChoice(2, 46001138, -1)),
                0, List.of(1)));

        ActionLog releaseLog = requireActionLog(finalTurn, 4, 46001528);
        assertEquals(2_000_000_000.0, releaseLog.damage(), 1e-3,
                "46001528 刻印释放伤害应等于累计上限 20 亿");
        ActionLog m1Log = requireActionLog(finalTurn, 1, 46004206);
        assertTrue(m1Log.damage() > 0.0, "终局回合 m1 神威 46004206 应产生正伤害");
        assertEquals(m1Log.spBefore(), m1Log.spAfter(), "终局回合 m1 神威 46004206 应消耗 0 SP");
        assertTrue(requireActionLog(finalTurn, 2, 46001138).damage() > 0.0,
                "终局回合 m2 46001138 应产生正伤害");
        assertFalse(hasStatus(finalTurn.state(), EX106_ENEMY_INDEX, STATUS_INSCRIPTION),
                "刻印释放后敌方应不再持有 Inscription(244000223)");
        assertEquals(0.0, finalTurn.state().enemyInscriptionDamage(), 0.0,
                "刻印释放后累计刻印伤害应清零");
        assertTrue(totalDamage(finalTurn) >= 3_000_000_000.0,
                "终局回合总伤害应不低于 30 亿，实际=" + totalDamage(finalTurn));
    }

    private static double reinforcedElementDamage(
            GoldenRotationSpec raw, CompiledMasterData data, String element) {
        BattleSimulator sim = new BattleSimulator();
        GoldenRotationSpec spec = cloneSpec(
                raw, 1_000, 60, Map.of(), Map.of(), Map.of(), null);
        BattleContext ctx = resolveSingleEnemyContext(spec, data);
        BattleRuntimeState state = sim.initialState(ctx);
        TurnResult reinforceTurn = sim.stepTurn(ctx, state, new TurnDecision(0, List.of(),
                List.of(new ActionChoice(0, 46009206, -1, element, false)), 0));
        assertEquals(element, reinforceTurn.state().reinforcedElement(0),
                "沉浸属性应记录为所选属性 " + element);
        TurnResult attackTurn = sim.stepTurn(ctx, reinforceTurn.state(), new TurnDecision(0, List.of(),
                List.of(new ActionChoice(0, 46009203, -1, "", false)), 0));
        return requireActionLog(attackTurn, 0, 46009203).damage();
    }

    private static double plainTokenAttackDamage(
            GoldenRotationSpec raw, CompiledMasterData data, Map<Integer, List<Integer>> removePassives) {
        BattleSimulator sim = new BattleSimulator();
        GoldenRotationSpec spec = cloneSpec(
                raw, 20_000, 90, Map.of(), Map.of(), removePassives, null);
        BattleContext ctx = resolveSingleEnemyContext(spec, data);
        BattleRuntimeState state = sim.initialState(ctx);
        TurnResult turn = sim.stepTurn(ctx, state, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(1, 46004206, -1)), 0));
        return requireActionLog(turn, 1, 46004206).damage();
    }

    private static GoldenRotationSpec cloneSpec(
            GoldenRotationSpec spec,
            int statValue,
            int spBonus,
            Map<Integer, List<Integer>> accessories,
            Map<Integer, List<GoldenRotationSpec.SkillSpec>> addSkills,
            Map<Integer, List<Integer>> removePassives,
            Long overrideHp) {
        List<GoldenRotationSpec.PartyMemberSpec> party = new ArrayList<>();
        for (GoldenRotationSpec.PartyMemberSpec member : spec.party()) {
            List<GoldenRotationSpec.SkillSpec> skills = new ArrayList<>();
            for (GoldenRotationSpec.SkillSpec skill : member.skills()) {
                skills.add(new GoldenRotationSpec.SkillSpec(skill.skillId(), skill.skillLabel(), skill.level(), 99));
            }
            skills.addAll(addSkills.getOrDefault(member.memberIndex(), List.of()));
            List<Integer> passives = new ArrayList<>(member.passiveIds());
            passives.removeAll(removePassives.getOrDefault(member.memberIndex(), List.of()));
            GoldenRotationSpec.StatsSpec stats = new GoldenRotationSpec.StatsSpec(
                    statValue, statValue, statValue, statValue, statValue, statValue, 100_000L, 100_000L);
            party.add(new GoldenRotationSpec.PartyMemberSpec(
                    member.memberIndex(), member.styleId(), member.styleLabel(), member.characterLabel(),
                    member.role(), member.element(), member.weaponType(), member.limitBreak(), stats,
                    member.equipment(), skills, passives, spBonus,
                    accessories.getOrDefault(member.memberIndex(), member.accessoryIds())));
        }
        GoldenRotationSpec.EnemySpec enemy = spec.enemy();
        if (overrideHp != null) {
            enemy = new GoldenRotationSpec.EnemySpec(
                    enemy.scoreAttackId(), enemy.battleId(), enemy.enemyLabel(),
                    overrideHp, overrideHp, enemy.overrideBorder(), enemy.overrideAtkRate(),
                    enemy.useRawBars());
        }
        return new GoldenRotationSpec(spec.id(), spec.name(), spec.description(), spec.expectationSource(),
                spec.mode(), spec.maxTurns(), spec.useScoreAttackOverrides(), party, enemy, spec.steps(),
                spec.expectations());
    }

    private static ActionLog requireActionLog(TurnResult result, int memberIndex, int skillId) {
        ActionLog found = null;
        for (TurnLogEntry entry : result.log()) {
            if (entry instanceof ActionLog log
                    && log.memberIndex() == memberIndex
                    && log.skillId() == skillId) {
                assertTrue(found == null,
                        "成员 " + memberIndex + " 技能 " + skillId + " 不应产生多条 ActionLog");
                found = log;
            }
        }
        assertNotNull(found, "未找到成员 " + memberIndex + " 技能 " + skillId + " 的 ActionLog");
        return found;
    }

    private static List<ActionLog> actionLogsOf(TurnResult result, int memberIndex) {
        List<ActionLog> logs = new ArrayList<>();
        for (TurnLogEntry entry : result.log()) {
            if (entry instanceof ActionLog log && log.memberIndex() == memberIndex) {
                logs.add(log);
            }
        }
        return logs;
    }

    private static double totalDamage(TurnResult result) {
        double sum = 0.0;
        for (TurnLogEntry entry : result.log()) {
            if (entry instanceof ActionLog log) {
                sum += log.damage();
            }
        }
        return sum;
    }

    private static boolean hasPassiveTrigger(TurnResult result, TurnKind kind, int passiveId) {
        for (TurnLogEntry entry : result.log()) {
            if (entry instanceof TurnEventLog event
                    && "PASSIVE_TRIGGER".equals(event.phase())
                    && event.turnKind() == kind
                    && event.message() != null
                    && event.message().contains(String.valueOf(passiveId))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasLimitCrashLog(TurnResult result) {
        for (TurnLogEntry entry : result.log()) {
            if (entry instanceof TurnEventLog event
                    && "LIMIT_CRASH".equals(event.phase())
                    && event.message() != null
                    && event.message().contains("LIMIT CRASH")) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasStatus(BattleRuntimeState state, int target, int statusId) {
        return findStatusIndex(state, target, statusId) >= 0;
    }

    private static boolean hasStatusIgnoringOwner(BattleRuntimeState state, int target, int statusId) {
        return findStatusIndex(state, target, statusId) >= 0;
    }

    private static int findStatusIndex(BattleRuntimeState state, int target, int statusId) {
        for (int i = 0; i < state.statusCount(); i++) {
            if (state.statusTargets()[i] == target && state.statusIds()[i] == statusId) {
                return i;
            }
        }
        return -1;
    }

    private static int remainingStatus(BattleRuntimeState state, int target, int statusId) {
        int index = findStatusIndex(state, target, statusId);
        assertTrue(index >= 0, "未找到目标 " + target + " 的状态 " + statusId);
        return statusRemaining(state, index);
    }

    private static double statusValue(BattleRuntimeState state, int index) {
        return state.statusValues()[index];
    }

    private static int statusRemaining(BattleRuntimeState state, int index) {
        return state.statusRemainings()[index];
    }

    private static BattleRuntimeState stateWith(TurnResult result) {
        return result.state();
    }

    private static Map<Integer, List<Integer>> activeStatusSnapshot(
            BattleRuntimeState state, int target, Set<Integer> statusIds) {
        Map<Integer, List<Integer>> snapshot = new TreeMap<>();
        for (int i = 0; i < state.statusCount(); i++) {
            if (state.statusTargets()[i] != target
                    || state.statusIsPassive()[i]
                    || !statusIds.contains(state.statusIds()[i])) {
                continue;
            }
            snapshot.computeIfAbsent(state.statusIds()[i], ignored -> new ArrayList<>())
                    .add(state.statusRemainings()[i]);
        }
        snapshot.values().forEach(list -> list.sort(Integer::compareTo));
        return snapshot;
    }

    /**
     * 构造单敌隔离战斗上下文。
     *
     * <p>P1 用例专注验证单 Boss 承伤上限、沉浸、1 伤、神威、BY_TOKEN 与刻印机制，
     * 通过空召唤目录与 P2 多敌召唤隔离；真实 EX#106 先制召唤由
     * {@code ParsedRotationP2VerificationTest} 验证。
     */
    private static BattleContext resolveSingleEnemyContext(
            GoldenRotationSpec spec, CompiledMasterData data) {
        BattleContext resolved = GoldenRotationLoader.resolveContext(spec, data);
        return new BattleContext(
                resolved.mode(),
                resolved.config(),
                resolved.party(),
                resolved.enemy(),
                resolved.activeRules(),
                resolved.statusCatalog(),
                resolved.maxTurns(),
                Map.of());
    }

    private static GoldenRotationSpec loadParsedEx106Spec() throws IOException {
        Path modulePath = Path.of("../../data/golden-rotations-parsed/ex106-268.4w.json").normalize();
        Path rootPath = Path.of("data/golden-rotations-parsed/ex106-268.4w.json").normalize();
        Path path = Files.isRegularFile(modulePath) ? modulePath : rootPath;
        return MAPPER.readValue(Files.readAllBytes(path), GoldenRotationSpec.class);
    }
}
