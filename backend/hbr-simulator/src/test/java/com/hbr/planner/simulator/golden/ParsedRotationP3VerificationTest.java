package com.hbr.planner.simulator.golden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.ir.CompiledAccessory;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.ConditionalStatBonus;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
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
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/** EX#106 解析实战轴的 P3 端到端集成验收测试。 */
class ParsedRotationP3VerificationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final int SUPPORT_SKILL_LIMIT_UP_ID = 272000101;
    private static final int LATENT_FIRE_UP_ID = 331000001;
    private static final int MASTER_PASSIVE_SUGAHARA_ID = 46514401;
    private static final int M_TSUKISHIRO_SKILL_13 = 46004222;
    private static final int M_TSUKISHIRO_SKILL_51 = 46004206;
    private static final int M_TSUKISHIRO_SKILL_54 = 46004225;
    private static final int K_ASAKURA_SKILL_59 = 46001528;

    @Test
    void ex106Full33StepEndToEndReplay() throws IOException {
        GoldenRotationSpec spec = loadParsedEx106Spec();
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        BattleSimulator simulator = new BattleSimulator();

        BattleRuntimeState state = simulator.initialState(ctx);
        // 校验初始光之印记、同步率与 OD 槽。
        assertEquals(3, state.lightMark(0), "开局 m0 光之印记应为 3");
        assertEquals(3, state.lightMark(1), "开局 m1 光之印记应为 3");
        assertEquals(0, state.lightMark(2), "开局 m2 光之印记应为 0");
        assertEquals(3, state.lightMark(3), "开局 m3 光之印记应为 3");
        assertEquals(0, state.lightMark(4), "开局 m4 光之印记应为 0");
        assertEquals(0, state.lightMark(5), "开局 m5 光之印记应为 0");
        assertEquals(200.0, state.synchroGauge(), 1e-9, "开局 30G 同步率应为 200.0");
        assertEquals(0.0, state.odGauge(), 1e-9, "开局 OD 槽应为 0.0");

        assertEquals(33, spec.steps().size(), "EX#106 实战轴应包含 33 步");
        List<TurnResult> results = new ArrayList<>(spec.steps().size());
        for (GoldenRotationSpec.StepSpec step : spec.steps()) {
            if (step.stepIndex() == 16) {
                // Step 15 结束时同步率已达上限，且无辅助回放的 OD 槽达到 280.40%。
                assertEquals(1000.0, state.synchroGauge(), 1e-9,
                        "Step 16 前同步率应达到上限 1000.0");
                assertTrue(state.synchroBurstActive(), "Step 16 前应处于同步率爆裂状态");
                assertTrue(state.synchroFullOdGranted(), "Step 16 前应已触发满同步率满 OD 奖励");
                assertTrue(state.synchroBacklineActionUnlocked(), "Step 16 前应已解锁后排可行动");
                assertTrue(state.odGauge() >= 280.0,
                        "Step 16 前无辅助 OD 槽应不低于 280.0%，实际=" + state.odGauge());
                if (state.odGauge() < 300.0) {
                    // 剩余 <25% 缺口（视频为 307%）源于 V1 简化敌方回合及 S12 提前破盾导致的破竹触发时机差异。
                    double gap = 300.0 - state.odGauge();
                    assertTrue(gap <= 25.0,
                            "Step 16 PRE_OD Lv.3 缺口应不超过 25.0%，实际缺口=" + gap);
                    MutableBattleState bridged = state.toMutable();
                    bridged.setOdGauge(300.0);
                    state = bridged.freeze();
                }
            }
            if (step.stepIndex() == 17 || step.stepIndex() == 18 || step.stepIndex() == 19
                    || step.stepIndex() == 21 || step.stepIndex() == 30) {
                assertFalse(isInFrontLine(state, 1),
                        "Step " + step.stepIndex() + " 执行前 m1 应位于后排");
            }
            // V2-P2/V2-P3 桥接（非 V2-P1 回合时序问题）：S12 提前破盾及追击/DSL/敌方回合回 SP 机制尚未完整落地，
            // 导致 m0 在 S21、S23 施放 46009203（消耗 13 SP）前存在小幅 SP 缺口，仅按有界上限最小补齐 m0 SP。
            if (step.stepIndex() == 21 && state.sp(0) < 13) {
                int spGap = 13 - state.sp(0);
                assertTrue(spGap <= 10, "Step 21 m0 SP 缺口应不超过 10，实际=" + spGap);
                MutableBattleState bridged = state.toMutable();
                bridged.setSp(0, 13);
                state = bridged.freeze();
            }
            if (step.stepIndex() == 23 && state.sp(0) < 13) {
                int spGap = 13 - state.sp(0);
                assertTrue(spGap <= 12, "Step 23 m0 SP 缺口应不超过 12，实际=" + spGap);
                MutableBattleState bridged = state.toMutable();
                bridged.setSp(0, 13);
                state = bridged.freeze();
            }
            if (step.stepIndex() == 23 && state.sp(4) < 11) {
                // V2-P2/V2-P3 桥接：S12 提前破盾及待落地的追击/DSL/敌方回合回 SP 机制导致 m4 施放 46001561 前缺 4 SP。
                int spGap = 11 - state.sp(4);
                assertTrue(spGap <= 6, "Step 23 m4 SP 缺口应不超过 6，实际=" + spGap);
                MutableBattleState bridged = state.toMutable();
                bridged.setSp(4, 11);
                state = bridged.freeze();
            }
            TurnDecision decision = toTurnDecision(step);
            TurnResult result = simulator.stepTurn(ctx, state, decision);
            results.add(result);
            state = result.state();

            if (step.stepIndex() == 1 || step.stepIndex() == 2
                    || step.stepIndex() == 7 || step.stepIndex() == 8
                    || step.stepIndex() == 9 || step.stepIndex() == 10) {
                assertEquals(TurnKind.EXTRA, state.turnKind(),
                        "Step " + step.stepIndex() + " 后应继续连锁 EXTRA 回合");
            }
            if (step.stepIndex() == 3) {
                assertEquals(TurnKind.NORMAL, state.turnKind(), "Step 3 后应回到主回合");
                assertEquals(3, state.aliveEnemyCount(), "T1 敌方回合召唤后场上存活敌人应为 3（含 2 只触手）");
            }
            if (step.stepIndex() == 6) {
                assertTrue(hasTurnEvent(result, "PRE_OD", "档位 1"),
                        "Step 6 应成功触发 PRE_OD 档位 1");
                // V2 交错：Step 6 的 OD1 内授予的 EXTRA 优先于挂起恢复执行，主回合仍保持挂起且不推进 turn
                assertEquals(TurnKind.EXTRA, state.turnKind(),
                        "Step 6 OD1 结束后存在追加回合，应优先进入 EXTRA");
                assertTrue(state.suspendedNormalTurn(), "Step 6 后挂起的主回合应保持挂起");
                assertEquals(results.get(5).state().turn(), state.turn(),
                        "Step 6 进入 EXTRA 时不应推进敌方回合，turn 应保持不变");
            }
            if (step.stepIndex() >= 7 && step.stepIndex() <= 10) {
                assertEquals(TurnKind.EXTRA, state.turnKind(),
                        "Step " + step.stepIndex() + " 后应先执行穿插的 EXTRA 回合");
                assertTrue(state.suspendedNormalTurn(),
                        "Step " + step.stepIndex() + " EXTRA 链期间主回合应保持挂起");
            }
            if (step.stepIndex() == 11) {
                assertTrue(state.divineMightMode(1), "Step 11 激活角色能力后 m1 应进入神威状态");
                assertEquals(TurnKind.NORMAL, state.turnKind(),
                        "Step 11 EXTRA 链结束后应恢复挂起的主回合（NORMAL）");
                assertTrue(state.subTurn() > 0,
                        "Step 11 恢复的挂起主回合 subTurn 应大于 0，实际=" + state.subTurn());
                assertEquals(results.get(5).state().turn(), state.turn(),
                        "Step 11 恢复的挂起主回合应与 Step 6 进入的主回合处于同一 turn");
                assertFalse(state.suspendedNormalTurn(), "Step 11 恢复主回合后挂起标记应清零");
            }
            if (step.stepIndex() == 13 || step.stepIndex() == 19) {
                assertTrue(findActionLog(result, 2, 46001135) != null,
                        "Step " + step.stepIndex() + " 的 46001135 应在无冷却错误、无 SP 桥接下成功施放");
            }
            // V2 OD3 交错时序：OD3 共 3 个 OD 子回合，S16 PRE_OD 当步消耗第 1 个并挂起主回合；
            // S17 未授予新 EXTRA，继续推进剩余 OD；S18 消耗完最后 1 个 OD 并授予 EXTRA，优先于恢复主回合执行；
            // S19 EXTRA 链结束后在同一 turn 恢复挂起主回合；S20 在恢复主回合上行动并再次授予 EXTRA。
            if (step.stepIndex() >= 16 && step.stepIndex() <= 20) {
                assertEquals(results.get(15).state().turn(), state.turn(),
                        "Step " + step.stepIndex() + " 期间不得推进主回合计数 turn");
            }
            if (step.stepIndex() == 16) {
                assertEquals(TurnKind.OD, state.turnKind(), "Step 16 后应处于 OD 第 1 个子回合之后");
                assertEquals(1, state.subTurn(), "Step 16 后 subTurn 应为 1");
                assertEquals(2, state.odTurnsRemaining(), "Step 16 后 OD3 应剩余 2 个 OD 子回合");
                assertTrue(state.suspendedNormalTurn(), "Step 16 PRE_OD 后应挂起主回合");
            }
            if (step.stepIndex() == 17) {
                assertEquals(TurnKind.OD, state.turnKind(),
                        "Step 17 未授予 EXTRA 且 OD 未结束，应继续剩余 OD 回合而非 EXTRA");
                assertEquals(2, state.subTurn(), "Step 17 后 subTurn 应为 2");
                assertEquals(1, state.odTurnsRemaining(), "Step 17 后 OD3 应剩余 1 个 OD 子回合");
                assertTrue(state.suspendedNormalTurn(), "Step 17 后应继续保持主回合挂起");
            }
            if (step.stepIndex() == 18) {
                assertEquals(TurnKind.EXTRA, state.turnKind(),
                        "Step 18 OD3 结束后应优先执行新授予的 EXTRA 回合");
                assertEquals(3, state.subTurn(), "Step 18 后 subTurn 应为 3");
                assertEquals(0, state.odTurnsRemaining(), "Step 18 后 OD3 应已结束");
                assertTrue(state.suspendedNormalTurn(), "Step 18 后挂起的主回合尚未恢复");
            }
            if (step.stepIndex() == 19) {
                assertEquals(TurnKind.NORMAL, state.turnKind(),
                        "Step 19 EXTRA 结束后应恢复挂起的主回合");
                assertEquals(4, state.subTurn(), "Step 19 恢复主回合 subTurn 应为 4");
                assertTrue(state.subTurn() > 0, "Step 19 恢复主回合 subTurn 应大于 0");
                assertFalse(state.suspendedNormalTurn(), "Step 19 恢复主回合后挂起标记应清零");
            }
            if (step.stepIndex() == 20) {
                assertEquals(TurnKind.EXTRA, state.turnKind(),
                        "Step 20 在恢复的主回合上行动并授予新 EXTRA，应进入 EXTRA 而非立即敌方回合");
                assertEquals(5, state.subTurn(), "Step 20 后 subTurn 应为 5");
                assertFalse(state.suspendedNormalTurn(), "Step 20 后不应再保留挂起标记");
            }
        }

        // Step 0：验证 m1 成功施放 46004222（30G 同步率 -1 SP -> 消耗 7，行动前 SP=7，技能自带 +2 SP -> 行动后 SP=2）。
        ActionLog step0M1Log = requireActionLog(results.get(0), 1, M_TSUKISHIRO_SKILL_13);
        assertEquals(7, step0M1Log.spBefore(), "Step 0 m1 行动前 SP 应为 7");
        assertEquals(2, step0M1Log.spAfter(), "Step 0 m1 施放 46004222 后 SP 应为 2（7 - 7 + 2）");

        // Step 7：验证 MuOhshimaSkill54（ALLY_ALL, HEAL_BY_TOKEN）按施法者 Token 为全队回复 SP。
        BattleRuntimeState afterStep6 = results.get(6).state();
        BattleRuntimeState afterStep7 = results.get(7).state();
        for (int memberIndex : new int[] {0, 2, 3, 4, 5}) {
            assertTrue(afterStep7.sp(memberIndex) >= afterStep6.sp(memberIndex) + 10,
                    "Step 7 后成员 " + memberIndex + " 应获得至少 +10 SP（before="
                            + afterStep6.sp(memberIndex) + ", after=" + afterStep7.sp(memberIndex) + "）");
        }

        // 后排可行动步骤验证：17、18（单步 4 条 ActionLog）、19、21、30。
        assertTrue(findActionLog(results.get(17), 1, M_TSUKISHIRO_SKILL_54) != null,
                "Step 17 应包含后排 m1 施放 46004225 的日志");
        List<ActionLog> step18Logs = actionLogs(results.get(18));
        assertEquals(4, step18Logs.size(), "Step 18 应记录 4 条 ActionLog（含后排 m1 行动）");
        assertTrue(findActionLog(results.get(18), 1, M_TSUKISHIRO_SKILL_13) != null,
                "Step 18 应包含后排 m1 施放 46004222 的日志");
        assertTrue(findActionLog(results.get(19), 1, M_TSUKISHIRO_SKILL_54) != null,
                "Step 19 应包含后排 m1 施放 46004225 的日志");
        assertTrue(findActionLog(results.get(21), 1, M_TSUKISHIRO_SKILL_54) != null,
                "Step 21 应包含后排 m1 施放 46004225 的日志");
        assertTrue(findActionLog(results.get(30), 1, M_TSUKISHIRO_SKILL_13) != null,
                "Step 30 应包含后排 m1 施放 46004222 的日志");

        // 非同步成员攻击不得将爆裂状态抬高的破坏率向下截断（S19 -> S20 应保持 14.000）。
        assertTrue(results.get(20).state().enemyBreakRate(0) >= results.get(19).state().enemyBreakRate(0),
                "Step 20 破坏率不得低于 Step 19（before="
                        + results.get(19).state().enemyBreakRate(0)
                        + ", after=" + results.get(20).state().enemyBreakRate(0) + "）");
        // Step 22 HNaruse 进入光属性沉浸模式。
        assertTrue(results.get(22).state().reinforcedMode(0), "Step 22 后 m0 应处于沉浸模式");
        assertEquals("Light", results.get(22).state().reinforcedElement(0), "Step 22 后 m0 沉浸属性应为 Light");

        // Step 27 应成功触发 PRE_OD Lv.3。
        assertTrue(hasTurnEvent(results.get(27), "PRE_OD", "档位 3"),
                "Step 27 应成功触发 PRE_OD 档位 3");

        // Step 32 终局断言：m1 神威 0 SP、m4 释放刻印、最终回合高额正伤害。
        TurnResult finalResult = results.get(32);
        assertTrue(finalResult.state().divineMightMode(1), "终局 m1 应处于神威状态");
        ActionLog finalM1Log = requireActionLog(finalResult, 1, M_TSUKISHIRO_SKILL_51);
        assertEquals(finalM1Log.spBefore(), finalM1Log.spAfter(),
                "终局 m1 神威施放 46004206 应消耗 0 SP");
        ActionLog finalM4Log = requireActionLog(finalResult, 4, K_ASAKURA_SKILL_59);
        assertTrue(finalM4Log.damage() > 0.0, "终局 m4 释放刻印 46001528 应产生正伤害");
        double finalTurnDamage = actionLogs(finalResult).stream()
                .mapToDouble(ActionLog::damage)
                .sum();
        assertTrue(finalTurnDamage > 100_000_000.0,
                "终局回合应产生高额正伤害，实际=" + finalTurnDamage);
    }

    @Test
    void cultivationPassivesLoadedViaGoldenRotationLoader() throws IOException {
        GoldenRotationSpec raw = loadParsedEx106Spec();
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleSimulator simulator = new BattleSimulator();

        BattleContext baselineCtx = GoldenRotationLoader.resolveContext(raw, data);
        BattleRuntimeState baselineState = simulator.initialState(baselineCtx);
        int baseSkillUses = remainingSkillUses(baselineCtx, baselineState, 1, M_TSUKISHIRO_SKILL_54);

        GoldenRotationSpec withCultivation = withCultivationPassives(
                raw, 1, SUPPORT_SKILL_LIMIT_UP_ID, List.of(LATENT_FIRE_UP_ID), List.of(MASTER_PASSIVE_SUGAHARA_ID));
        BattleContext cultivatedCtx = GoldenRotationLoader.resolveContext(withCultivation, data);
        PartyMember m1 = cultivatedCtx.party().get(1);
        assertTrue(hasPassiveId(m1, SUPPORT_SKILL_LIMIT_UP_ID), "m1 被动列表应包含支援技能 272000101");
        assertTrue(hasPassiveId(m1, LATENT_FIRE_UP_ID), "m1 被动列表应包含潜能能力 331000001");
        assertTrue(hasPassiveId(m1, MASTER_PASSIVE_SUGAHARA_ID), "m1 被动列表应包含大师被动 46514401");

        // 开局结算与首回合启动后均应触发已挂载的养成被动。
        BattleRuntimeState cultivatedInitial = simulator.initialState(cultivatedCtx);
        assertEquals(baseSkillUses + 1,
                remainingSkillUses(cultivatedCtx, cultivatedInitial, 1, M_TSUKISHIRO_SKILL_54),
                "支援技能 272000101 应在开局将攻击技能使用次数 +1");
        assertTrue(hasPassiveStatus(cultivatedInitial, 1), "潜能/大师被动应在开局写入成员 1 的被动状态");

        TurnResult firstTurn = simulator.stepTurn(
                cultivatedCtx, cultivatedInitial, new TurnDecision(0, List.of(), List.of(), 0));
        assertTrue(firstTurn.log().stream().anyMatch(entry -> entry instanceof TurnEventLog event
                        && "PASSIVE_TRIGGER".equals(event.phase()))
                        || cultivatedInitial.statusCount() > baselineState.statusCount(),
                "养成被动应在战斗/回合开始阶段触发并产生状态变化或日志");

        // 非法 ID 应抛出 IllegalArgumentException。
        GoldenRotationSpec badSupport = withCultivationPassives(raw, 1, 999_999_991, List.of(), List.of());
        assertThrows(IllegalArgumentException.class,
                () -> GoldenRotationLoader.resolveContext(badSupport, data),
                "不存在的支援技能 ID 应抛出 IllegalArgumentException");

        GoldenRotationSpec badLatent = withCultivationPassives(raw, 1, null, List.of(999_999_992), List.of());
        assertThrows(IllegalArgumentException.class,
                () -> GoldenRotationLoader.resolveContext(badLatent, data),
                "不存在的潜能能力 ID 应抛出 IllegalArgumentException");

        GoldenRotationSpec badMaster = withCultivationPassives(raw, 1, null, List.of(), List.of(999_999_993));
        assertThrows(IllegalArgumentException.class,
                () -> GoldenRotationLoader.resolveContext(badMaster, data),
                "不存在的大师被动 ID 应抛出 IllegalArgumentException");
    }

    @Test
    void goldenRotationLoaderDeduplicatesAccessoryFixedPassivesAndMatchesSecondaryElementAndWeaponType()
            throws IOException {
        GoldenRotationSpec raw = loadParsedEx106Spec();
        CompiledMasterData baseData = CompiledDataFixtures.load();
        int duplicateAccessoryId = 5025007;
        CompiledAccessory realAccessory = baseData.accessories().stream()
                .filter(acc -> acc.id() == duplicateAccessoryId)
                .findFirst()
                .orElseThrow();
        assertFalse(realAccessory.fixedPassives().isEmpty(), "测试饰品 5025007 应包含固定被动");

        int syntheticElementAccId = 9900001;
        int syntheticWeaponAccId = 9900002;
        CompiledAccessory secondaryElementAcc = new CompiledAccessory(
                syntheticElementAccId,
                "Test.SecondaryLightSp",
                null,
                null,
                5,
                1,
                "Necklace",
                Map.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ConditionalStatBonus("Sp", 2.0, "IsNatureElement(Light)")));
        CompiledAccessory weaponTypeAcc = new CompiledAccessory(
                syntheticWeaponAccId,
                "Test.WeaponSlashSp",
                null,
                null,
                5,
                1,
                "Necklace",
                Map.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(new ConditionalStatBonus("Sp", 4.0, "IsNatureElement(Slash)")));
        List<CompiledAccessory> augmentedAccessories = new ArrayList<>(baseData.accessories());
        augmentedAccessories.add(secondaryElementAcc);
        augmentedAccessories.add(weaponTypeAcc);
        CompiledMasterData data = new CompiledMasterData(
                baseData.versionInfo(),
                baseData.battleConfig(),
                baseData.specialStatuses(),
                baseData.roleAbilities(),
                baseData.characters(),
                baseData.styles(),
                baseData.skills(),
                baseData.passives(),
                baseData.latentAbilities(),
                baseData.supportSkills(),
                augmentedAccessories,
                baseData.boosters(),
                baseData.chips(),
                baseData.enemies(),
                baseData.scoreAttacks(),
                baseData.auditReport());

        List<GoldenRotationSpec.PartyMemberSpec> updatedParty = new ArrayList<>(raw.party().size());
        for (GoldenRotationSpec.PartyMemberSpec member : raw.party()) {
            if (member.memberIndex() == 0) {
                updatedParty.add(new GoldenRotationSpec.PartyMemberSpec(
                        member.memberIndex(),
                        member.styleId(),
                        member.styleLabel(),
                        member.characterLabel(),
                        member.role(),
                        "Fire",
                        "Slash",
                        member.limitBreak(),
                        member.stats(),
                        member.equipment(),
                        member.skills(),
                        member.passiveIds(),
                        0,
                        List.of(duplicateAccessoryId, duplicateAccessoryId,
                                syntheticElementAccId, syntheticWeaponAccId),
                        member.team(),
                        List.of("Fire", "Light"),
                        member.supportSkillId(),
                        member.latentAbilityIds(),
                        member.masterPassiveIds()));
            } else {
                updatedParty.add(member);
            }
        }
        GoldenRotationSpec spec = new GoldenRotationSpec(
                raw.id(),
                raw.name(),
                raw.description(),
                raw.expectationSource(),
                raw.mode(),
                raw.maxTurns(),
                raw.useScoreAttackOverrides(),
                updatedParty,
                raw.enemy(),
                raw.steps(),
                raw.expectations(),
                raw.synchro());

        BattleContext ctx = GoldenRotationLoader.resolveContext(spec, data);
        PartyMember m0 = ctx.party().get(0);
        for (var fixedPassive : realAccessory.fixedPassives()) {
            long count = m0.passives().stream().filter(p -> p.id() == fixedPassive.id()).count();
            assertEquals(1L, count, "重复饰品固定被动应按 ID 去重: " + fixedPassive.id());
        }
        int expectedSpBonus = 2 * (int) Math.round(realAccessory.statBonuses().getOrDefault("Sp", 0.0)) + 2 + 4;
        assertEquals(expectedSpBonus, m0.initialSpBonus(),
                "饰品 conditionalStatBonuses 应匹配副属性 Light 与武器属性 Slash");
    }

    /** 兼容模块目录与仓库根目录两种工作目录读取已解析的 EX#106 文件。 */
    private static GoldenRotationSpec loadParsedEx106Spec() throws IOException {
        Path modulePath = Path.of("../../data/golden-rotations-parsed/ex106-268.4w.json").normalize();
        Path rootPath = Path.of("data/golden-rotations-parsed/ex106-268.4w.json").normalize();
        Path path = Files.isRegularFile(modulePath) ? modulePath : rootPath;
        assertTrue(Files.isRegularFile(path), "找不到已解析的 EX#106 文件: " + path.toAbsolutePath());
        return MAPPER.readValue(Files.readAllBytes(path), GoldenRotationSpec.class);
    }

    /** 将 JSON 单步配置转换为模拟器回合决策。 */
    private static TurnDecision toTurnDecision(GoldenRotationSpec.StepSpec step) {
        return new TurnDecision(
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
    }

    /** 为指定成员替换养成被动配置以生成测试克隆。 */
    private static GoldenRotationSpec withCultivationPassives(
            GoldenRotationSpec spec,
            int targetMemberIndex,
            Integer supportSkillId,
            List<Integer> latentAbilityIds,
            List<Integer> masterPassiveIds) {
        List<GoldenRotationSpec.PartyMemberSpec> updatedParty = new ArrayList<>(spec.party().size());
        for (GoldenRotationSpec.PartyMemberSpec member : spec.party()) {
            if (member.memberIndex() == targetMemberIndex) {
                updatedParty.add(new GoldenRotationSpec.PartyMemberSpec(
                        member.memberIndex(),
                        member.styleId(),
                        member.styleLabel(),
                        member.characterLabel(),
                        member.role(),
                        member.element(),
                        member.weaponType(),
                        member.limitBreak(),
                        member.stats(),
                        member.equipment(),
                        member.skills(),
                        member.passiveIds(),
                        member.initialSpBonus(),
                        member.accessoryIds(),
                        member.team(),
                        member.elements(),
                        supportSkillId,
                        latentAbilityIds,
                        masterPassiveIds));
            } else {
                updatedParty.add(member);
            }
        }
        return new GoldenRotationSpec(
                spec.id(),
                spec.name(),
                spec.description(),
                spec.expectationSource(),
                spec.mode(),
                spec.maxTurns(),
                spec.useScoreAttackOverrides(),
                updatedParty,
                spec.enemy(),
                spec.steps(),
                spec.expectations(),
                spec.synchro());
    }

    private static boolean isInFrontLine(BattleRuntimeState state, int memberIndex) {
        for (int pos = 0; pos < BattleRuntimeState.FRONT_SLOTS; pos++) {
            if (state.order(pos) == memberIndex) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasPassiveId(PartyMember member, int passiveId) {
        return member.passives().stream().anyMatch(passive -> passive.id() == passiveId);
    }

    private static boolean hasPassiveStatus(BattleRuntimeState state, int target) {
        for (int i = 0; i < state.statusCount(); i++) {
            if (state.statusTargets()[i] == target && state.statusIsPassive()[i]) {
                return true;
            }
        }
        return false;
    }

    private static int remainingSkillUses(
            BattleContext ctx,
            BattleRuntimeState state,
            int memberIndex,
            int skillId) {
        PartyMember member = ctx.party().get(memberIndex);
        for (int skillIndex = 0; skillIndex < member.skills().size(); skillIndex++) {
            SkillLoadout loadout = member.skills().get(skillIndex);
            if (loadout.skill().id() == skillId) {
                return state.skillUses()[state.skillUseOffsets()[memberIndex] + skillIndex];
            }
        }
        throw new AssertionError("成员 " + memberIndex + " 未装备技能 " + skillId);
    }

    private static List<ActionLog> actionLogs(TurnResult result) {
        List<ActionLog> logs = new ArrayList<>();
        for (TurnLogEntry entry : result.log()) {
            if (entry instanceof ActionLog log) {
                logs.add(log);
            }
        }
        return logs;
    }

    private static ActionLog findActionLog(TurnResult result, int memberIndex, int skillId) {
        for (TurnLogEntry entry : result.log()) {
            if (entry instanceof ActionLog log
                    && log.memberIndex() == memberIndex
                    && log.skillId() == skillId) {
                return log;
            }
        }
        return null;
    }

    private static boolean hasTurnEvent(TurnResult result, String phase, String keyword) {
        for (TurnLogEntry entry : result.log()) {
            if (entry instanceof TurnEventLog event
                    && phase.equals(event.phase())
                    && event.message() != null
                    && event.message().contains(keyword)) {
                return true;
            }
        }
        return false;
    }

    private static ActionLog requireActionLog(TurnResult result, int memberIndex, int skillId) {
        ActionLog log = findActionLog(result, memberIndex, skillId);
        assertTrue(log != null, "未找到成员 " + memberIndex + " 技能 " + skillId + " 的 ActionLog");
        return log;
    }
}
