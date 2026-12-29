package com.hbr.planner.simulator.golden;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.AttackVariant;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledHit;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.DefenseModMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.HitPhase;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** P2 验收：多敌槽位、先制召唤、AoE 独立结算、线性 OD 汇总与破盾追击按次数触发。 */
class ParsedRotationP2VerificationTest {

    private static final String BOSS_LABEL = "FlatHand2nd_scoreattack106_EX";
    private static final String FEELER_LABEL = "FlatHandChild_scoreattack106_EX";
    private static final int SUMMON_SKILL_ID = 46544174;
    private static final int AOE_SKILL_ID = 9001001;
    private static final int SINGLE_SKILL_ID = 9001002;
    private static final int AOE_DEBUFF_SKILL_ID = 9001003;
    private static final int PASSIVE_BREAKING_OD_ID = 9002001;
    private static final int STATUS_TAKEN_DAMAGE_LIMIT = 244000112;

    @Test
    void compiledEx106PreemptiveSummonAndTakenDamageLimit() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledEnemy compiledBoss = data.enemies().stream()
                .filter(enemy -> BOSS_LABEL.equals(enemy.label()))
                .findFirst().orElseThrow();
        CompiledEnemy compiledFeeler = data.enemies().stream()
                .filter(enemy -> FEELER_LABEL.equals(enemy.label()))
                .findFirst().orElseThrow();

        // 使用真实编译数据构造主 Boss 与召唤子体，不手工拼装假 Boss/假召唤技能
        EnemySetup boss = EnemySetup.fromCompiled(compiledBoss);
        EnemySetup feeler = EnemySetup.fromCompiled(compiledFeeler);
        BattleContext ctx = new BattleContext(
                BattleMode.EX,
                data.battleConfig(),
                List.of(buildAttacker(List.of())),
                boss,
                List.of(),
                StatusCatalog.from(data.specialStatuses()),
                6,
                Map.of(FEELER_LABEL, feeler));

        BattleSimulator sim = new BattleSimulator();
        BattleRuntimeState initial = sim.initialState(ctx);

        // 核验真实先制 TakenDamageLimit（50,000,000 × 3，挂在槽位 0 主 Boss 上）
        int limitIndex = findStatusIndex(initial, BattleRuntimeState.ENEMY_SLOT_0, STATUS_TAKEN_DAMAGE_LIMIT);
        assertTrue(limitIndex >= 0, "真实 EX#106 主 Boss 应先制持有 TakenDamageLimit(244000112)");
        assertEquals(50_000_000.0, initial.statusValues()[limitIndex], 0.0, "承伤上限单层数值应为 50,000,000");
        assertEquals(3, initial.statusRemainings()[limitIndex], "承伤上限初始剩余次数应为 3");

