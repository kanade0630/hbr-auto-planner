package com.hbr.planner.simulator.golden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.SwapOp;
import com.hbr.planner.simulator.TurnDecision;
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

/** EX#106 解析实战轴的 P0 端到端集成验证测试。 */
class ParsedRotationP0VerificationTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final int M_TSUKISHIRO_SKILL_54 = 46004225;
    private static final Map<Integer, List<Integer>> VIDEO_NECKLACE_IDS = Map.of(
            0, List.of(5023006),
            1, List.of(5025007),
            2, List.of(5023006),
            3, List.of(5025004),
            4, List.of(5023006),
            5, List.of(5023006));

    @Test
    void ex106P0InitialStatePreActionSpAndStep0OverdraftMatchVideo() throws IOException {
        GoldenRotationSpec rawSpec = loadParsedEx106Spec();
        GoldenRotationSpec equippedSpec = equipVideoAccessoriesAndResetSkillUse(rawSpec);
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleContext ctx = GoldenRotationLoader.resolveContext(equippedSpec, data);
        BattleSimulator simulator = new BattleSimulator();

        BattleRuntimeState initial = simulator.initialState(ctx);
        assertEquals(0.0, initial.odGauge(), 1e-9, "开局 OD 槽应为 0");
        assertEquals(0, initial.extraTurnMask(), "开局不应存在追加回合");
        assertEquals(List.of(8, 4, 6, 4, 6, 4), spList(initial), "开局 SP 应与视频一致");
        assertEquals(7, remainingSkillUses(ctx, initial, 1, M_TSUKISHIRO_SKILL_54),
                "光辉古代项链的 SkillLimitCountUp 被动应将 MTsukishiroSkill54 次数从 6 提升至 7");

        // 通过空行动 Step 0 观测自然回 SP 与回合开始被动结算后的行动前 SP。
        TurnDecision emptyStep0 = new TurnDecision(
                0,
                List.of(new SwapOp(0, 3)),
                List.of(),
                0);
        TurnResult preActionResult = simulator.stepTurn(ctx, initial, emptyStep0);
        assertEquals(List.of(11, 7, 9, 6, 8, 6), spList(preActionResult.state()),
                "Step 0 行动前 SP（含自然回复与回合开始被动）应与视频一致");

        // 执行 P0 范围的 Step 0：验证上级技能允许 RKayamori12 从 9 SP 透支至 -8 SP。
        // 注：m1:46004222 (spCost=8, SP=7) 依赖 P3 30G 小队连携「消耗SP维持-1」，此处不纳入 P0 行动。
        TurnDecision p0Step0 = new TurnDecision(
                0,
                List.of(new SwapOp(0, 3)),
                List.of(
                        new ActionChoice(3, 46006610, 0),
                        new ActionChoice(2, 46001138, 0)),
                0);
        TurnResult result = simulator.stepTurn(ctx, initial, p0Step0);

        ActionLog rKayamoriLog = findActionLog(result.log(), 2, 46001138);
        assertNotNull(rKayamoriLog, "Step 0 日志中应包含 RKayamori12 (m2) 释放 46001138 的记录");
        assertEquals(9, rKayamoriLog.spBefore(), "RKayamori12 行动前 SP 应为 9");
        assertEquals(-8, rKayamoriLog.spAfter(), "RKayamori12 行动后 SP 应透支为 -8");
        assertEquals(-8, result.state().sp(2), "Step 0 结算后状态中 m2 的 SP 应为 -8");

        // P0→P3 边界断言：包含 m1:46004222（spCost=8，行动前 SP=7）在未实现 P3 30G 小队连携 -1 SP 前应被拒绝。
        GoldenRotationSpec.StepSpec step0 = equippedSpec.steps().getFirst();
        TurnDecision fullVideoStep0 = new TurnDecision(
                step0.preOdLevel(),
                step0.swaps().stream()
                        .map(swap -> new SwapOp(swap.posA(), swap.posB()))
                        .toList(),
                step0.actions().stream()
                        .map(action -> new ActionChoice(
                                action.memberIndex(), action.skillId(), action.targetIndex()))
                        .toList(),
                step0.postOdLevel());
        IllegalArgumentException boundaryError = assertThrows(
                IllegalArgumentException.class,
                () -> simulator.stepTurn(ctx, initial, fullVideoStep0),
                "未实现 P3 30G 小队连携 -1 SP 前，m1:46004222 (spCost=8, SP=7) 应被校验拒绝");
        assertTrue(boundaryError.getMessage().contains("资源不足"),
                "拒绝原因应包含“资源不足”，实际为: " + boundaryError.getMessage());
    }

    /** 兼容模块目录与仓库根目录两种工作目录读取已解析的 EX#106 JSON。 */
    private static GoldenRotationSpec loadParsedEx106Spec() throws IOException {
        Path modulePath = Path.of("../../data/golden-rotations-parsed/ex106-268.4w.json").normalize();
        Path rootPath = Path.of("data/golden-rotations-parsed/ex106-268.4w.json").normalize();
        Path path = Files.isRegularFile(modulePath) ? modulePath : rootPath;
        assertTrue(Files.isRegularFile(path), "找不到已解析的 EX#106 文件: " + path.toAbsolutePath());
        return MAPPER.readValue(Files.readAllBytes(path), GoldenRotationSpec.class);
    }

    /** 为队伍挂载视频核实的 6 条项链，并将 m1 的 MTsukishiroSkill54 基础次数还原为 6。 */
    private static GoldenRotationSpec equipVideoAccessoriesAndResetSkillUse(GoldenRotationSpec spec) {
        List<GoldenRotationSpec.PartyMemberSpec> updatedParty = new ArrayList<>(spec.party().size());
        for (GoldenRotationSpec.PartyMemberSpec member : spec.party()) {
            List<GoldenRotationSpec.SkillSpec> skills = member.skills();
            if (member.memberIndex() == 1) {
                List<GoldenRotationSpec.SkillSpec> resetSkills = new ArrayList<>(skills.size());
                for (GoldenRotationSpec.SkillSpec skill : skills) {
                    if (skill.skillId() == M_TSUKISHIRO_SKILL_54) {
                        resetSkills.add(new GoldenRotationSpec.SkillSpec(
                                skill.skillId(), skill.skillLabel(), skill.level(), 6));
                    } else {
                        resetSkills.add(skill);
                    }
                }
                skills = resetSkills;
            }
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
                    skills,
                    member.passiveIds(),
                    member.initialSpBonus(),
                    VIDEO_NECKLACE_IDS.getOrDefault(member.memberIndex(), List.of())));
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
                spec.expectations());
    }

    /** 提取 6 名队员的当前 SP 列表。 */
    private static List<Integer> spList(BattleRuntimeState state) {
        return List.of(
                state.sp(0),
                state.sp(1),
                state.sp(2),
                state.sp(3),
                state.sp(4),
                state.sp(5));
    }

    /** 查询指定成员指定技能的当前剩余可用次数。 */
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

    /** 从回合日志中查找指定成员与技能的行动日志。 */
    private static ActionLog findActionLog(List<TurnLogEntry> logs, int memberIndex, int skillId) {
        for (TurnLogEntry entry : logs) {
            if (entry instanceof ActionLog actionLog
                    && actionLog.memberIndex() == memberIndex
                    && actionLog.skillId() == skillId) {
                return actionLog;
            }
        }
        return null;
    }
}
