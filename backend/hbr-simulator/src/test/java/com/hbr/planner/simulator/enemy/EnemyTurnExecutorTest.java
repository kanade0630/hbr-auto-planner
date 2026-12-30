package com.hbr.planner.simulator.enemy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.ChargeModMode;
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
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.HealDpMode;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/**
 * {@link EnemyTurnExecutor} 及敌方先制/阶段/承伤/防御辅助/受击回 OD 的专项单元测试。
 */
class EnemyTurnExecutorTest {

    private static final int DEBUFF_GUARD_ID = 244000111;
    private static final int PROVOKE_ID = 244000012;
    private static final int INVINCIBLE_ID = 244000015;
    private static final int SUPER_ILLUSION_ID = 244000029;
    private static final int SUPER_AVOIDANCE_ID = 244000037;
    private static final int IMMORTALITY_ID = 244000056;
    private static final int COVER_ID = 244000057;
    private static final int IMMORTALITY_DP_ID = 244000071;
    private static final int SUPER_COVER_ID = 244000100;
    private static final int BREAK_GUARD_ID = 244000114;
    private static final int DODGE_ID = 244000122;
    private static final int BARRIER_ID = 244000184;
    private static final int EA_GUARD_ID = 244000211;
    private static final int DEFENSE_UP_ID = 244000004;

    private static final StatWeights HP_BIAS = new StatWeights(0, 0, 0, 1, 0, 2);

    private static CompiledSkillPart attackPart(
            TargetType targetType, double minPower, double maxPower, int diff, StatWeights weights) {
        return new CompiledSkillPart(
                "AttackNormal",
                new EffectPrimitive.NormalAttack("AttackNormal"),
                targetType,
                "",
                List.of(),
                List.of(minPower, maxPower),
                List.of(),
                List.of(),
                0,
                diff,
                null,
                weights,
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
    }

    private static CompiledSkillPart effectPart(
            EffectPrimitive primitive,
            TargetType targetType,
            List<Double> power,
            EffectExitCond exitCond,
            List<Integer> exitVal) {
        return new CompiledSkillPart(
                primitive.sourceSkillType(),
                primitive,
                targetType,
                "",
                List.of(),
                power,
                List.of(),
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
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, exitCond, exitVal));
    }

    private static CompiledSkill enemySkill(
            int id,
            List<CompiledSkillPart> pre,
            List<CompiledSkillPart> atk,
            List<CompiledSkillPart> post) {
        LocalizedText name = new LocalizedText("EnemySkill_" + id, "EnemySkill_" + id, "EnemySkill_" + id);
        return new CompiledSkill(
                id, "EnemySkill_" + id, name, name, 1,
                TargetType.SINGLE, ConsumeType.SP, 0, 1, 0, false, false,
                List.of(), null, "", "", "", List.of(), pre, atk, post);
    }