        // 核验真实先制召唤结果与 EnemyCount()<3 条件求值：
        // 真实 EX#106 的 pattern[0]（order=0, preemptive=true, condition="EnemyCount()<3"）
        // 为 [46544174, 46544161, 46544151]，其中召唤技能 46544161 仅出现 1 次，故开局先制仅召唤 1 只触手；
        // 第 2 只触手在 T2 敌方回合由 pattern[2]（[46544162, 46544161]）继续召唤。
        assertEquals(2, initial.aliveEnemyCount(), "真实 EX#106 先制召唤后场上存活敌人应为 2（主 Boss + 1 触手）");
        assertTrue(initial.enemyAlive(0), "槽位 0 主 Boss 应存活");
        assertTrue(initial.enemyAlive(1), "槽位 1 触手应已先制召唤并存活");
        assertFalse(initial.enemyAlive(2), "槽位 2 尚未召唤，应处于未激活状态");
        assertEquals(BOSS_LABEL, initial.enemyLabel(0));
        assertEquals(FEELER_LABEL, initial.enemyLabel(1));
        BattleDslEvaluator evaluator = new BattleDslEvaluator();
        assertTrue(
                evaluator.evaluate("EnemyCount()<3", DslStateAdapter.toDslState(ctx, initial, 0)),
                "场上存活 2 名敌人时，EnemyCount()<3 应求值为 true");
    }

    @Test
    void preemptiveSummonSpawnsTwoFeelersAndSatisfiesEnemyCountCondition() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleSimulator sim = new BattleSimulator();
        BattleContext ctx = buildContext(data, 50_000_000L, 50_000_000L, 1_000L, 1_000L, List.of());

        BattleRuntimeState initial = sim.initialState(ctx);
        assertEquals(3, initial.aliveEnemyCount(), "先制召唤两次后场上存活敌人应为 3（主 Boss + 2 触手）");
        assertTrue(initial.enemyAlive(0));
        assertTrue(initial.enemyAlive(1));
        assertTrue(initial.enemyAlive(2));
        assertEquals(BOSS_LABEL, initial.enemyLabel(0));
        assertEquals(FEELER_LABEL, initial.enemyLabel(1));
        assertEquals(FEELER_LABEL, initial.enemyLabel(2));

        BattleDslEvaluator evaluator = new BattleDslEvaluator();
        assertFalse(
                evaluator.evaluate("EnemyCount()<3", DslStateAdapter.toDslState(ctx, initial, 0)),
                "场上已满 3 名敌人时，EnemyCount()<3 应求值为 false");
    }

    @Test
    void aoeAttackHitsAllThreeEnemiesIndependentlyAndTriplesOdGain() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleSimulator sim = new BattleSimulator();

        // 单体对照组：无召唤目录，场上仅主 Boss 1 名敌人
        BattleContext singleCtx = buildContextNoSummon(data, 50_000_000L, 50_000_000L, List.of());
        BattleRuntimeState singleInitial = sim.initialState(singleCtx);
        assertEquals(1, singleInitial.aliveEnemyCount());
        TurnResult singleTurn = sim.stepTurn(singleCtx, singleInitial, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, AOE_SKILL_ID, BattleRuntimeState.ENEMY_SLOT_0)), 0));
        double singleOdGain = singleTurn.state().odGauge() - singleInitial.odGauge();

        // 三敌实验组：主 Boss + 2 触手（三者 odRate 相同）
        BattleContext multiCtx = buildContext(data, 50_000_000L, 50_000_000L, 50_000_000L, 50_000_000L, List.of());
        BattleRuntimeState multiInitial = sim.initialState(multiCtx);
        assertEquals(3, multiInitial.aliveEnemyCount());

        // 先对全体挂防御下降，再打一次全体 AoE
        TurnResult debuffTurn = sim.stepTurn(multiCtx, multiInitial, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, AOE_DEBUFF_SKILL_ID, BattleRuntimeState.ENEMY_SLOT_0)), 0));
        BattleRuntimeState afterDebuff = debuffTurn.state();
        assertTrue(hasAnyStatusOnTarget(afterDebuff, BattleRuntimeState.ENEMY_SLOT_0), "槽位 0 应挂上全体减防");
        assertTrue(hasAnyStatusOnTarget(afterDebuff, BattleRuntimeState.ENEMY_SLOT_1), "槽位 1 应挂上全体减防");
        assertTrue(hasAnyStatusOnTarget(afterDebuff, BattleRuntimeState.ENEMY_SLOT_2), "槽位 2 应挂上全体减防");

        TurnResult aoeTurn = sim.stepTurn(multiCtx, afterDebuff, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, AOE_SKILL_ID, BattleRuntimeState.ENEMY_SLOT_0)), 0));
        BattleRuntimeState afterAoe = aoeTurn.state();
        double multiOdGain = afterAoe.odGauge() - afterDebuff.odGauge();

        assertTrue(afterAoe.enemyDp(0) < afterDebuff.enemyDp(0), "主 Boss 应受到 AoE 伤害");
        assertTrue(afterAoe.enemyDp(1) < afterDebuff.enemyDp(1), "触手 1 应受到 AoE 伤害");
        assertTrue(afterAoe.enemyDp(2) < afterDebuff.enemyDp(2), "触手 2 应受到 AoE 伤害");
        assertEquals(singleOdGain * 3.0, multiOdGain, 1e-6, "命中 3 名同 odRate 敌人的 AoE 应产出 3 倍 OD");
        assertFalse(hasAnyStatusOnTarget(afterAoe, BattleRuntimeState.ENEMY_SLOT_0), "槽位 0 的 1 次计数减防应随受击衰减");
        assertFalse(hasAnyStatusOnTarget(afterAoe, BattleRuntimeState.ENEMY_SLOT_1), "槽位 1 的 1 次计数减防应随受击衰减");
        assertFalse(hasAnyStatusOnTarget(afterAoe, BattleRuntimeState.ENEMY_SLOT_2), "槽位 2 的 1 次计数减防应随受击衰减");
    }

    @Test
    void aoeBreakingTwoFeelersTriggersAdditionalHitOnBreakingTwice() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleSimulator sim = new BattleSimulator();

        // 主 Boss 拥有高 DP（不破盾），2 只触手仅 1 点 DP（一次 AoE 同时破盾 2 只）
        CompiledPassive breakingOdPassive = buildAdditionalHitOnBreakingOdPassive(0.20);
        BattleContext baselineCtx = buildContext(data, 50_000_000L, 50_000_000L, 1L, 50_000_000L, List.of());
        BattleContext triggerCtx = buildContext(
                data, 50_000_000L, 50_000_000L, 1L, 50_000_000L, List.of(breakingOdPassive));

        BattleRuntimeState baseInit = sim.initialState(baselineCtx);
        BattleRuntimeState trigInit = sim.initialState(triggerCtx);

        TurnResult baseTurn = sim.stepTurn(baselineCtx, baseInit, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, AOE_SKILL_ID, BattleRuntimeState.ENEMY_SLOT_0)), 0));
        TurnResult trigTurn = sim.stepTurn(triggerCtx, trigInit, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, AOE_SKILL_ID, BattleRuntimeState.ENEMY_SLOT_0)), 0));

        assertTrue(trigTurn.state().enemyDp(0) > 0.0, "主 Boss 未破盾");
        assertEquals(0.0, trigTurn.state().enemyDp(1), 0.0, "触手 1 应已破盾");
        assertEquals(0.0, trigTurn.state().enemyDp(2), 0.0, "触手 2 应已破盾");

        long triggerLogs = trigTurn.log().stream()
                .filter(entry -> entry instanceof TurnEventLog event && "ADDITIONAL_HIT_TRIGGER".equals(event.phase()))
                .count();
        assertEquals(2L, triggerLogs, "单次 AoE 同时击破 2 只触手 DP 时，破竹之势应触发 2 次");

        double extraOd = (trigTurn.state().odGauge() - trigInit.odGauge())
                - (baseTurn.state().odGauge() - baseInit.odGauge());
        assertEquals(40.0, extraOd, 1e-6, "破竹之势触发 2 次应额外提供 40% OD");
    }

    @Test
    void singleTargetSelectsSummonSlotAndFallsBackAfterDefeat() throws IOException {
        CompiledMasterData data = CompiledDataFixtures.load();
        BattleSimulator sim = new BattleSimulator();

        // 触手仅 1 DP + 1 HP，一次单体技能即可击杀槽位 1 触手
        BattleContext ctx = buildContext(data, 50_000_000L, 50_000_000L, 1L, 1L, List.of());
        BattleRuntimeState initial = sim.initialState(ctx);
        assertEquals(3, initial.aliveEnemyCount());

        TurnResult killFeeler1 = sim.stepTurn(ctx, initial, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, SINGLE_SKILL_ID, BattleRuntimeState.ENEMY_SLOT_1)), 0));
        BattleRuntimeState afterKill = killFeeler1.state();

        assertEquals(initial.enemyDp(0), afterKill.enemyDp(0), 0.0, "定向攻击槽位 1 不应伤害主 Boss");
        assertFalse(afterKill.enemyAlive(1), "槽位 1 触手应已被击杀");
        assertTrue(afterKill.enemyAlive(2), "槽位 2 触手应仍存活");
        assertEquals(initial.enemyDp(2), afterKill.enemyDp(2), 0.0, "定向攻击槽位 1 不应伤害槽位 2 触手");
        assertEquals(2, afterKill.aliveEnemyCount());

        // 槽位 1 已死亡时再选 -2，应自动回退到存活的槽位 0 主 Boss
        TurnResult fallbackTurn = sim.stepTurn(ctx, afterKill, new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, SINGLE_SKILL_ID, BattleRuntimeState.ENEMY_SLOT_1)), 0));
        assertTrue(fallbackTurn.state().enemyDp(0) < afterKill.enemyDp(0),
                "目标槽位已阵亡时单体攻击应自动回退到存活的槽位 0");
    }

    private static BattleContext buildContext(
            CompiledMasterData data,
            long bossDp,
            long bossHp,
            long feelerDp,
            long feelerHp,
            List<CompiledPassive> passives) {
        EnemySetup boss = buildBoss(bossDp, bossHp, true);
        EnemySetup feeler = buildFeeler(feelerDp, feelerHp);
        PartyMember attacker = buildAttacker(passives);
        return new BattleContext(
                BattleMode.NORMAL,
                data.battleConfig(),
                List.of(attacker),
                boss,
                List.of(),
                StatusCatalog.from(data.specialStatuses()),
                10,
                Map.of(FEELER_LABEL, feeler));
    }

    private static BattleContext buildContextNoSummon(
            CompiledMasterData data,
            long bossDp,
            long bossHp,
            List<CompiledPassive> passives) {
        EnemySetup boss = buildBoss(bossDp, bossHp, false);
        PartyMember attacker = buildAttacker(passives);
        return new BattleContext(
                BattleMode.NORMAL,
                data.battleConfig(),
                List.of(attacker),
                boss,
                List.of(),
                StatusCatalog.from(data.specialStatuses()),
                10,
                Map.of());
    }

    private static EnemySetup buildBoss(long dp, long hp, boolean withPreemptiveSummon) {
        CompiledSkillPart summonPart = new CompiledSkillPart(
                "FlatHand2nd_scoreattack106_Summon_EX_p0",
                new EffectPrimitive.EnemyShieldAndSummon("Summon", EnemyGimmickMode.SUMMON),
                TargetType.NONE,
                "",
                List.of(),
                List.of(0.0, 0.0),
                List.of(0.0, 0.0),
                List.of(-1),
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
                null,
                List.of(),
                List.of(FEELER_LABEL));
        CompiledSkill summonSkill = new CompiledSkill(
                SUMMON_SKILL_ID,
                "FlatHand2nd_scoreattack106_Summon_EX",
                new LocalizedText("召唤", "召唤", "召喚"),
                new LocalizedText("", "", ""),
                0,
                TargetType.NONE,
                ConsumeType.SP,
                0,
                1,
                0,
                false,
                false,
                List.of(-1),
                null,
                "",
                "",
                "",
                List.of(),
                List.of(summonPart),
                List.of(),
                List.of());
        List<CompiledSkill> skills = withPreemptiveSummon ? List.of(summonSkill) : List.of();
        List<EnemyPatternEntryIr> pattern = withPreemptiveSummon
                ? List.of(new EnemyPatternEntryIr(
                        1, "p0", 0, true, false, 1, "EnemyCount()<3", List.of(SUMMON_SKILL_ID, SUMMON_SKILL_ID)))
                : List.of();
        return new EnemySetup(
                BOSS_LABEL,
                400,
                1.0,
                0,
                0,
                1.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", dp, BOSS_LABEL, false)),
                List.of(new EnemyBarIr("hp", hp, BOSS_LABEL, false)),
                null,
                1.0,
                9.99,
                1,
                100,
                skills,
                pattern);
    }

    private static EnemySetup buildFeeler(long dp, long hp) {
        return new EnemySetup(
                FEELER_LABEL,
                400,
                1.0,
                0,
                0,
                1.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", dp, FEELER_LABEL, false)),
                List.of(new EnemyBarIr("hp", hp, FEELER_LABEL, false)),
                null,
                1.0,
                9.99,
                1,
                100,
                List.of(),
                List.of());
    }

    private static PartyMember buildAttacker(List<CompiledPassive> passives) {
        CompiledSkill aoeSkill = buildAttackSkill(AOE_SKILL_ID, "test_aoe_skill", TargetType.ALL, 3);
        CompiledSkill singleSkill = buildAttackSkill(SINGLE_SKILL_ID, "test_single_skill", TargetType.SINGLE, 3);
        CompiledSkill aoeDebuff = buildAoeDebuffSkill();
        return new PartyMember(
                0,
                "TestAttacker",
                1001,
                "Attacker",
                "Light",
                "Slash",
                new MemberStats(500, 500, 300, 300, 300, 300, 4000, 3000),
                List.of(
                        new SkillLoadout(aoeSkill, 10, -1),
                        new SkillLoadout(singleSkill, 10, -1),
                        new SkillLoadout(aoeDebuff, 10, -1)),
                passives,
                new EquipmentConfig(false, false, false, 0),
                4,
                20);
    }

    private static CompiledSkill buildAttackSkill(int id, String label, TargetType targetType, int hitCount) {
        List<CompiledHit> hits = new java.util.ArrayList<>(hitCount);
        for (int i = 0; i < hitCount; i++) {
            hits.add(new CompiledHit(i + 1, HitPhase.MAIN, 1.0 / hitCount));
        }
        CompiledSkillPart attackPart = new CompiledSkillPart(
                label + "_p0",
                new EffectPrimitive.SkillAttack("AttackSkill", AttackVariant.STANDARD),
                targetType,
                "Slash",
                List.of("Light"),
                List.of(3000.0, 3000.0),
                List.of(0.0, 0.0),
                List.of(),
                0,
                100,
                null,
                null,
                List.of(),
                hits,
                "",
                "",
                "",
                List.of(),
                null);
        return new CompiledSkill(
                id,
                label,
                new LocalizedText(label, label, label),
                new LocalizedText("", "", ""),
                hitCount,
                targetType,
                ConsumeType.SP,
                0,
                10,
                0,
                false,
                false,
                List.of(-1),
                null,
                "",
                "",
                "",
                hits,
                List.of(),
                List.of(attackPart),
                List.of());
    }

    private static CompiledSkill buildAoeDebuffSkill() {
        CompiledSkillPart debuffPart = new CompiledSkillPart(
                "test_aoe_debuff_p0",
                new EffectPrimitive.DefenseModifier("DefenseDown", DefenseModMode.DEFENSE_DOWN, false),
                TargetType.ALL,
                "",
                List.of(),
                List.of(0.30, 0.30),
                List.of(0.30, 0.30),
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
                new EffectLifecycleIr(false, "", EffectLimitType.DEFAULT, EffectExitCond.COUNT, List.of(1)));
        return new CompiledSkill(
                AOE_DEBUFF_SKILL_ID,
                "test_aoe_debuff",
                new LocalizedText("全体减防", "全体减防", "全體減防"),
                new LocalizedText("", "", ""),
                0,
                TargetType.ALL,
                ConsumeType.SP,
                0,
                10,
                0,
                false,
                false,
                List.of(-1),
                null,
                "",
                "",
                "",
                List.of(),
                List.of(debuffPart),
                List.of(),
                List.of());
    }

    private static CompiledPassive buildAdditionalHitOnBreakingOdPassive(double odGainPercent) {
        CompiledSkillPart triggerPart = new CompiledSkillPart(
                "breaking_trigger_p0",
                new EffectPrimitive.AdditionalHitTrigger("AdditionalHitOnBreaking", "AdditionalHitOnBreaking"),
                TargetType.SELF,
                "",
                List.of(),
                List.of(0.0, 0.0),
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
                new EffectLifecycleIr(false, "", EffectLimitType.DEFAULT, EffectExitCond.ETERNAL, List.of(1)));
        CompiledSkillPart odGainPart = new CompiledSkillPart(
                "breaking_trigger_od_p1",
                new EffectPrimitive.ModifyOverDrive("OverDrivePointUp", OdModifyMode.POINT_UP, false),
                TargetType.SELF,
                "",
                List.of(),
                List.of(odGainPercent, odGainPercent),
                List.of(odGainPercent, odGainPercent),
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
        return new CompiledPassive(
                PASSIVE_BREAKING_OD_ID,
                "test_breaking_od_passive",
                new LocalizedText("破竹之势", "破竹之势", "破竹之勢"),
                new LocalizedText("", "", ""),
                EffectTiming.ON_BATTLE_START,
                "",
                100,
                0,
                0,
                "",
                List.of(triggerPart, odGainPart));
    }

    private static boolean hasAnyStatusOnTarget(BattleRuntimeState state, int targetIndex) {
        int[] targets = state.statusTargets();
        for (int index = 0; index < state.statusCount(); index++) {
            if (targets[index] == targetIndex) {
                return true;
            }
        }
        return false;
    }

    private static int findStatusIndex(BattleRuntimeState state, int targetIndex, int statusId) {
        int[] ids = state.statusIds();
        int[] targets = state.statusTargets();
        for (int index = 0; index < state.statusCount(); index++) {
            if (targets[index] == targetIndex && ids[index] == statusId) {
                return index;
            }
        }
        return -1;
    }
}