    private static BattleContext contextWith(
            EnemySetup enemy,
            IncomingDamageMode mode,
            boolean silverNecklace,
            List<CompiledPassive> m0Passives) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 10, 1000, 1000);
        MemberStats stats = new MemberStats(100, 100, 400, 400, 100, 100, 5000, 2000);
        EquipmentConfig equip = new EquipmentConfig(false, silverNecklace, false, 0);
        List<PartyMember> party = IntStream.range(0, 6)
                .mapToObj(i -> new PartyMember(
                        i, "m" + i, i, "", "", "", stats, List.of(),
                        i == 0 ? m0Passives : List.of(), equip, 0))
                .toList();
        return new BattleContext(
                BattleMode.NORMAL,
                base.config(),
                party,
                enemy,
                List.of(),
                StatusCatalog.empty(),
                10,
                Map.of(),
                base.synchro(),
                mode);
    }

    @Test
    void incomingDamageModesAverageMaxRollAndDisabled() {
        // border=400, vit=400, spr=400 -> delta=0 -> skillPower=1000, perc=150% -> avg=1500, max=1650
        CompiledSkill atk = enemySkill(
                101, List.of(),
                List.of(attackPart(TargetType.SINGLE, 1000, 2000, 100, HP_BIAS)),
                List.of());
        EnemySetup enemy = new EnemySetup(
                "boss", 400, 150.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 10000, "p1", false)),
                List.of(new EnemyBarIr("hp", 10000, "p1", false)),
                null, 1.0, 3.0, 0, 100,
                List.of(atk),
                List.of(new EnemyPatternEntryIr(1, "p1", 1, false, false, 100, "", List.of(101))));

        BattleSimulator sim = new BattleSimulator();
        BattleContext avgCtx = contextWith(enemy, IncomingDamageMode.AVERAGE, false, List.of());
        TurnResult avgRes = sim.stepTurn(avgCtx, sim.initialState(avgCtx), TurnDecision.empty());
        assertEquals(3500.0, avgRes.state().dp(0), 1e-6);
        assertEquals(2.5, avgRes.state().odGauge(), 1e-6);

        BattleContext maxCtx = contextWith(enemy, IncomingDamageMode.MAX_ROLL, false, List.of());
        TurnResult maxRes = sim.stepTurn(maxCtx, sim.initialState(maxCtx), TurnDecision.empty());
        assertEquals(3350.0, maxRes.state().dp(0), 1e-6);
        assertEquals(2.5, maxRes.state().odGauge(), 1e-6);

        BattleContext offCtx = contextWith(enemy, IncomingDamageMode.DISABLED, false, List.of());
        TurnResult offRes = sim.stepTurn(offCtx, sim.initialState(offCtx), TurnDecision.empty());
        assertEquals(5000.0, offRes.state().dp(0), 1e-6);
        assertEquals(0.0, offRes.state().odGauge(), 1e-6);
    }

    @Test
    void markLv2NecklaceAndDefUpMultiplyWithoutCountingBarrier() {
        CompiledSkill atk = enemySkill(
                102, List.of(),
                List.of(attackPart(TargetType.SINGLE, 1000, 2000, 100, HP_BIAS)),
                List.of());
        EnemySetup enemy = new EnemySetup(
                "boss", 400, 100.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 10000, "p1", false)),
                List.of(new EnemyBarIr("hp", 10000, "p1", false)),
                null, 1.0, 3.0, 0, 100,
                List.of(atk),
                List.of(new EnemyPatternEntryIr(1, "p1", 1, false, false, 100, "", List.of(102))));

        BattleContext ctx = contextWith(enemy, IncomingDamageMode.AVERAGE, true, List.of());
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(statusEngine);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        // Mark Lv2 (0.9) * Necklace (0.9) * DefenseUp 20% (0.8) = 0.648 -> 648 伤害，Barrier 吸收 100 -> 扣 DP 548
        st.setLightMark(0, 2);
        statusEngine.apply(ctx, st, new StatusApplication(
                DEFENSE_UP_ID, "SpecialStatus.DefenseUp", 20.0, 2, 0, 0, false,
                EffectExitCond.ENEMY_TURN_END, "DefenseUp"));
        statusEngine.apply(ctx, st, new StatusApplication(
                BARRIER_ID, "SpecialStatus.Barrier", 100.0, 0, 0, 0, false,
                EffectExitCond.ETERNAL, "DefenseUp"));

        List<TurnLogEntry> log = new ArrayList<>();
        EnemyTurnExecutor.executeEnemyTurn(ctx, st, statusEngine, statusEngine, applier, TurnKind.NORMAL, log);
        assertEquals(5000.0 - 548.0, st.dp(0), 1e-6);
    }

    @Test
    void defenseUtilitiesProvokeCoverSuperCoverAvoidanceBarrierImmortalityBreakGuardAndDebuffGuard() {
        CompiledSkill singleAtk = enemySkill(
                201, List.of(),
                List.of(attackPart(TargetType.SINGLE, 6000, 6000, 0, HP_BIAS)),
                List.of());
        CompiledSkill allAtk = enemySkill(
                202, List.of(),
                List.of(attackPart(TargetType.ALL, 6000, 6000, 0, HP_BIAS)),
                List.of());
        CompiledSkill debuffSkill = enemySkill(
                203, List.of(), List.of(),
                List.of(effectPart(
                        new EffectPrimitive.DefenseModifier("DefenseDown", DefenseModMode.DEFENSE_DOWN, false),
                        TargetType.ALL,
                        List.of(0.3),
                        EffectExitCond.ENEMY_TURN_END,
                        List.of(2))));

        // PROVOKE 吸引单体到 m2
        runSingleUtilityCheck(singleAtk, 1.0, PROVOKE_ID, "Provoke", 2, EffectExitCond.ENEMY_TURN_END, st -> {
            assertEquals(5000.0, st.dp(0), 1e-6);
            assertEquals(0.0, st.dp(2), 1e-6);
            assertEquals(2000.0, st.hp(2), 1e-6); // 破盾不溢出到 HP
        });

        // COVER 代挡单体到后排 m4，不代挡群体
        runSingleUtilityCheck(singleAtk, 1.0, COVER_ID, "Cover", 4, EffectExitCond.ENEMY_TURN_END, st -> {
            assertEquals(5000.0, st.dp(0), 1e-6);
            assertEquals(0.0, st.dp(4), 1e-6);
        });
        runSingleUtilityCheck(allAtk, 1.0, COVER_ID, "Cover", 4, EffectExitCond.ENEMY_TURN_END, st -> {
            assertEquals(0.0, st.dp(0), 1e-6);
            assertEquals(5000.0, st.dp(4), 1e-6);
        });

        // SUPER_COVER 代挡群体全部伤害到 m4（m4 吸收 m0/m1 两段后阵亡，第 3 段回到 m2）
        runSingleUtilityCheck(allAtk, 1.0, SUPER_COVER_ID, "SuperCover", 4, EffectExitCond.ENEMY_TURN_END, st -> {
            assertEquals(5000.0, st.dp(0), 1e-6);
            assertEquals(5000.0, st.dp(1), 1e-6);
            assertEquals(0.0, st.dp(2), 1e-6);
            assertEquals(0.0, st.dp(4), 1e-6);
            assertEquals(0.0, st.hp(4), 1e-6);
        });
        // m4 高 DP 时可完整吸收群体全部 3 段攻击
        CompiledSkill lightAllAtk = enemySkill(
                204, List.of(),
                List.of(attackPart(TargetType.ALL, 1000, 1000, 0, HP_BIAS)),
                List.of());
        runSingleUtilityCheck(lightAllAtk, 1.0, SUPER_COVER_ID, "SuperCover", 4, EffectExitCond.ENEMY_TURN_END, st -> {
            assertEquals(5000.0, st.dp(0), 1e-6);
            assertEquals(5000.0, st.dp(1), 1e-6);
            assertEquals(5000.0, st.dp(2), 1e-6);
            assertEquals(2000.0, st.dp(4), 1e-6);
        });

        // INVINCIBLE / DODGE / SUPER_AVOIDANCE / SUPER_ILLUSION / EA_GUARD 全部免伤并消耗 COUNT
        for (int[] def : new int[][] {
            {INVINCIBLE_ID}, {DODGE_ID}, {SUPER_AVOIDANCE_ID}, {SUPER_ILLUSION_ID}, {EA_GUARD_ID}
        }) {
            int id = def[0];
            runSingleUtilityCheck(singleAtk, 1.0, id, "Util" + id, 0, EffectExitCond.COUNT, st -> {
                assertEquals(5000.0, st.dp(0), 1e-6);
                assertEquals(0, st.statusCount(), "按次防御状态应在拦截后被消耗: statusId=" + id);
                assertEquals(0.0, st.odGauge(), 1e-6);
            });
        }

        // BREAK_GUARD 与 IMMORTALITY_DP 保底 1 DP
        runSingleUtilityCheck(singleAtk, 1.0, BREAK_GUARD_ID, "BreakGuard", 0, EffectExitCond.ENEMY_TURN_END,
                st -> assertEquals(1.0, st.dp(0), 1e-6));
        runSingleUtilityCheck(singleAtk, 1.0, IMMORTALITY_DP_ID, "ImmortalityDp", 0, EffectExitCond.ENEMY_TURN_END,
                st -> assertEquals(1.0, st.dp(0), 1e-6));

        // IMMORTALITY 在 DP=0 后保底 1 HP
        {
            EnemySetup enemy = simpleBoss(singleAtk, "p1", 100.0, 0);
            BattleContext ctx = contextWith(enemy, IncomingDamageMode.AVERAGE, false, List.of());
            DefaultStatusEngine se = new DefaultStatusEngine();
            DefaultEffectApplier ap = new DefaultEffectApplier(se);
            MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
            st.setDp(0, 0.0);
            se.apply(ctx, st, new StatusApplication(
                    IMMORTALITY_ID, "SpecialStatus.Immortality", 1.0, 2, 0, 0, false,
                    EffectExitCond.ENEMY_TURN_END, "Immortality"));
            EnemyTurnExecutor.executeEnemyTurn(ctx, st, se, se, ap, TurnKind.NORMAL, new ArrayList<>());
            assertEquals(1.0, st.hp(0), 1e-6);
        }

        // DEBUFF_GUARD 拦截敌方全体减益中的受保护成员
        {
            EnemySetup enemy = simpleBoss(debuffSkill, "p1", 100.0, 0);
            BattleContext ctx = contextWith(enemy, IncomingDamageMode.AVERAGE, false, List.of());
            DefaultStatusEngine se = new DefaultStatusEngine();
            DefaultEffectApplier ap = new DefaultEffectApplier(se);
            MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
            se.apply(ctx, st, new StatusApplication(
                    DEBUFF_GUARD_ID, "SpecialStatus.DebuffGuard", 1.0, 1, 0, 0, false,
                    EffectExitCond.COUNT, "DebuffGuard"));
            EnemyTurnExecutor.executeEnemyTurn(ctx, st, se, se, ap, TurnKind.NORMAL, new ArrayList<>());
            // m0 的 DebuffGuard 被消费且未挂上 DefenseDown；m1/m2 被挂上 DefenseDown
            int m0Statuses = countStatuses(st, 0);
            int m1Statuses = countStatuses(st, 1);
            int m2Statuses = countStatuses(st, 2);
            assertEquals(0, m0Statuses);
            assertEquals(1, m1Statuses);
            assertEquals(1, m2Statuses);
        }
    }

    @Test
    void phaseSwitchChargeStepOnceAndBreakDownTurnSkipAndRecovery() {
        CompiledSkill step1 = enemySkill(
                301,
                List.of(effectPart(new EffectPrimitive.ChargeModifier("ChargeStep", ChargeModMode.CHARGE_STEP),
                        TargetType.SELF, List.of(1.0), EffectExitCond.NONE, List.of())),
                List.of(), List.of());
        CompiledSkill stepRelease = enemySkill(
                302, List.of(),
                List.of(attackPart(TargetType.ALL, 500, 500, 0, HP_BIAS)),
                List.of(effectPart(new EffectPrimitive.ChargeModifier("ChargeStep", ChargeModMode.CHARGE_STEP),
                        TargetType.SELF, List.of(0.0), EffectExitCond.NONE, List.of())));
        CompiledSkill evolveSkill = enemySkill(
                303, List.of(),
                List.of(attackPart(TargetType.SINGLE, 1000, 1000, 0, HP_BIAS)),
                List.of());
        CompiledSkill healEnemySkill = enemySkill(
                304,
                List.of(effectPart(new EffectPrimitive.HealDp("HealDpRate", HealDpMode.RATE, false),
                        TargetType.SELF, List.of(0.2), EffectExitCond.NONE, List.of())),
                List.of(), List.of());
        CompiledSkill odDownSkill = enemySkill(
                305, List.of(), List.of(),
                List.of(effectPart(new EffectPrimitive.ModifyOverDrive("OverDrivePointDown", OdModifyMode.POINT_DOWN, false),
                        TargetType.ALL, List.of(0.25), EffectExitCond.NONE, List.of())));

        EnemySetup enemy = new EnemySetup(
                "multi", 400, 100.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(),
                List.of(
                        new EnemyBarIr("hp", 1000, "phase1", false),
                        new EnemyBarIr("hp", 2000, "Evolve1_g", false)),
                null, 1.0, 3.0, 2, 100,
                List.of(step1, stepRelease, evolveSkill, healEnemySkill, odDownSkill),
                List.of(
                        new EnemyPatternEntryIr(1, "phase1", 0, true, true, 100, "", List.of(301)),
                        new EnemyPatternEntryIr(2, "phase1", 1, false, false, 100, "EnemyChargeStep()==1", List.of(302)),
                        new EnemyPatternEntryIr(3, "phase1", 2, false, false, 30, "", List.of(305)),
                        new EnemyPatternEntryIr(4, "phase1", 2, false, false, 70, "", List.of(305)),
                        new EnemyPatternEntryIr(5, "Evolve1_g", 1, false, true, 100, "", List.of(303))));

        BattleContext ctx = contextWith(enemy, IncomingDamageMode.AVERAGE, false, List.of());
        BattleSimulator sim = new BattleSimulator();
        BattleRuntimeState init = sim.initialState(ctx);
        // 先制设置了 chargeStep=1 且标记 once 掩码 bit 0
        assertEquals(1, init.enemyChargeStep(0));
        assertEquals(1L, init.enemyOncePatternMask(0));

        // T1 命中 EnemyChargeStep()==1 -> 全体受击 500 并清零 chargeStep
        TurnResult t1 = sim.stepTurn(ctx, init, TurnDecision.empty());
        assertEquals(0, t1.state().enemyChargeStep(0));
        assertEquals(4500.0, t1.state().dp(0), 1e-6);

        // T2 order 2 按权重确定性命中且 OD 只扣除 1 次 25%（不按 3 名目标乘 3）
        MutableBattleState seededOd = t1.state().toMutable();
        seededOd.setOdGauge(50.0);
        TurnResult t2 = sim.stepTurn(ctx, seededOd.freeze(), TurnDecision.empty());
        assertEquals(25.0, t2.state().odGauge(), 1e-6);

        // 切换 HP 条至 Evolve1_g 并验证 once 只触发一次 + 破盾倒地跳过与恢复
        MutableBattleState evolved = t2.state().toMutable();
        EnemyBarController.applyPostAttackBars(enemy, evolved, 0, 0.0, 0.0, false);
        assertEquals(1, evolved.enemyBarIndex(0));
        assertEquals(0, evolved.enemyPatternCursor(0));
        evolved.setEnemyBreakDownTurn(0, 1);
        TurnResult skipped = sim.stepTurn(ctx, evolved.freeze(), TurnDecision.empty());
        assertEquals(0, skipped.state().enemyBreakDownTurn(0));
        assertTrue(skipped.log().stream().anyMatch(e -> e instanceof TurnEventLog ev && "ENEMY_BREAK_DOWN".equals(ev.phase())));
        assertEquals(4500.0, skipped.state().dp(0), 1e-6);

        // 倒地归零后下一回合恢复行动并进入 Evolve1_g
        TurnResult resumed = sim.stepTurn(ctx, skipped.state(), TurnDecision.empty());
        assertEquals(3500.0, resumed.state().dp(0), 1e-6);
        assertFalse(resumed.state().enemyOncePatternMask(0) == 1L);
    }

    @Test
    void enemyTurnStartLifecycleAndAtkRateNormalization() {
        CompiledSkill fixedAtk = enemySkill(
                401, List.of(),
                List.of(attackPart(TargetType.SINGLE, 199998, 0, 0, HP_BIAS)),
                List.of());
        // overrideAtkRate=3.5 应直接按倍率 3.5 结算而非 0.035；delta=0 时 diff=0, max<=0 取 min
        EnemySetup ratioBoss = new EnemySetup(
                "ratio", 400, 3.5, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 10000, "p1", false)),
                List.of(new EnemyBarIr("hp", 10000, "p1", false)),
                null, 1.0, 3.0, 0, 100,
                List.of(fixedAtk),
                List.of(new EnemyPatternEntryIr(1, "p1", 1, false, false, 100, "", List.of(401))));
        BattleContext ctx = contextWith(ratioBoss, IncomingDamageMode.AVERAGE, false, List.of());
        BattleSimulator sim = new BattleSimulator();
        TurnResult res = sim.stepTurn(ctx, sim.initialState(ctx), TurnDecision.empty());
        assertEquals(0.0, res.state().dp(0), 1e-6);
        assertEquals(2000.0, res.state().hp(0), 1e-6);

        // ON_ENEMY_TURN_START 被动与 ENEMY_TURN_START 状态过期（注册 DefenseUp 状态目录以匹配真实 ID）
        LocalizedText pName = new LocalizedText("EnemyTurnStartPassive", "EnemyTurnStartPassive", "EnemyTurnStartPassive");
        CompiledPassive startPassive = new CompiledPassive(
                99001, "EnemyTurnStartPassive", pName, pName,
                EffectTiming.ON_ENEMY_TURN_START, "", 100, 0, 0, "",
                List.of(effectPart(
                        new EffectPrimitive.DefenseModifier("DefenseUp", DefenseModMode.DEFENSE_UP, false),
                        TargetType.SELF, List.of(0.5), EffectExitCond.ENEMY_TURN_END, List.of(2))));
        CompiledSkill lightAtk = enemySkill(
                402, List.of(),
                List.of(attackPart(TargetType.SINGLE, 1000, 1000, 0, HP_BIAS)),
                List.of());
        com.hbr.planner.model.ir.SpecialStatusIr defUpIr = new com.hbr.planner.model.ir.SpecialStatusIr(
                DEFENSE_UP_ID, 4, "SpecialStatus.DefenseUp", "DefenseUp",
                "Buff", "Buff", "DefenseUp", false, false, false, false, false, false);
        BattleContext basePCtx = contextWith(
                simpleBoss(lightAtk, "p1", 100.0, 0), IncomingDamageMode.AVERAGE, false, List.of(startPassive));
        BattleContext pCtx = new BattleContext(
                basePCtx.mode(), basePCtx.config(), basePCtx.party(), basePCtx.enemy(),
                basePCtx.activeRules(), StatusCatalog.from(List.of(defUpIr)),
                basePCtx.maxTurns(), basePCtx.summonCatalog(), basePCtx.synchro(), basePCtx.incomingDamageMode());
        DefaultStatusEngine se = new DefaultStatusEngine();
        DefaultEffectApplier ap = new DefaultEffectApplier(se);
        MutableBattleState st = new BattleSimulator().initialState(pCtx).toMutable();
        se.apply(pCtx, st, new StatusApplication(
                DEFENSE_UP_ID, "SpecialStatus.DefenseUp", 10.0, 1, 0, 0, false,
                EffectExitCond.ENEMY_TURN_START, "DefenseUp"));
        EnemyTurnExecutor.executeEnemyTurn(pCtx, st, se, se, ap, TurnKind.NORMAL, new ArrayList<>());
        // 旧 10% 在 ENEMY_TURN_START 过期；新被动 50% 在本回合生效 -> 受击 500
        assertEquals(4500.0, st.dp(0), 1e-6);
    }

    @Test
    void multiHitEnemySkillBreakingDpDoesNotOverflowIntoHpWithinSameSkill() {
        // 3 段合计 6000（每段 2000），目标 DP=2500、HP=2000：
        // 第 1 次技能：段 1 扣 DP 至 500；段 2 破盾 DP 归 0；段 3 不得溢出扣 HP，但仍累计 3 次受击 OD。
        // 第 2 次技能（目标 DP 已为 0）：正常扣减 HP。
        var hit = new com.hbr.planner.model.ir.CompiledHit(1, com.hbr.planner.model.ir.HitPhase.MAIN, 1.0);
        CompiledSkillPart multiHitAtk = new CompiledSkillPart(
                "AttackNormal",
                new EffectPrimitive.NormalAttack("AttackNormal"),
                TargetType.SINGLE,
                "",
                List.of(),
                List.of(6000.0, 6000.0),
                List.of(),
                List.of(),
                0,
                0,
                null,
                HP_BIAS,
                List.of(),
                List.of(hit, hit, hit),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        CompiledSkill atk = enemySkill(501, List.of(), List.of(multiHitAtk), List.of());
        EnemySetup enemy = simpleBoss(atk, "p1", 100.0, 0);
        BattleContext ctx = contextWith(enemy, IncomingDamageMode.AVERAGE, false, List.of());
        BattleSimulator sim = new BattleSimulator();
        MutableBattleState init = sim.initialState(ctx).toMutable();
        init.setDp(0, 2500.0);

        TurnResult t1 = sim.stepTurn(ctx, init.freeze(), TurnDecision.empty());
        assertEquals(0.0, t1.state().dp(0), 1e-6);
        assertEquals(2000.0, t1.state().hp(0), 1e-6, "多段敌方技能破盾后同技能后续段数不得溢出扣 HP");
        assertEquals(7.5, t1.state().odGauge(), 1e-6, "3 段命中均应正常计入受击回 OD");

        TurnResult t2 = sim.stepTurn(ctx, t1.state(), TurnDecision.empty());
        assertEquals(0.0, t2.state().dp(0), 1e-6);
        assertEquals(0.0, t2.state().hp(0), 1e-6, "下一次敌方攻击在 DP=0 时应正常扣减 HP");
    }

    private static EnemySetup simpleBoss(CompiledSkill skill, String phase, double atkRate, int breakDownTurn) {
        return new EnemySetup(
                "boss", 400, atkRate, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 10000, phase, false)),
                List.of(new EnemyBarIr("hp", 10000, phase, false)),
                null, 1.0, 3.0, breakDownTurn, 100,
                List.of(skill),
                List.of(new EnemyPatternEntryIr(1, phase, 1, false, false, 100, "", List.of(skill.id()))));
    }

    private static void runSingleUtilityCheck(
            CompiledSkill skill,
            double power,
            int statusId,
            String statusType,
            int targetMember,
            EffectExitCond exitCond,
            java.util.function.Consumer<MutableBattleState> assertion) {
        EnemySetup enemy = simpleBoss(skill, "p1", 100.0, 0);
        BattleContext ctx = contextWith(enemy, IncomingDamageMode.AVERAGE, false, List.of());
        DefaultStatusEngine se = new DefaultStatusEngine();
        DefaultEffectApplier ap = new DefaultEffectApplier(se);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        se.apply(ctx, st, new StatusApplication(
                statusId, "SpecialStatus." + statusType, power, 1, targetMember, targetMember, false,
                exitCond, statusType));
        EnemyTurnExecutor.executeEnemyTurn(ctx, st, se, se, ap, TurnKind.NORMAL, new ArrayList<>());
        assertion.accept(st);
    }

    private static int countStatuses(MutableBattleState st, int targetMember) {
        int count = 0;
        for (int i = 0; i < st.statusCount(); i++) {
            if (st.statusTarget(i) == targetMember) {
                count++;
            }
        }
        return count;
    }
}
