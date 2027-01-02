package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.AttackModMode;
import com.hbr.planner.model.ir.AttackVariant;
import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.model.ir.CompiledHit;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.DestructionModMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.model.ir.ExtraTurnMode;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.HitPhase;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.PartMultipliers;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.model.ir.SpModifyMode;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.ActionOutcome;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import com.hbr.planner.simulator.turn.DefaultTurnFlow;
import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

/** P3 部队同步率（Synchro）与五属性印记（ElementMark）机制单元测试。 */
class SimulatorP3MechanicsTest {

    private static final int LIGHT_MARK_STATUS_ID = 244000208;
    private static final BattleDslEvaluator DSL = new BattleDslEvaluator();

    @Test
    void synchroConfigValidatesAndComputesAllStatBonus() {
        assertFalse(SynchroConfig.NONE.isActive());
        assertEquals("", SynchroConfig.NONE.team());
        assertEquals(0.0, SynchroConfig.NONE.initialGauge());

        SynchroConfig trimmed = new SynchroConfig("  31A  ", 1200.0);
        assertTrue(trimmed.isActive());
        assertEquals("31A", trimmed.team());
        assertEquals(SynchroConfig.MAX_GAUGE, trimmed.initialGauge());

        assertThrows(IllegalArgumentException.class, () -> new SynchroConfig("31A", -1.0));
        assertThrows(IllegalArgumentException.class, () -> new SynchroConfig("31A", Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> new SynchroConfig("31A", Double.POSITIVE_INFINITY));

        assertEquals(0, SynchroConfig.allStatBonus(-10.0));
        assertEquals(0, SynchroConfig.allStatBonus(0.0));
        assertEquals(25, SynchroConfig.allStatBonus(500.0));
        assertEquals(49, SynchroConfig.allStatBonus(999.0));
        assertEquals(50, SynchroConfig.allStatBonus(1000.0));
        assertEquals(50, SynchroConfig.allStatBonus(1500.0));
    }

    @Test
    void partyMemberAndBattleContextKeepBackwardCompatibilityAndNormalizeFields() {
        MemberStats stats = defaultStats();
        EquipmentConfig equipment = defaultEquipment();

        PartyMember legacy11 = new PartyMember(
                0, "m0", 1, "Attacker", "Fire", "Slash", stats, List.of(), List.of(), equipment, 0);
        assertEquals("", legacy11.team());
        assertEquals(List.of("Fire"), legacy11.elements());

        PartyMember legacy12 = new PartyMember(
                1, "m1", 2, "Attacker", "", "Slash", stats, List.of(), List.of(), equipment, 0, 2);
        assertEquals("", legacy12.team());
        assertEquals(List.of(), legacy12.elements());

        List<String> mutableElements = new ArrayList<>(List.of(" Light ", " ", "Fire"));
        PartyMember modern = new PartyMember(
                2, "m2", 3, "Attacker", "Light", "Slash", stats, List.of(), List.of(), equipment, 0, 0,
                " 31A ", mutableElements);
        mutableElements.add("Dark");
        assertEquals("31A", modern.team());
        assertEquals(List.of("Light", "Fire"), modern.elements());
        assertThrows(UnsupportedOperationException.class, () -> modern.elements().add("Ice"));

        BattleContext dummy = BattleContext.dummy(BattleMode.NORMAL, 10, 1000, 1000);
        assertEquals(SynchroConfig.NONE, dummy.synchro());
        assertFalse(dummy.isSynchroMember(0));

        BattleContext synchroCtx = new BattleContext(
                BattleMode.NORMAL,
                dummy.config(),
                List.of(legacy11, modern),
                dummy.enemy(),
                List.of(),
                StatusCatalog.empty(),
                10,
                Map.of(),
                new SynchroConfig("31a", 100.0));
        assertFalse(synchroCtx.isSynchroMember(0));
        assertTrue(synchroCtx.isSynchroMember(1));
        assertFalse(synchroCtx.isSynchroMember(-1));
        assertFalse(synchroCtx.isSynchroMember(2));
    }

    @Test
    void turnDecisionAllowsSixActionsAndRejectsSeven() {
        List<ActionChoice> six = IntStream.range(0, 6)
                .mapToObj(index -> new ActionChoice(index, -1, -1))
                .toList();
        TurnDecision valid = new TurnDecision(0, List.of(), six, 0);
        assertEquals(6, valid.actions().size());

        List<ActionChoice> seven = IntStream.range(0, 7)
                .mapToObj(index -> new ActionChoice(index % 6, -1, -1))
                .toList();
        IllegalArgumentException ex = assertThrows(
                IllegalArgumentException.class,
                () -> new TurnDecision(0, List.of(), seven, 0));
        assertTrue(ex.getMessage().contains("单回合行动数不得超过 6"), ex.getMessage());
    }

    @Test
    void synchroReducesSpCostByOneExceptBySpAndNonSquadMembers() {
        CompiledSkill standardSkill = attackSkill(9001, "StdSkill", 6, 3, AttackVariant.STANDARD);
        CompiledSkill bySpSkill = attackSkill(9002, "BySpSkill", 6, 1, AttackVariant.BY_SP);

        List<PartyMember> party = List.of(
                member(0, "31A", "Light", List.of("Light"), List.of(
                        new SkillLoadout(standardSkill, 10, -1),
                        new SkillLoadout(bySpSkill, 10, -1)), List.of()),
                member(1, "31B", "Fire", List.of("Fire"), List.of(
                        new SkillLoadout(standardSkill, 10, -1)), List.of()),
                member(2, "31A", "Ice", List.of("Ice"), List.of(), List.of()));
        BattleContext ctx = context(party, new SynchroConfig("31A", 0.0), StatusCatalog.empty());
        BattleSimulator sim = new BattleSimulator();
        BattleRuntimeState init = sim.initialState(ctx);
        MutableBattleState st = init.toMutable();
        st.setSp(0, 10);
        st.setSp(1, 10);

        ActionOutcome squadStd = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(0, standardSkill.id(), -1), new ArrayList<>());
        assertTrue(squadStd.valid());
        assertEquals(5, st.sp(0), "同步部队成员普通 SP 技能消耗 -1（6 -> 5）");

        ActionOutcome nonSquadStd = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(1, standardSkill.id(), -1), new ArrayList<>());
        assertTrue(nonSquadStd.valid());
        assertEquals(4, st.sp(1), "非同步部队成员不享受 SP 消耗减免（6 -> 6）");

        st.setSp(0, 5);
        assertTrue(sim.actionResolver().validate(
                ctx, st, new ActionChoice(0, bySpSkill.id(), -1)).isPresent(),
                "SP=5 时 BY_SP 消耗仍为 6，不享受减免且无法释放");
        st.setSp(0, 6);
        ActionOutcome squadBySp = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(0, bySpSkill.id(), -1), new ArrayList<>());
        assertTrue(squadBySp.valid());
        assertEquals(0, st.sp(0), "BY_SP 全额耗 SP 技能不享受 SP -1 减免");
    }

    @Test
    void synchroAllStatBonusScalesWithGauge() {
        List<PartyMember> party = List.of(
                member(0, "31A", "Light", List.of("Light"), List.of(), List.of()));
        BattleContext ctx = context(party, new SynchroConfig("31A", 0.0), StatusCatalog.empty());
        BattleSimulator sim = new BattleSimulator();

        MutableBattleState zeroGauge = sim.initialState(ctx).toMutable();
        ActionOutcome zeroOutcome = sim.actionResolver().resolve(
                ctx, zeroGauge, new ActionChoice(0, -1, -1), new ArrayList<>());

        MutableBattleState halfGauge = sim.initialState(ctx).toMutable();
        halfGauge.setSynchroGauge(500.0);
        ActionOutcome halfOutcome = sim.actionResolver().resolve(
                ctx, halfGauge, new ActionChoice(0, -1, -1), new ArrayList<>());

        assertTrue(halfOutcome.totalDamage() > zeroOutcome.totalDamage(),
                "同步率 500 时全属性 +25，普通攻击伤害应高于同步率 0");
    }

    @Test
    void synchroGaugeGrowsPerActionNormalAndEligibleHitsAndTriggersOneTimeBurstAndOd() {
        CompiledSkill threeHitSkill = attackSkill(9010, "ThreeHit", 1, 3, AttackVariant.STANDARD);
        CompiledSkill fixedSkill = attackSkill(9011, "Fixed", 1, 5, AttackVariant.FIXED_DAMAGE);
        CompiledSkill rateSkill = attackSkill(9012, "Rate", 1, 4, AttackVariant.FIXED_HP_RATE_ATTACK);

        List<PartyMember> party = List.of(
                member(0, "31A", "Light", List.of("Light"), List.of(
                        new SkillLoadout(threeHitSkill, 10, -1),
                        new SkillLoadout(fixedSkill, 10, -1),
                        new SkillLoadout(rateSkill, 10, -1)), List.of()),
                member(1, "31B", "Fire", List.of("Fire"), List.of(), List.of()));
        BattleContext ctx = context(party, new SynchroConfig("31A", 0.0), StatusCatalog.empty());
        BattleSimulator sim = new BattleSimulator();
        MutableBattleState st = sim.initialState(ctx).toMutable();
        st.setSp(0, 20);

        // 非同步部队成员行动不增加同步率
        sim.actionResolver().resolve(ctx, st, new ActionChoice(1, -1, -1), new ArrayList<>());
        assertEquals(0.0, st.synchroGauge(), 1e-9);

        // 普攻：+50 + 9 = 59
        sim.actionResolver().resolve(ctx, st, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertEquals(59.0, st.synchroGauge(), 1e-9);

        // 3 hit 常规技能：+50 + 3*3 = 59 -> 118
        sim.actionResolver().resolve(ctx, st, new ActionChoice(0, threeHitSkill.id(), -1), new ArrayList<>());
        assertEquals(118.0, st.synchroGauge(), 1e-9);

        // 固定伤害技能：+50 + 0 = 50 -> 168
        sim.actionResolver().resolve(ctx, st, new ActionChoice(0, fixedSkill.id(), -1), new ArrayList<>());
        assertEquals(168.0, st.synchroGauge(), 1e-9);

        // 比例伤害技能：+50 + 0 = 50 -> 218
        sim.actionResolver().resolve(ctx, st, new ActionChoice(0, rateSkill.id(), -1), new ArrayList<>());
        assertEquals(218.0, st.synchroGauge(), 1e-9);

        // 推至接近满槽，验证满 1000 触发爆裂 + 一次性 OD +100% + 日志
        st.setSynchroGauge(980.0);
        double odBeforeMax = st.odGauge();
        List<TurnLogEntry> logs = new ArrayList<>();
        sim.actionResolver().resolve(ctx, st, new ActionChoice(0, -1, -1), logs);
        assertEquals(SynchroConfig.MAX_GAUGE, st.synchroGauge(), 1e-9);
        assertTrue(st.synchroBurstActive());
        assertTrue(st.synchroFullOdGranted());
        assertFalse(st.synchroBacklineActionUnlocked(), "当回合中达成 1000% 不应立即解锁后排行动");
        assertTrue(st.odGauge() >= odBeforeMax + SynchroConfig.FULL_OD_BONUS - 1e-9);
        assertTrue(logs.stream().anyMatch(
                entry -> entry instanceof TurnEventLog ev && "SYNCHRO_MAX".equals(ev.phase())));

        // 再次行动不再重复赠送 +100% OD
        double odAfterFirstMax = st.odGauge();
        sim.actionResolver().resolve(ctx, st, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertTrue(st.odGauge() - odAfterFirstMax < SynchroConfig.FULL_OD_BONUS,
                "满同步率 OD +100% 只触发一次");

        // 验证爆裂修正：必暴 + 暴伤 +100（[单独发动] 普通暴伤）
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        ModifierSnapshot burstMods = statusEngine.modifiersFor(
                ctx, st, 0,
                new AttackProfile(
                        threeHitSkill.id(), "Slash", List.of("Light"), 3, false,
                        BattleRuntimeState.ENEMY_TARGET_INDEX));
        assertTrue(burstMods.forceCrit());
        assertEquals(100.0, burstMods.critDamage().extraCritDmg(), 1e-9);

        // 非同步部队成员不享受爆裂
        ModifierSnapshot nonSquadMods = statusEngine.modifiersFor(
                ctx, st, 1,
                new AttackProfile(
                        threeHitSkill.id(), "Slash", List.of("Light"), 3, false,
                        BattleRuntimeState.ENEMY_TARGET_INDEX));
        assertFalse(nonSquadMods.forceCrit());
        assertEquals(0.0, nonSquadMods.critDamage().extraCritDmg(), 1e-9);

        // 同步率下降到 1000 以下时自动撤销爆裂与后排行动解锁
        st.setSynchroBacklineActionUnlocked(true);
        st.setSynchroGauge(999.0);
        assertFalse(st.synchroBurstActive());
        assertFalse(st.synchroBacklineActionUnlocked());
    }

    @Test
    void synchroBurstRaisesBreakRateCapByTwo() {
        CompiledSkill drSkill = attackSkillWithDr(9020, "DrSkill", 1, 1, 10.0);
        List<PartyMember> party = List.of(
                member(0, "31A", "Light", List.of("Light"), List.of(new SkillLoadout(drSkill, 10, -1)), List.of()));
        BattleContext dummy = BattleContext.dummy(BattleMode.NORMAL, 10, 0.0, 1_000_000_000.0);
        EnemySetup enemy = new EnemySetup(
                "boss", 100, 1.0, 1, 1, 100.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 0L, "", false)),
                List.of(new EnemyBarIr("hp", 1_000_000_000L, "", false)),
                null, 1.0, 3.0, 1, 100);
        BattleContext ctx = new BattleContext(
                BattleMode.NORMAL, dummy.config(), party, enemy, List.of(),
                StatusCatalog.empty(), 10, Map.of(), new SynchroConfig("31A", 0.0));
        BattleSimulator sim = new BattleSimulator();

        MutableBattleState normalState = sim.initialState(ctx).toMutable();
        normalState.setSp(0, 10);
        normalState.setBroken(true);
        sim.actionResolver().resolve(ctx, normalState, new ActionChoice(0, drSkill.id(), -1), new ArrayList<>());
        assertEquals(3.0, normalState.breakRate(), 1e-9);

        MutableBattleState burstState = sim.initialState(ctx).toMutable();
        burstState.setSp(0, 10);
        burstState.setBroken(true);
        burstState.setSynchroGauge(1000.0);
        burstState.setSynchroBurstActive(true);
        assertTrue(burstState.synchroBurstActive());
        sim.actionResolver().resolve(ctx, burstState, new ActionChoice(0, drSkill.id(), -1), new ArrayList<>());
        assertEquals(6.0, burstState.breakRate(), 1e-9, "爆裂状态破坏率上限 +3.0（3.0 -> 6.0）");

        // 与强击破/超倒下上限覆写互斥不叠加，二者取较高值
        MutableBattleState overrideState = sim.initialState(ctx).toMutable();
        overrideState.setSp(0, 10);
        overrideState.setBroken(true);
        overrideState.setMaxBreakRateOverride(6.0);
        overrideState.setSynchroGauge(1000.0);
        overrideState.setSynchroBurstActive(true);
        sim.actionResolver().resolve(ctx, overrideState, new ActionChoice(0, drSkill.id(), -1), new ArrayList<>());
        assertEquals(6.0, overrideState.breakRate(), 1e-9, "爆裂状态破坏率上限不与覆写上限叠加");
    }

    @Test
    void synchroGaugeDropsOnAnyAllyDamageTakenAndSkipsBarrierAbsorbedHit() {
        List<PartyMember> party = List.of(
                member(0, "31A", "Light", List.of("Light"), List.of(), List.of()),
                member(1, "31B", "Fire", List.of("Fire"), List.of(), List.of()),
                member(2, "31A", "Light", List.of("Light"), List.of(), List.of()));
        SpecialStatusIr barrierIr = new SpecialStatusIr(
                980001, 980001, "SpecialStatus.TestBarrier", "Barrier", "Buff", "Defense",
                "Barrier", false, false, false, false, false, false);
        StatusCatalog catalog = StatusCatalog.from(List.of(barrierIr));
        CompiledSkillPart atkPart = new CompiledSkillPart(
                "AttackNormal",
                new EffectPrimitive.NormalAttack("AttackNormal"),
                TargetType.SINGLE, "", List.of(),
                List.of(1000.0, 2000.0), List.of(), List.of(),
                0, 100, null, new StatWeights(0, 0, 0, 1, 0, 2),
                List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        LocalizedText nm = new LocalizedText("EnemySingleHit", "EnemySingleHit", "EnemySingleHit");
        CompiledSkill enemyHit = new CompiledSkill(
                980010, "EnemySingleHit", nm, nm, 1,
                TargetType.SINGLE, ConsumeType.SP, 0, 1, 0, false, false,
                List.of(), null, "", "", "", List.of(),
                List.of(), List.of(atkPart), List.of());
        EnemySetup enemy = new EnemySetup(
                "boss", 100, 150.0, 1, 1, 200.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 10_000L, "p1", false)),
                List.of(new EnemyBarIr("hp", 100_000L, "p1", false)),
                null, 1.0, 3.0, 1, 100,
                List.of(enemyHit),
                List.of(new EnemyPatternEntryIr(1, "p1", 1, false, false, 100, "", List.of(980010))));
        BattleContext dummy = BattleContext.dummy(BattleMode.NORMAL, 10, 10_000.0, 100_000.0);
        BattleContext ctx = new BattleContext(
                BattleMode.NORMAL, dummy.config(), party, enemy, List.of(),
                catalog, 10, Map.of(), new SynchroConfig("31A", 1000.0),
                IncomingDamageMode.AVERAGE, ProbabilisticMode.PESSIMISTIC, List.of(),
                ElementTranscendenceConfig.NONE);
        DefaultStatusEngine se = new DefaultStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(se);

        // 非同步部队成员实际受击 -> 同步率跌破 1000%，撤销爆裂与后排解锁，但保留 fullOdGranted
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setSynchroBurstActive(true);
        st.setSynchroBacklineActionUnlocked(true);
        st.setSynchroFullOdGranted(true);
        com.hbr.planner.simulator.enemy.EnemyTurnExecutor.executeEnemyTurn(
                ctx, st, se, se, applier, TurnKind.NORMAL, new ArrayList<>());
        assertTrue(st.synchroGauge() < 1000.0, "受击后应扣减同步率，实际=" + st.synchroGauge());
        assertFalse(st.synchroBurstActive());
        assertFalse(st.synchroBacklineActionUnlocked());
        assertTrue(st.synchroFullOdGranted(), "一次性满槽 OD 标记不应重置");

        // 全员拥有超大护盾吸收全部伤害 -> 同步率不扣减
        MutableBattleState shielded = new BattleSimulator().initialState(ctx).toMutable();
        for (int i = 0; i < 3; i++) {
            shielded.addStatus(980001, 1_000_000.0, 3, i, i, false, EffectExitCond.PLAYER_TURN_END);
        }
        com.hbr.planner.simulator.enemy.EnemyTurnExecutor.executeEnemyTurn(
                ctx, shielded, se, se, applier, TurnKind.NORMAL, new ArrayList<>());
        assertEquals(1000.0, shielded.synchroGauge(), 1e-9, "伤害被护盾完全吸收时不应扣减同步率");
    }

    @Test
    void synchroBacklineUnlockTimingAndFourPlusSimultaneousActors() {
        List<PartyMember> party = List.of(
                member(0, "31A", "Light", List.of("Light"), List.of(), List.of()),
                member(1, "31A", "Light", List.of("Light"), List.of(), List.of()),
                member(2, "31A", "Light", List.of("Light"), List.of(), List.of()),
                member(3, "31A", "Light", List.of("Light"), List.of(), List.of()),
                member(4, "31A", "Light", List.of("Light"), List.of(), List.of()),
                member(5, "31B", "Fire", List.of("Fire"), List.of(), List.of()));
        BattleContext ctx = context(party, new SynchroConfig("31A", 950.0), StatusCatalog.empty());
        BattleSimulator sim = new BattleSimulator();

        // T1：成员 0 行动后同步率满 1000%，但当回合未解锁后排；设 extraTurnMask 以验证 EXTRA 回合也不解锁
        MutableBattleState stInit = sim.initialState(ctx).toMutable();
        stInit.setExtraTurnMask(1 << 0);
        stInit.setOdGauge(100.0);
        TurnDecision t1 = new TurnDecision(0, List.of(), List.of(new ActionChoice(0, -1, -1)), 0);
        TurnResult afterT1 = sim.stepTurn(ctx, stInit.freeze(), t1);
        assertEquals(SynchroConfig.MAX_GAUGE, afterT1.state().synchroGauge(), 1e-9);
        assertTrue(afterT1.state().synchroBurstActive());
        assertEquals(TurnKind.EXTRA, afterT1.state().turnKind());
        assertFalse(afterT1.state().synchroBacklineActionUnlocked(), "进入 EXTRA 回合不应解锁后排行动");

        // 在 EXTRA 回合内强行让后排成员 3 行动必须被拒绝
        TurnDecision illegalExtraBackline = new TurnDecision(
                0, List.of(), List.of(new ActionChoice(0, -1, -1), new ActionChoice(3, -1, -1)), 0);
        assertThrows(IllegalArgumentException.class,
                () -> sim.stepTurn(ctx, afterT1.state(), illegalExtraBackline));

        // 在 EXTRA 回合内开启前置 OD -> 立即切换到 OD 回合，此时应解锁同步部队后排行动，允许 5 人同时行动
        TurnDecision odWithFiveActors = new TurnDecision(
                1,
                List.of(),
                List.of(
                        new ActionChoice(0, -1, -1),
                        new ActionChoice(1, -1, -1),
                        new ActionChoice(2, -1, -1),
                        new ActionChoice(3, -1, -1),
                        new ActionChoice(4, -1, -1)),
                0);
        TurnResult afterOd = sim.stepTurn(ctx, afterT1.state(), odWithFiveActors);
        assertTrue(afterOd.state().synchroBacklineActionUnlocked());

        // 非同步部队后排成员 5 仍不可在后排行动
        TurnDecision illegalNonSquadBackline = new TurnDecision(
                0, List.of(), List.of(new ActionChoice(5, -1, -1)), 0);
        assertThrows(IllegalArgumentException.class,
                () -> sim.stepTurn(ctx, afterOd.state(), illegalNonSquadBackline));

        // 验证常规 NORMAL 回合推进也会解锁后排行动
        MutableBattleState normalUnlockSeed = sim.initialState(ctx).toMutable();
        normalUnlockSeed.setSynchroGauge(950.0);
        TurnResult afterNormal = sim.stepTurn(ctx, normalUnlockSeed.freeze(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, -1, -1)), 0));
        assertEquals(TurnKind.NORMAL, afterNormal.state().turnKind());
        assertTrue(afterNormal.state().synchroBacklineActionUnlocked(), "进入下一 NORMAL 回合应解锁后排行动");
    }

    @Test
    void elementMarkStartPassiveCountsVoidAndDualElementAndDoesNotStack() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        CompiledPassive startLightMark = data.passives().stream()
                .filter(p -> "Passive.Start_LightMark01".equals(p.label()))
                .findFirst()
                .orElseThrow();

        List<PartyMember> party = List.of(
                member(0, "", "Light", List.of("Light"), List.of(), List.of(startLightMark)),
                member(1, "", "Void", List.of("Void"), List.of(), List.of()),
                member(2, "", "Light", List.of("Light", "Fire"), List.of(), List.of()),
                member(3, "", "Fire", List.of("Fire"), List.of(), List.of()),
                member(4, "", "Ice", List.of("Ice"), List.of(), List.of()),
                member(5, "", "Dark", List.of("Dark"), List.of(), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, catalog);
        BattleSimulator sim = new BattleSimulator();
        BattleRuntimeState init = sim.initialState(ctx);

        assertEquals(3, init.lightMark(0));
        assertEquals(3, init.lightMark(1));
        assertEquals(3, init.lightMark(2));
        assertEquals(0, init.lightMark(3));
        assertEquals(0, init.lightMark(4));
        assertEquals(0, init.lightMark(5));

        // 校验状态池中写入了 SpecialStatus.LightMark (244000208) 且数值为 3.0
        int foundLightMark = 0;
        for (int i = 0; i < init.statusCount(); i++) {
            if (init.statusIds()[i] == LIGHT_MARK_STATUS_ID) {
                foundLightMark++;
                assertEquals(3.0, init.statusValues()[i], 1e-9);
            }
        }
        assertEquals(3, foundLightMark);

        // 重复触发 ON_FIRST_BATTLE_START 不叠加（仍为 3）
        MutableBattleState st = init.toMutable();
        EffectSource source = new EffectSource(0, startLightMark.id(), 1, 0, EffectTiming.ON_FIRST_BATTLE_START, true);
        sim.effectApplier().applyPart(ctx, st, source, startLightMark.parts().getFirst(), new ArrayList<>());
        assertEquals(3, st.lightMark(0));
        assertEquals(3, st.lightMark(1));
        assertEquals(3, st.lightMark(2));

        // 校验 DSL 视图读取 LightMarkLevel() / ThunderMarkLevel() / DarkMarkLevel()
        st.setThunderMark(0, 4);
        st.setDarkMark(0, 5);
        BattleDslState mutableDsl = DslStateAdapter.toDslState(ctx, st, 0);
        assertTrue(DSL.evaluate("LightMarkLevel() == 3 && ThunderMarkLevel() == 4 && DarkMarkLevel() == 5", mutableDsl));
        BattleDslState frozenDsl = DslStateAdapter.toDslState(ctx, st.freeze(), 0);
        assertTrue(DSL.evaluate("LightMarkLevel() == 3 && ThunderMarkLevel() == 4 && DarkMarkLevel() == 5", frozenDsl));
    }

    @Test
    void elementMarkLadderAndActiveClampAndLevel6SpRecovery() {
        List<PartyMember> party = List.of(
                member(0, "", "Light", List.of("Light"), List.of(), List.of()),
                member(1, "", "Thunder", List.of("Thunder"), List.of(), List.of()),
                member(2, "", "Dark", List.of("Dark"), List.of(), List.of()),
                member(3, "", "Light", List.of("Light"), List.of(), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, CompiledDataFixtures.statusCatalog());
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(statusEngine);
        MutableBattleState st = new MutableBattleState(ctx);
        AttackProfile skillProfile = new AttackProfile(
                100, "Slash", List.of("Light"), 1, false, BattleRuntimeState.ENEMY_TARGET_INDEX);
        AttackProfile normalProfile = new AttackProfile(
                -1, "Slash", List.of("Light"), 1, true, BattleRuntimeState.ENEMY_TARGET_INDEX);

        // Lv1: 技能攻 +30%，普攻不享
        st.setLightMark(0, 1);
        assertEquals(30.0, statusEngine.modifiersFor(ctx, st, 0, skillProfile).passiveAtk(), 1e-9);
        assertEquals(0.0, statusEngine.modifiersFor(ctx, st, 0, normalProfile).passiveAtk(), 1e-9);

        // Lv2: 减伤在 V1 暂不结算，攻增仍为 30%
        st.setLightMark(0, 2);
        ModifierSnapshot lv2 = statusEngine.modifiersFor(ctx, st, 0, skillProfile);
        assertEquals(30.0, lv2.passiveAtk(), 1e-9);
        assertEquals(0.0, lv2.breakRateBonus(), 1e-9);

        // Lv3: 破坏率加成 +0.10（小数单位，非 10.0），普攻不享
        st.setLightMark(0, 3);
        ModifierSnapshot lv3Skill = statusEngine.modifiersFor(ctx, st, 0, skillProfile);
        assertEquals(0.10, lv3Skill.breakRateBonus(), 1e-9);
        assertEquals(0.0, statusEngine.modifiersFor(ctx, st, 0, normalProfile).breakRateBonus(), 1e-9);

        // Lv4: 暴击率 +30（含普攻）
        st.setLightMark(0, 4);
        assertEquals(30.0, statusEngine.modifiersFor(ctx, st, 0, skillProfile).critRateBonus(), 1e-9);
        assertEquals(30.0, statusEngine.modifiersFor(ctx, st, 0, normalProfile).critRateBonus(), 1e-9);

        // Lv5: 暴击伤害 +30
        st.setLightMark(0, 5);
        ModifierSnapshot lv5 = statusEngine.modifiersFor(ctx, st, 0, skillProfile);
        assertEquals(30.0, lv5.critDamage().extraCritDmg(), 1e-9);
        assertEquals(30.0, lv5.critRateBonus(), 1e-9);
        assertEquals(0.10, lv5.breakRateBonus(), 1e-9);
        assertEquals(30.0, lv5.passiveAtk(), 1e-9);

        // 主动施加五种印记夹紧上限 6
        CompiledSkillPart lightPart = gaugePart("LightMark", 10.0);
        CompiledSkillPart thunderPart = gaugePart("ThunderMark", 10.0);
        CompiledSkillPart darkPart = gaugePart("DarkMark", 10.0);
        CompiledSkillPart firePart = gaugePart("FireMark", 10.0);
        CompiledSkillPart icePart = gaugePart("IceMark", 10.0);
        EffectSource activeSrc = new EffectSource(0, 1, 1, 0, EffectTiming.NONE, false);
        applier.applyPart(ctx, st, activeSrc, lightPart, new ArrayList<>());
        applier.applyPart(ctx, st, activeSrc, thunderPart, new ArrayList<>());
        applier.applyPart(ctx, st, activeSrc, darkPart, new ArrayList<>());
        applier.applyPart(ctx, st, activeSrc, firePart, new ArrayList<>());
        applier.applyPart(ctx, st, activeSrc, icePart, new ArrayList<>());
        assertEquals(6, st.lightMark(0));
        assertEquals(6, st.thunderMark(0));
        assertEquals(6, st.darkMark(0));
        assertEquals(6, st.fireMark(0));
        assertEquals(6, st.iceMark(0));

        // Lv6：仅前排在 NORMAL 回合额外回复 +1 SP，后排与 OD/EXTRA 不享
        BattleSimulator sim = new BattleSimulator();
        MutableBattleState spSeed = new MutableBattleState(ctx);
        spSeed.setLightMark(0, 6); // 前排
        spSeed.setLightMark(3, 6); // 后排（order 初始 [0,1,2,3]）
        int baseSp = spSeed.sp(0);
        int recovery = ctx.config().spRecoveryPerTurn();
        TurnResult afterNormal = sim.stepTurn(ctx, spSeed.freeze(), TurnDecision.empty());
        assertEquals(baseSp + recovery + 1, afterNormal.state().sp(0), "前排 Lv6 印记 NORMAL 回合额外 +1 SP");
        assertEquals(baseSp + recovery, afterNormal.state().sp(1), "无印记成员仅基础回 SP");
        assertEquals(baseSp + recovery, afterNormal.state().sp(3), "后排 Lv6 印记不额外回 SP");

        // EXTRA 回合不回复印记 SP
        MutableBattleState extraSeed = afterNormal.state().toMutable();
        extraSeed.setTurnKind(TurnKind.EXTRA);
        extraSeed.setExtraTurnMask(1 << 0);
        int spBeforeExtra = extraSeed.sp(0);
        TurnResult afterExtra = sim.stepTurn(ctx, extraSeed.freeze(), TurnDecision.empty());
        assertEquals(spBeforeExtra, afterExtra.state().sp(0), "EXTRA 回合不触发印记额外 SP 回复");
    }

    @Test
    void odRateSupportsBasisPointsAndDefaultHundredPercent() {
        List<PartyMember> party = List.of(
                member(0, "", "Light", List.of("Light"), List.of(), List.of()));
        BattleSimulator sim = new BattleSimulator();

        BattleContext ctx100 = contextWithOdRate(party, 100);
        MutableBattleState st100 = sim.initialState(ctx100).toMutable();
        sim.actionResolver().resolve(ctx100, st100, new ActionChoice(0, -1, -1), new ArrayList<>());

        BattleContext ctx0 = contextWithOdRate(party, 0);
        MutableBattleState st0 = sim.initialState(ctx0).toMutable();
        sim.actionResolver().resolve(ctx0, st0, new ActionChoice(0, -1, -1), new ArrayList<>());

        BattleContext ctx2500 = contextWithOdRate(party, 2500);
        MutableBattleState st2500 = sim.initialState(ctx2500).toMutable();
        sim.actionResolver().resolve(ctx2500, st2500, new ActionChoice(0, -1, -1), new ArrayList<>());

        assertTrue(st100.odGauge() > 0.0);
        assertEquals(st100.odGauge(), st0.odGauge(), 1e-9, "odRate=0 应按默认 100% 结算");
        assertEquals(
                Math.floor(st100.odGauge() * 25.0) / 100.0,
                st2500.odGauge(),
                1e-9,
                "odRate=2500（基点）应为 odRate=100 的 25%（向下取整到 0.01）");
    }

    @Test
    void intervalTurnActsAsPostCastCooldownAcrossNormalOdAndExtraTurns() {
        CompiledSkill cdSkill = attackSkillWithInterval(9030, "CdSkill", 1, 1, 3);
        List<PartyMember> party = List.of(
                member(0, "", "Light", List.of("Light"), List.of(
                        new SkillLoadout(cdSkill, 10, -1)), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, StatusCatalog.empty());
        BattleSimulator sim = new BattleSimulator();

        BattleRuntimeState state = sim.initialState(ctx);
        assertEquals(0, state.skillCooldown(0, 0), "战斗开始时冷却应为 0");

        // 第 0 回合（NORMAL）：可立即释放，释放后冷却设为 3；推进至第 1 回合 NORMAL 时减 1 -> 2
        TurnResult afterCast = sim.stepTurn(
                ctx, state, new TurnDecision(0, List.of(), List.of(new ActionChoice(0, cdSkill.id(), -1)), 0));
        assertEquals(TurnKind.NORMAL, afterCast.state().turnKind());
        assertEquals(1, afterCast.state().turn());
        assertEquals(2, afterCast.state().skillCooldown(0, 0));

        // 第 1 回合（NORMAL）：冷却=2，拒绝释放
        assertThrows(IllegalArgumentException.class, () -> sim.stepTurn(
                ctx, afterCast.state(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, cdSkill.id(), -1)), 0)));

        // 在第 1 回合末尾挂载 EXTRA 回合：进入 EXTRA 时冷却递减一次（2 -> 1）
        MutableBattleState extraSeed = afterCast.state().toMutable();
        extraSeed.setExtraTurnMask(1 << 0);
        extraSeed.setOdGauge(100.0);
        TurnResult intoExtra = sim.stepTurn(ctx, extraSeed.freeze(), TurnDecision.empty());
        assertEquals(TurnKind.EXTRA, intoExtra.state().turnKind());
        assertEquals(1, intoExtra.state().skillCooldown(0, 0), "进入 EXTRA 回合应递减一次技能冷却");

        // EXTRA 回合内冷却仍为 1，拒绝释放
        assertThrows(IllegalArgumentException.class, () -> sim.stepTurn(
                ctx, intoExtra.state(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, cdSkill.id(), -1)), 0)));

        // 在 EXTRA 回合内开启前置 OD -> 切换为 OD 回合（本步骤保留 extraTurnMask，回到 EXTRA 时不重复递减，冷却由 1 -> 0）
        TurnResult afterOd = sim.stepTurn(
                ctx, intoExtra.state(), new TurnDecision(1, List.of(), List.of(), 0));
        assertEquals(TurnKind.EXTRA, afterOd.state().turnKind());
        assertEquals(0, afterOd.state().skillCooldown(0, 0), "EXTRA -> PRE_OD 仅在切回 EXTRA 时递减一次冷却");

        // 结束剩余 EXTRA 回合 -> 推进到下一 NORMAL 回合（冷却保持 0）
        TurnResult backToNormal = sim.stepTurn(ctx, afterOd.state(), TurnDecision.empty());
        assertEquals(TurnKind.NORMAL, backToNormal.state().turnKind());
        assertEquals(0, backToNormal.state().skillCooldown(0, 0), "冷却归 0 后保持为 0");

        // 冷却归 0 后可再次释放，并重新置为 3（推进至下一 NORMAL 后为 2）
        TurnResult recast = sim.stepTurn(
                ctx, backToNormal.state(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, cdSkill.id(), -1)), 0));
        assertEquals(2, recast.state().skillCooldown(0, 0));

        // 校验 BattleRuntimeState 的 equals/hashCode/stateHash 区分冷却数组
        MutableBattleState diffSeed = backToNormal.state().toMutable();
        diffSeed.setSkillCooldown(0, 0, 1);
        BattleRuntimeState diffFrozen = diffSeed.freeze();
        assertFalse(backToNormal.state().equals(diffFrozen));
        assertTrue(backToNormal.state().stateHash() != diffFrozen.stateHash());
        assertEquals(1, diffFrozen.copy().skillCooldown(0, 0));
    }

    @Test
    void normalToPreOdDecrementsSkillCooldownOnlyOnce() {
        CompiledSkill cdSkill = attackSkillWithInterval(9031, "CdSkillNormalPreOd", 1, 1, 3);
        List<PartyMember> party = List.of(
                member(0, "", "Light", List.of("Light"), List.of(
                        new SkillLoadout(cdSkill, 10, -1)), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, StatusCatalog.empty());
        BattleSimulator sim = new BattleSimulator();

        BattleRuntimeState init = sim.initialState(ctx);
        // 第 0 回合（NORMAL）：施放冷却为 3 的技能，推进到第 1 回合 NORMAL 时冷却减为 2
        TurnResult afterCast = sim.stepTurn(
                ctx, init, new TurnDecision(0, List.of(), List.of(new ActionChoice(0, cdSkill.id(), -1)), 0));
        assertEquals(TurnKind.NORMAL, afterCast.state().turnKind());
        assertEquals(1, afterCast.state().turn());
        assertEquals(2, afterCast.state().skillCooldown(0, 0));

        // 第 1 回合（NORMAL）：开启前置 OD1（1 回合），OD 结束后在同一回合恢复挂起的主回合（turn=1, subTurn=1）
        MutableBattleState preOdSeed = afterCast.state().toMutable();
        preOdSeed.setOdGauge(100.0);
        preOdSeed.setSp(0, 5);
        TurnResult afterPreOd = sim.stepTurn(
                ctx, preOdSeed.freeze(), new TurnDecision(1, List.of(), List.of(), 0));
        assertEquals(TurnKind.NORMAL, afterPreOd.state().turnKind());
        assertEquals(1, afterPreOd.state().turn());
        assertEquals(1, afterPreOd.state().subTurn());
        assertFalse(afterPreOd.state().suspendedNormalTurn(), "恢复后不应保留挂起标记");
        assertEquals(1, afterPreOd.state().skillCooldown(0, 0),
                "恢复挂起主回合作为非 EXTRA 回合应恰好递减一次冷却（2 -> 1），既不归 0 也不保持 2");
        assertTrue(afterPreOd.state().sp(0) < ctx.config().maxSp(), "测试前置 SP 应低于自然上限以便验证不重复回复");
        // 恢复的 T1 主回合上冷却仍为 1，拒绝再次释放
        assertThrows(IllegalArgumentException.class, () -> sim.stepTurn(
                ctx, afterPreOd.state(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, cdSkill.id(), -1)), 0)));

        // 恢复的主回合空过：不重复自然回 SP，随后执行敌方回合并递减冷却至 0，进入第 2 回合
        TurnResult resumed = sim.stepTurn(ctx, afterPreOd.state(), TurnDecision.empty());
        assertTrue(resumed.log().stream().anyMatch(
                entry -> entry instanceof TurnEventLog event
                        && "SP_RECOVERY".equals(event.phase())
                        && "自然回复 SP: 0".equals(event.message())),
                "恢复的挂起主回合自然回复 SP 应为 0");
        assertEquals(afterPreOd.state().sp(0), resumed.state().sp(0),
                "恢复的挂起主回合不得重复自然回复 SP");
        assertEquals(TurnKind.NORMAL, resumed.state().turnKind());
        assertEquals(2, resumed.state().turn());
        assertEquals(0, resumed.state().subTurn());
        assertEquals(0, resumed.state().skillCooldown(0, 0),
                "敌方回合递减一次冷却后，第 2 回合冷却应归 0（1 -> 0）");

        // 第 2 回合（NORMAL）冷却已归 0：允许再次施放，结算后经敌方回合推进到第 3 回合冷却为 intervalTurn - 1 = 2
        TurnResult recast = sim.stepTurn(
                ctx, resumed.state(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, cdSkill.id(), -1)), 0));
        assertEquals(TurnKind.NORMAL, recast.state().turnKind());
        assertEquals(3, recast.state().turn());
        assertEquals(0, recast.state().subTurn());
        assertEquals(2, recast.state().skillCooldown(0, 0));
    }

    @Test
    void divineMightNormalAttackRespectsDamageLimiterAndSynchroHitGain() {
        int forceOneDamageStatusId = 244000209;
        SpecialStatusIr forceOneStatus = new SpecialStatusIr(
                forceOneDamageStatusId,
                0,
                "SpecialStatus.ForceOneDamageByHit",
                "ForceOneDamageByHit",
                "",
                "",
                "",
                false,
                false,
                false,
                false,
                false,
                false);
        StatusCatalog catalog = StatusCatalog.from(List.of(forceOneStatus));
        PartyMember tsukishiro = new PartyMember(
                0,
                "MTsukishiro",
                100108,
                "Attacker",
                "Light",
                "Slash",
                defaultStats(),
                List.of(),
                List.of(),
                defaultEquipment(),
                3,
                0,
                "30G",
                List.of("Light"));
        BattleContext ctx = context(List.of(tsukishiro), new SynchroConfig("30G", 0.0), catalog);
        BattleSimulator sim = new BattleSimulator();
        MutableBattleState st = sim.initialState(ctx).toMutable();
        st.setDivineMightMode(0, true);
        st.addStatus(forceOneDamageStatusId, 1.0, 1, 0, 0, true, EffectExitCond.ETERNAL);

        // 神威状态下普攻替换为裂斬（3 hit）并叠加神威自带 3 个大连击（每段共 6 hit），连续执行 2 次总 hit 数为 12
        ActionChoice choice = new ActionChoice(0, -1, -1, "", true);
        ActionOutcome outcome = sim.actionResolver().resolve(ctx, st, choice, new ArrayList<>());
        assertTrue(outcome.valid());
        assertEquals(12.0, outcome.totalDamage(), 1e-9,
                "开启伤害值限制后，神威裂斬 ×2（含神威自带连击共 12 hit）每 hit 伤害应被限制为 1");
        assertEquals(50.0 + 3.0 * 12, st.synchroGauge(), 1e-9,
                "神威裂斬 ×2 应按实际技能 hit 数累计同步率（50 + 3*12 = 86），而非普通攻击固定 59");
    }

    @Test
    void zeroCostSkillAllowedWithNegativeSpAndPreservesDebtWithHealSp() {
        CompiledSkill advSkill = advAttackSkill(9040, "AdvOverdraft", 10);
        CompiledSkill zeroCostPlain = attackSkill(9041, "ZeroPlain", 0, 1, AttackVariant.STANDARD);
        CompiledSkill zeroCostHealSp = zeroCostHealSpSkill(9042, "ZeroHealSp", 2.0);
        CompiledSkill regularCostSkill = attackSkill(9043, "PaidSkill", 2, 1, AttackVariant.STANDARD);

        List<PartyMember> party = List.of(
                member(0, "", "Light", List.of("Light"), List.of(
                        new SkillLoadout(advSkill, 10, -1),
                        new SkillLoadout(zeroCostPlain, 10, -1),
                        new SkillLoadout(zeroCostHealSp, 10, -1),
                        new SkillLoadout(regularCostSkill, 10, -1)), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, StatusCatalog.empty());
        BattleSimulator sim = new BattleSimulator();
        MutableBattleState st = sim.initialState(ctx).toMutable();
        st.setSp(0, 4);

        // 1. 施放上级技能透支 SP：4 - 10 = -6
        ActionOutcome advOutcome = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(0, advSkill.id(), -1), new ArrayList<>());
        assertTrue(advOutcome.valid());
        assertEquals(-6, st.sp(0));

        // 2. 负 SP 下施放普通 0 耗技能应被允许，且保留 -6 欠债不被夹紧到 0
        assertTrue(sim.actionResolver().validate(
                ctx, st, new ActionChoice(0, zeroCostPlain.id(), -1)).isEmpty(),
                "SP 为负时 0 耗技能仍应允许施放");
        ActionOutcome plainOutcome = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(0, zeroCostPlain.id(), -1), new ArrayList<>());
        assertTrue(plainOutcome.valid());
        assertEquals(-6, st.sp(0), "施放 0 耗技能应保留负 SP 欠债，不应夹紧至 0");

        // 3. 负 SP 下施放附带 HealSp(+2) 的 0 耗技能应从 -6 累加至 -4（而非重置为 0 后加 2）
        ActionOutcome healOutcome = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(0, zeroCostHealSp.id(), -1), new ArrayList<>());
        assertTrue(healOutcome.valid());
        assertEquals(-4, st.sp(0), "0 耗回 SP 技能应基于负 SP 欠债累加回复");

        // 4. 正消耗普通技能在负 SP 下仍应被拒绝
        assertTrue(sim.actionResolver().validate(
                ctx, st, new ActionChoice(0, regularCostSkill.id(), -1)).isPresent(),
                "SP 为负时正消耗普通技能仍应不可施放");
    }

    @Test
    void chainedExtraTurnPreservesNewlyGrantedBitAndPreOdStillKeepsEnteringExtraTurn() {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        CompiledSkill extraTurnSkill = additionalTurnSkill(9050, "GrantExtraTurn");
        List<PartyMember> party = List.of(
                member(0, "", "Light", List.of("Light"), List.of(
                        new SkillLoadout(extraTurnSkill, 10, -1)), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, catalog);

        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier effectApplier = new DefaultEffectApplier(statusEngine);
        DefaultActionResolver delegateResolver = new DefaultActionResolver(statusEngine, effectApplier);
        AtomicBoolean sawAdditionalTurnStatusDuringAction = new AtomicBoolean(false);
        var spyResolver = new com.hbr.planner.simulator.spi.ActionResolver() {
            @Override
            public java.util.Optional<String> validate(
                    BattleContext c, MutableBattleState s, ActionChoice action) {
                return delegateResolver.validate(c, s, action);
            }

            @Override
            public ActionOutcome resolve(
                    BattleContext c,
                    MutableBattleState s,
                    ActionChoice action,
                    List<TurnLogEntry> log) {
                for (int i = 0; i < s.statusCount(); i++) {
                    if (s.statusId(i) == 244000020) {
                        sawAdditionalTurnStatusDuringAction.set(true);
                        break;
                    }
                }
                return delegateResolver.resolve(c, s, action, log);
            }
        };
        DefaultTurnFlow turnFlow = new DefaultTurnFlow(statusEngine, spyResolver, effectApplier);
        BattleSimulator sim = new BattleSimulator(statusEngine, effectApplier, spyResolver, turnFlow);

        // 第 0 回合（NORMAL）：施放 AdditionalTurn 进入 EXTRA 回合
        BattleRuntimeState init = sim.initialState(ctx);
        TurnResult afterNormal = sim.stepTurn(
                ctx, init, new TurnDecision(0, List.of(), List.of(new ActionChoice(0, extraTurnSkill.id(), -1)), 0));
        assertEquals(TurnKind.EXTRA, afterNormal.state().turnKind());
        assertEquals(1, afterNormal.state().extraTurnMask());

        // 在第 1 段 EXTRA 回合内再次施放 AdditionalTurn：行动期间状态池应保留进入时存在的 244000020，结束后仍为 EXTRA
        MutableBattleState extraWithStatus = afterNormal.state().toMutable();
        extraWithStatus.addStatus(244000020, 0.0, 1, 0, 0, false, EffectExitCond.PLAYER_TURN_END);
        sawAdditionalTurnStatusDuringAction.set(false);
        TurnResult afterChainedExtra = sim.stepTurn(
                ctx,
                extraWithStatus.freeze(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, extraTurnSkill.id(), -1)), 0));
        assertTrue(sawAdditionalTurnStatusDuringAction.get(),
                "EXTRA 回合行动期间状态池应保留 SpecialStatus.AdditionalTurn (244000020)");
        assertEquals(TurnKind.EXTRA, afterChainedExtra.state().turnKind(),
                "在 EXTRA 回合中再次施加 AdditionalTurn 后，下一回合应继续为 EXTRA");
        assertEquals(1, afterChainedExtra.state().extraTurnMask());

        // 在 EXTRA 回合内开启前置 OD（1 档 1 回合）且不重新施放：OD 结束后仍保留进入时的 EXTRA 回合
        MutableBattleState odSeed = afterChainedExtra.state().toMutable();
        odSeed.setOdGauge(100.0);
        TurnResult afterPreOd = sim.stepTurn(
                ctx, odSeed.freeze(), new TurnDecision(1, List.of(), List.of(), 0));
        assertEquals(TurnKind.EXTRA, afterPreOd.state().turnKind(),
                "在 EXTRA 回合开启前置 OD 结束后，进入时的追加回合掩码不应被吞掉");
        assertEquals(1, afterPreOd.state().extraTurnMask());

        // 在剩余的 EXTRA 回合内不再施放 AdditionalTurn -> 推进回 NORMAL
        TurnResult backToNormal = sim.stepTurn(ctx, afterPreOd.state(), TurnDecision.empty());
        assertEquals(TurnKind.NORMAL, backToNormal.state().turnKind());
        assertEquals(0, backToNormal.state().extraTurnMask());
    }

    @Test
    void pointUpByHitGrantsMaxTierOdRiseBonusOnAttackHits() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        CompiledPassive driveEarringPlus6 = data.accessories().stream()
                .filter(a -> a.id() == 5021003)
                .findFirst()
                .orElseThrow()
                .randomPassives().stream()
                .filter(p -> p.id() == 57005203)
                .findFirst()
                .orElseThrow();
        CompiledSkill tenHitSkill = attackSkill(9060, "TenHit", 1, 10, AttackVariant.STANDARD);

        List<PartyMember> baseParty = List.of(
                member(0, "", "Light", List.of("Light"), List.of(
                        new SkillLoadout(tenHitSkill, 10, -1)), List.of()));
        List<PartyMember> earringParty = List.of(
                member(0, "", "Light", List.of("Light"), List.of(
                        new SkillLoadout(tenHitSkill, 10, -1)), List.of(driveEarringPlus6)));
        BattleContext baseCtx = context(baseParty, SynchroConfig.NONE, catalog);
        BattleContext earringCtx = context(earringParty, SynchroConfig.NONE, catalog);
        BattleSimulator sim = new BattleSimulator();

        // 直接应用 57005203 部位，校验以最高档位 0.15 写入 15.0 百分点 OD 上升量加成
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(statusEngine);
        MutableBattleState checkState = sim.initialState(earringCtx).toMutable();
        applier.applyPart(
                earringCtx,
                checkState,
                new EffectSource(0, driveEarringPlus6.id(), 1, 0, EffectTiming.ON_PLAYER_TURN_START, true),
                driveEarringPlus6.parts().getFirst(),
                new ArrayList<>());
        ModifierSnapshot mods = statusEngine.modifiersFor(
                earringCtx,
                checkState,
                0,
                new AttackProfile(
                        tenHitSkill.id(), "Slash", List.of("Light"), 10, false,
                        BattleRuntimeState.ENEMY_TARGET_INDEX));
        assertEquals(15.0, mods.odRiseBonus(), 1e-9, "57005203 应提供最高档位 +15% OD 上升量加成");

        // 完整回合执行：10 hit 技能在 +15% 下每 hit OD 为 floor2(2.5 * 1.15) = 2.87，共 28.7（基准为 25.0）
        TurnResult baseResult = sim.stepTurn(
                baseCtx,
                sim.initialState(baseCtx),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, tenHitSkill.id(), -1)), 0));
        TurnResult earringResult = sim.stepTurn(
                earringCtx,
                sim.initialState(earringCtx),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, tenHitSkill.id(), -1)), 0));
        assertEquals(25.0, baseResult.state().odGauge(), 1e-9);
        assertEquals(28.7, earringResult.state().odGauge(), 1e-9,
                "57005203（DRIVE 耳环 +6）应在 10 hit 技能攻击时给予 +15% OD 上升量加成");

        // 兼容性断言：DefaultStatusEngine 直接识别 OverDrivePointUpByHit 类型
        SpecialStatusIr aliasStatus = new SpecialStatusIr(
                990038, 38, "SpecialStatus.OverDrivePointUpByHit", "OverDrivePointUpByHit",
                "None", "Buff", "OverDrivePointPerHitUp", true, false, false, false, false, false);
        StatusCatalog aliasCatalog = StatusCatalog.from(List.of(aliasStatus));
        BattleContext aliasCtx = context(baseParty, SynchroConfig.NONE, aliasCatalog);
        MutableBattleState aliasState = new MutableBattleState(aliasCtx);
        aliasState.addStatus(aliasStatus.id(), 15.0, 1, 0, 0, true, EffectExitCond.PLAYER_TURN_END);
        ModifierSnapshot aliasMods = statusEngine.modifiersFor(
                aliasCtx,
                aliasState,
                0,
                new AttackProfile(
                        tenHitSkill.id(), "Slash", List.of("Light"), 10, false,
                        BattleRuntimeState.ENEMY_TARGET_INDEX));
        assertEquals(15.0, aliasMods.odRiseBonus(), 1e-9,
                "DefaultStatusEngine 应兼容识别 OverDrivePointUpByHit 类型");
    }

    @Test
    void quickOdEarringWorksForOneAndTenHitsAndDoesNotDoubleCountDriveEarringPassive() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        CompiledPassive driveEarringPlus6 = data.accessories().stream()
                .filter(a -> a.id() == 5021003)
                .findFirst()
                .orElseThrow()
                .randomPassives().stream()
                .filter(p -> p.id() == 57005203)
                .findFirst()
                .orElseThrow();
        CompiledSkill oneHitSkill = attackSkill(9061, "OneHit", 1, 1, AttackVariant.STANDARD);
        CompiledSkill tenHitSkill = attackSkill(9062, "TenHit", 1, 10, AttackVariant.STANDARD);

        EquipmentConfig quickOd = new EquipmentConfig(false, false, false, 0, 15.0, false);
        List<PartyMember> quickOnlyParty = List.of(new PartyMember(
                0, "char-0", 1000, "Attacker", "Light", "Slash",
                defaultStats(),
                List.of(new SkillLoadout(oneHitSkill, 10, -1), new SkillLoadout(tenHitSkill, 10, -1)),
                List.of(),
                quickOd, 3, 0, "", List.of("Light")));
        List<PartyMember> quickAndPassiveParty = List.of(new PartyMember(
                0, "char-0", 1000, "Attacker", "Light", "Slash",
                defaultStats(),
                List.of(new SkillLoadout(oneHitSkill, 10, -1), new SkillLoadout(tenHitSkill, 10, -1)),
                List.of(driveEarringPlus6),
                quickOd, 3, 0, "", List.of("Light")));

        BattleContext quickCtx = context(quickOnlyParty, SynchroConfig.NONE, catalog);
        BattleContext bothCtx = context(quickAndPassiveParty, SynchroConfig.NONE, catalog);
        BattleSimulator sim = new BattleSimulator();

        // 1-hit：earringBonus = +5%，OD = floor2(2.5 * 1.05) = 2.62
        TurnResult oneHitRes = sim.stepTurn(
                quickCtx,
                sim.initialState(quickCtx),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, oneHitSkill.id(), -1)), 0));
        assertEquals(2.62, oneHitRes.state().odGauge(), 1e-9,
                "odEarringPercent=15.0 在 1 hit 时应给予 +5% OD 上升量（2.62）");

        // 10-hit：earringBonus = +15%，OD = 10 * floor2(2.5 * 1.15) = 28.7
        TurnResult tenHitRes = sim.stepTurn(
                quickCtx,
                sim.initialState(quickCtx),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, tenHitSkill.id(), -1)), 0));
        assertEquals(28.7, tenHitRes.state().odGauge(), 1e-9,
                "odEarringPercent=15.0 在 10 hit 时应给予 +15% OD 上升量（28.7）");

        // 同时挂载 57005203 被动与快捷 odEarringPercent=15.0 时，不得重复叠加为 32.5
        TurnResult bothRes = sim.stepTurn(
                bothCtx,
                sim.initialState(bothCtx),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, tenHitSkill.id(), -1)), 0));
        assertEquals(28.7, bothRes.state().odGauge(), 1e-9,
                "快捷 odEarringPercent > 0 时必须跳过 DRIVE 耳环被动 OverDrivePointUpByHit，防双算");

        // 直接注入 OverDrivePointUpByHit 状态时，DefaultStatusEngine 也必须跳过累加
        SpecialStatusIr aliasStatus = new SpecialStatusIr(
                990038, 38, "SpecialStatus.OverDrivePointUpByHit", "OverDrivePointUpByHit",
                "None", "Buff", "OverDrivePointPerHitUp", true, false, false, false, false, false);
        StatusCatalog aliasCatalog = StatusCatalog.from(List.of(aliasStatus));
        BattleContext aliasCtx = context(quickOnlyParty, SynchroConfig.NONE, aliasCatalog);
        MutableBattleState aliasState = new MutableBattleState(aliasCtx);
        aliasState.addStatus(aliasStatus.id(), 15.0, 1, 0, 0, true, EffectExitCond.PLAYER_TURN_END);
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        ModifierSnapshot aliasMods = statusEngine.modifiersFor(
                aliasCtx,
                aliasState,
                0,
                new AttackProfile(
                        tenHitSkill.id(), "Slash", List.of("Light"), 10, false,
                        BattleRuntimeState.ENEMY_TARGET_INDEX));
        assertEquals(0.0, aliasMods.odRiseBonus(), 1e-9,
                "快捷 odEarringPercent > 0 时 DefaultStatusEngine 必须跳过 OverDrivePointUpByHit");
    }

    @Test
    void breakNecklaceAddsTenPercentBreakRateBonus() {
        CompiledSkill drSkill = attackSkillWithDr(9063, "BreakNecklaceSkill", 1, 1, 1.0);
        EquipmentConfig normalEquip = new EquipmentConfig(false, false, false, 0, 0.0, false);
        EquipmentConfig necklaceEquip = new EquipmentConfig(false, false, false, 0, 0.0, true);
        PartyMember normalMember = new PartyMember(
                0, "char-0", 1000, "Attacker", "Light", "Slash",
                defaultStats(), List.of(new SkillLoadout(drSkill, 10, -1)), List.of(),
                normalEquip, 3, 0, "", List.of("Light"));
        PartyMember necklaceMember = new PartyMember(
                0, "char-0", 1000, "Attacker", "Light", "Slash",
                defaultStats(), List.of(new SkillLoadout(drSkill, 10, -1)), List.of(),
                necklaceEquip, 3, 0, "", List.of("Light"));

        BattleContext dummy = BattleContext.dummy(BattleMode.NORMAL, 10, 0.0, 1_000_000_000.0);
        EnemySetup enemy = new EnemySetup(
                "boss", 100, 1.0, 1, 1, 100.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 0L, "", false)),
                List.of(new EnemyBarIr("hp", 1_000_000_000L, "", false)),
                null, 1.0, 10.0, 1, 100);
        BattleContext normalCtx = new BattleContext(
                BattleMode.NORMAL, dummy.config(), List.of(normalMember), enemy, List.of(),
                StatusCatalog.empty(), 10, Map.of(), SynchroConfig.NONE);
        BattleContext necklaceCtx = new BattleContext(
                BattleMode.NORMAL, dummy.config(), List.of(necklaceMember), enemy, List.of(),
                StatusCatalog.empty(), 10, Map.of(), SynchroConfig.NONE);
        BattleSimulator sim = new BattleSimulator();

        MutableBattleState normalState = sim.initialState(normalCtx).toMutable();
        normalState.setSp(0, 10);
        normalState.setBroken(true);
        sim.actionResolver().resolve(normalCtx, normalState, new ActionChoice(0, drSkill.id(), -1), new ArrayList<>());

        MutableBattleState necklaceState = sim.initialState(necklaceCtx).toMutable();
        necklaceState.setSp(0, 10);
        necklaceState.setBroken(true);
        sim.actionResolver().resolve(necklaceCtx, necklaceState, new ActionChoice(0, drSkill.id(), -1), new ArrayList<>());

        assertEquals(2.0, normalState.breakRate(), 1e-9);
        assertEquals(2.1, necklaceState.breakRate(), 1e-9,
                "破坏项链开启后破坏率增长应额外 +10%（1.0 -> 2.1，而非 2.0）");
    }

    @Test
    void tokenScaledAllyAllSkillReadsCasterTokensAndConsumesAllAfterEffects() {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        CompiledSkillPart healByTokenPart = new CompiledSkillPart(
                "MuOhshimaSkill54_HealSp",
                new EffectPrimitive.ModifySp("HealSpByToken", SpModifyMode.HEAL_BY_TOKEN, false),
                TargetType.ALLY_ALL,
                "",
                List.of(),
                List.of(1.0, 1.0),
                List.of(30.0, 0.0),
                List.of(),
                0,
                0,
                new PartMultipliers(0.0, 0.0, 0.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        CompiledSkillPart attackUpByTokenPart = new CompiledSkillPart(
                "MuOhshimaSkill54_AttackUp",
                new EffectPrimitive.AttackModifier("AttackUpByToken", AttackModMode.ATTACK_UP_BY_TOKEN, false),
                TargetType.ALLY_ALL,
                "",
                List.of(),
                List.of(0.10, 0.10),
                List.of(0.0, 0.0),
                List.of(),
                0,
                0,
                new PartMultipliers(0.0, 0.0, 0.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(
                        false, "", EffectLimitType.NONE, EffectExitCond.PLAYER_TURN_END, List.of(1)));
        CompiledSkill consumeAllTokenSkill = new CompiledSkill(
                9070,
                "MuOhshimaSkill54",
                new LocalizedText("", "", ""),
                new LocalizedText("", "", ""),
                0,
                TargetType.ALLY_ALL,
                ConsumeType.TOKEN,
                -1,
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
                List.of(),
                List.of(),
                List.of(healByTokenPart, attackUpByTokenPart));

        List<PartyMember> party = List.of(
                member(0, "", "Light", List.of("Light"), List.of(), List.of()),
                member(1, "", "Light", List.of("Light"), List.of(), List.of()),
                member(2, "", "Light", List.of("Light"), List.of(), List.of()),
                member(3, "", "Light", List.of("Light"), List.of(
                        new SkillLoadout(consumeAllTokenSkill, 10, -1)), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, catalog);
        BattleSimulator sim = new BattleSimulator();
        MutableBattleState st = sim.initialState(ctx).toMutable();
        // 将施法者 m3 换入前排（order: [0, 1, 3, 2]），仅 m3 持有 10 层 Token，其余成员为 0 层。
        st.setOrder(0, 0);
        st.setOrder(1, 1);
        st.setOrder(2, 3);
        st.setOrder(3, 2);
        st.setToken(0, 0);
        st.setToken(1, 0);
        st.setToken(2, 0);
        st.setToken(3, 10);
        st.setSp(0, 5);
        st.setSp(1, 25);
        st.setSp(2, 0);
        st.setSp(3, 10);

        ActionOutcome outcome = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(3, consumeAllTokenSkill.id(), -1), new ArrayList<>());
        assertTrue(outcome.valid());
        // 全部成员按施法者 10 层 Token 回复 SP，且上限按部位值 30 夹紧。
        assertEquals(15, st.sp(0));
        assertEquals(30, st.sp(1));
        assertEquals(10, st.sp(2));
        assertEquals(20, st.sp(3));
        // 全部成员获得 10 倍 AttackUp（10% * 100 * 10 = 100.0）。
        for (int memberIdx = 0; memberIdx < 4; memberIdx++) {
            double attackUpSum = 0.0;
            for (int i = 0; i < st.statusCount(); i++) {
                if (st.statusTarget(i) == memberIdx
                        && catalog.findById(st.statusId(i))
                                .map(s -> "AttackUp".equals(s.type()))
                                .orElse(false)) {
                    attackUpSum += st.statusValue(i);
                }
            }
            assertEquals(100.0, attackUpSum, 1e-9, "成员 " + memberIdx + " 应获得 10× AttackUp");
        }
        // 全量消耗 Token 型技能在结算完成后清空施法者 Token。
        assertEquals(0, st.token(3), "技能结算后施法者 Token 应被清零");

        // 施法者 Token 为 0 时仍允许施放，但应跳过 ATTACK_UP_BY_TOKEN 且不回复 SP。
        MutableBattleState zeroState = sim.initialState(ctx).toMutable();
        zeroState.setOrder(0, 0);
        zeroState.setOrder(1, 1);
        zeroState.setOrder(2, 3);
        zeroState.setOrder(3, 2);
        zeroState.setToken(0, 5);
        zeroState.setToken(1, 5);
        zeroState.setToken(3, 0);
        zeroState.setSp(0, 5);
        zeroState.setSp(3, 5);

        assertTrue(sim.actionResolver().validate(
                ctx, zeroState, new ActionChoice(3, consumeAllTokenSkill.id(), -1)).isEmpty(),
                "Token 为 0 时全量消耗型技能仍应允许施放");
        ActionOutcome zeroOutcome = sim.actionResolver().resolve(
                ctx, zeroState, new ActionChoice(3, consumeAllTokenSkill.id(), -1), new ArrayList<>());
        assertTrue(zeroOutcome.valid());
        assertEquals(5, zeroState.sp(0), "施法者 Token 为 0 时不应回复队友 SP");
        assertEquals(5, zeroState.sp(3), "施法者 Token 为 0 时不应回复自身 SP");
        for (int i = 0; i < zeroState.statusCount(); i++) {
            assertFalse(catalog.findById(zeroState.statusId(i))
                    .map(s -> "AttackUp".equals(s.type()))
                    .orElse(false),
                    "施法者 Token 为 0 时不应施加 AttackUp");
        }
    }

    @Test
    void pointUpByTokenAndRateUpPerTokenReadCasterTokens() {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        List<PartyMember> party = List.of(
                member(0, "", "Light", List.of("Light"), List.of(), List.of()),
                member(1, "", "Light", List.of("Light"), List.of(), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, catalog);
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(statusEngine);
        MutableBattleState st = new MutableBattleState(ctx);
        // 施法者 m1 持有 4 层 Token，目标 m0 持有 0 层 Token。
        st.setToken(0, 0);
        st.setToken(1, 4);
        st.setOdGauge(0.0);

        EffectSource source = new EffectSource(1, 9071, 1, 0, EffectTiming.NONE, false);
        CompiledSkillPart odPart = new CompiledSkillPart(
                "OdByToken",
                new EffectPrimitive.ModifyOverDrive("OverDrivePointUpByToken", OdModifyMode.POINT_UP_BY_TOKEN, false),
                TargetType.ALLY_SINGLE,
                "",
                List.of(),
                List.of(0.05, 0.05),
                List.of(0.0, 0.0),
                List.of(),
                0,
                0,
                new PartMultipliers(0.0, 0.0, 0.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        applier.applyPart(ctx, st, source, odPart, new ArrayList<>());
        assertEquals(20.0, st.odGauge(), 1e-9, "POINT_UP_BY_TOKEN 应读取施法者 Token（4 * 5 = 20）");

        CompiledSkillPart drPart = new CompiledSkillPart(
                "DrPerToken",
                new EffectPrimitive.DestructionRateModifier("DamageRateUpPerToken", DestructionModMode.RATE_UP_PER_TOKEN, false),
                TargetType.ALLY_SINGLE,
                "",
                List.of(),
                List.of(0.20, 0.20),
                List.of(0.0, 0.0),
                List.of(),
                0,
                0,
                new PartMultipliers(0.0, 0.0, 0.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(
                        false, "", EffectLimitType.NONE, EffectExitCond.PLAYER_TURN_END, List.of(1)));
        applier.applyPart(ctx, st, source, drPart, new ArrayList<>());
        double drSum = 0.0;
        for (int i = 0; i < st.statusCount(); i++) {
            if (st.statusTarget(i) == 0
                    && catalog.findById(st.statusId(i))
                            .map(s -> "DamageRateUp".equals(s.type()))
                            .orElse(false)) {
                drSum += st.statusValue(i);
            }
        }
        assertEquals(80.0, drSum, 1e-9, "RATE_UP_PER_TOKEN 应读取施法者 Token（4 * 20 = 80）");
    }

    @Test
    void enemyTurnSummonFollowsInitialPhaseGroupAndStopsWhenFull() {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        EnemySetup minionA = new EnemySetup(
                "minion_a", 100, 1.0, 1, 1, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 100_000L, "minion_a", false)),
                List.of(new EnemyBarIr("hp", 500_000L, "minion_a", false)),
                null, 1.0, 3.0, 1, 100);
        EnemySetup minionB = new EnemySetup(
                "minion_b", 100, 1.0, 1, 1, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 100_000L, "minion_b", false)),
                List.of(new EnemyBarIr("hp", 500_000L, "minion_b", false)),
                null, 1.0, 3.0, 1, 100);

        CompiledSkill preemptiveSummonSkill = summonSkill(9101, "PreemptiveSummonA", "minion_a", false, null);
        CompiledSkill otherPhaseSummonSkill = summonSkill(9102, "OtherPhaseSummonB", "minion_b", true, null);
        CompiledSkillPart ignoredSelfBuff = new CompiledSkillPart(
                "IgnoredSelfAttackUp",
                new EffectPrimitive.AttackModifier("AttackUp", AttackModMode.ATTACK_UP, false),
                TargetType.SELF,
                "",
                List.of(),
                List.of(0.5, 0.5),
                List.of(0.0, 0.0),
                List.of(),
                0,
                0,
                new PartMultipliers(0.0, 0.0, 0.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(
                        false, "", EffectLimitType.NONE, EffectExitCond.PLAYER_TURN_END, List.of(1)));
        CompiledSkill turnSummonSkill = summonSkill(9103, "TurnSummonA", "minion_a", true, ignoredSelfBuff);

        EnemyPatternEntryIr preemptiveEntry = new EnemyPatternEntryIr(
                1, "phase_a", 1, true, false, 100, "EnemyCount()<3", List.of(preemptiveSummonSkill.id()));
        // 将非初始 phaseGroup 的召唤条目放在前面，验证会被跳过而不会召唤 minion_b
        EnemyPatternEntryIr otherPhaseEntry = new EnemyPatternEntryIr(
                2, "phase_b", 2, false, false, 100, "EnemyCount()<3", List.of(otherPhaseSummonSkill.id()));
        EnemyPatternEntryIr turnSummonEntry = new EnemyPatternEntryIr(
                3, "phase_a", 3, false, false, 100, "EnemyCount()<3", List.of(turnSummonSkill.id()));

        EnemySetup boss = new EnemySetup(
                "boss", 100, 1.0, 1, 1, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 1_000_000L, "boss", false)),
                List.of(new EnemyBarIr("hp", 10_000_000L, "boss", false)),
                null, 1.0, 3.0, 1, 100,
                List.of(preemptiveSummonSkill, otherPhaseSummonSkill, turnSummonSkill),
                List.of(preemptiveEntry, otherPhaseEntry, turnSummonEntry));

        BattleContext dummy = BattleContext.dummy(BattleMode.NORMAL, 10, 1_000_000.0, 10_000_000.0);
        List<PartyMember> party = List.of(
                member(0, "", "Light", List.of("Light"), List.of(), List.of()));
        BattleContext ctx = new BattleContext(
                BattleMode.NORMAL,
                dummy.config(),
                party,
                boss,
                List.of(),
                catalog,
                10,
                Map.of("minion_a", minionA, "minion_b", minionB),
                SynchroConfig.NONE);

        BattleSimulator sim = new BattleSimulator();
        BattleRuntimeState init = sim.initialState(ctx);
        // 开战先制召唤第 1 只子体，存活数从 1 -> 2
        assertEquals(2, init.aliveEnemyCount(), "开战先制应召唤第 1 只子体");
        assertEquals("minion_a", init.enemyLabel(1));
        assertEquals(0, init.statusCount());

        // 首个敌方回合应跳过 phase_b 并执行 phase_a 的 SUMMON 部位，召唤第 2 只子体（2 -> 3）
        TurnResult afterTurn1 = sim.stepTurn(ctx, init, TurnDecision.empty());
        assertEquals(3, afterTurn1.state().aliveEnemyCount(), "首个敌方回合应召唤第 2 只子体");
        assertEquals("minion_a", afterTurn1.state().enemyLabel(1));
        assertEquals("minion_a", afterTurn1.state().enemyLabel(2));
        assertEquals(1, afterTurn1.state().statusCount(), "V2 完整敌方回合应同时结算同技能中的自身增益部位");
        assertTrue(afterTurn1.log().stream().anyMatch(
                entry -> entry instanceof TurnEventLog ev && "ENEMY_SUMMON".equals(ev.phase())),
                "敌方回合执行召唤后应记录 ENEMY_SUMMON 事件");

        // 存活数达到 3 后再次经过敌方回合，条件 EnemyCount()<3 不成立，不再召唤也不再记录 ENEMY_SUMMON
        TurnResult afterTurn2 = sim.stepTurn(ctx, afterTurn1.state(), TurnDecision.empty());
        assertEquals(3, afterTurn2.state().aliveEnemyCount(), "存活数达到 3 时应停止召唤");
        assertEquals("minion_a", afterTurn2.state().enemyLabel(1));
        assertEquals("minion_a", afterTurn2.state().enemyLabel(2));
        assertFalse(afterTurn2.log().stream().anyMatch(
                entry -> entry instanceof TurnEventLog ev && "ENEMY_SUMMON".equals(ev.phase())),
                "条件不满足时不应记录 ENEMY_SUMMON 事件");
    }

    private static CompiledSkill summonSkill(
            int id, String label, String summonLabel, boolean inPreEffects, CompiledSkillPart extraPart) {
        CompiledSkillPart summonPart = new CompiledSkillPart(
                label + "_Summon",
                new EffectPrimitive.EnemyShieldAndSummon("SummonEnemy", EnemyGimmickMode.SUMMON),
                TargetType.SELF,
                "",
                List.of(),
                List.of(0.0, 0.0),
                List.of(0.0, 0.0),
                List.of(),
                0,
                0,
                new PartMultipliers(0.0, 0.0, 0.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()),
                List.of(),
                List.of(summonLabel));
        List<CompiledSkillPart> pre = inPreEffects
                ? (extraPart == null ? List.of(summonPart) : List.of(extraPart, summonPart))
                : List.of();
        List<CompiledSkillPart> post = inPreEffects ? List.of() : List.of(summonPart);
        return new CompiledSkill(
                id,
                label,
                new LocalizedText("", "", ""),
                new LocalizedText("", "", ""),
                0,
                TargetType.SELF,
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
                pre,
                List.of(),
                post);
    }

    private static CompiledSkill additionalTurnSkill(int id, String label) {
        CompiledSkillPart extraPart = new CompiledSkillPart(
                label,
                new EffectPrimitive.AdditionalTurnEffect("AdditionalTurn", ExtraTurnMode.ADDITIONAL_TURN, false),
                TargetType.SELF,
                "",
                List.of(),
                List.of(0.0, 0.0),
                List.of(0.0, 0.0),
                List.of(),
                0,
                0,
                new PartMultipliers(0.0, 0.0, 0.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(
                        false, "", EffectLimitType.NONE, EffectExitCond.PLAYER_TURN_END, List.of(1)));
        return new CompiledSkill(
                id,
                label,
                new LocalizedText("", "", ""),
                new LocalizedText("", "", ""),
                0,
                TargetType.SELF,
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
                List.of(),
                List.of(),
                List.of(extraPart));
    }

    private static CompiledSkill advAttackSkill(int id, String label, int spCost) {
        CompiledSkill base = attackSkill(id, label, spCost, 1, AttackVariant.STANDARD);
        return new CompiledSkill(
                base.id(),
                base.label(),
                base.name(),
                base.description(),
                base.hitCount(),
                base.targetType(),
                base.consumeType(),
                base.spCost(),
                base.maxLevel(),
                base.intervalTurn(),
                base.restricted(),
                true,
                base.useCountByRank(),
                base.costModifier(),
                base.cond(),
                base.iucCond(),
                base.cardForm(),
                base.skillHits(),
                base.preEffects(),
                base.attackParts(),
                base.postEffects());
    }

    private static CompiledSkill zeroCostHealSpSkill(int id, String label, double healAmount) {
        CompiledSkillPart healSpPart = new CompiledSkillPart(
                label + "_HealSp",
                new EffectPrimitive.ModifySp("HealSp", SpModifyMode.HEAL, false),
                TargetType.SELF,
                "",
                List.of(),
                List.of(healAmount, healAmount),
                List.of(0.0, 0.0),
                List.of(),
                0,
                0,
                new PartMultipliers(0.0, 0.0, 0.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        return new CompiledSkill(
                id,
                label,
                new LocalizedText("", "", ""),
                new LocalizedText("", "", ""),
                0,
                TargetType.SELF,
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
                List.of(),
                List.of(),
                List.of(healSpPart));
    }

    private static BattleContext contextWithOdRate(List<PartyMember> party, int odRate) {
        BattleContext dummy = BattleContext.dummy(BattleMode.NORMAL, 20, 1_000_000.0, 100_000_000.0);
        EnemySetup enemy = new EnemySetup(
                "boss", 100, 1.0, 1, 1, 100.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 1_000_000L, "", false)),
                List.of(new EnemyBarIr("hp", 100_000_000L, "", false)),
                null, 1.0, 3.0, 1, odRate);
        return new BattleContext(
                BattleMode.NORMAL, dummy.config(), party, enemy, List.of(),
                StatusCatalog.empty(), 20, Map.of(), SynchroConfig.NONE);
    }

    private static CompiledSkill attackSkillWithInterval(
            int id, String label, int spCost, int hitCount, int intervalTurn) {
        CompiledSkill base = attackSkill(id, label, spCost, hitCount, AttackVariant.STANDARD);
        return new CompiledSkill(
                base.id(),
                base.label(),
                base.name(),
                base.description(),
                base.hitCount(),
                base.targetType(),
                base.consumeType(),
                base.spCost(),
                base.maxLevel(),
                intervalTurn,
                base.restricted(),
                base.advSkill(),
                base.useCountByRank(),
                base.costModifier(),
                base.cond(),
                base.iucCond(),
                base.cardForm(),
                base.skillHits(),
                base.preEffects(),
                base.attackParts(),
                base.postEffects());
    }

    private static MemberStats defaultStats() {
        return new MemberStats(300, 300, 300, 300, 300, 300, 10_000, 10_000);
    }

    private static EquipmentConfig defaultEquipment() {
        return new EquipmentConfig(false, false, false, 0);
    }

    private static PartyMember member(
            int index,
            String team,
            String element,
            List<String> elements,
            List<SkillLoadout> skills,
            List<CompiledPassive> passives) {
        return new PartyMember(
                index,
                "char-" + index,
                1000 + index,
                "Attacker",
                element,
                "Slash",
                defaultStats(),
                skills,
                passives,
                defaultEquipment(),
                3,
                0,
                team,
                elements);
    }

    private static BattleContext context(
            List<PartyMember> party, SynchroConfig synchro, StatusCatalog catalog) {
        BattleContext dummy = BattleContext.dummy(BattleMode.NORMAL, 20, 1_000_000.0, 100_000_000.0);
        BattleConfigIr cfg = dummy.config();
        return new BattleContext(
                BattleMode.NORMAL,
                cfg,
                party,
                dummy.enemy(),
                List.of(),
                catalog,
                20,
                Map.of(),
                synchro);
    }

    private static CompiledSkill attackSkill(
            int id, String label, int spCost, int hitCount, AttackVariant variant) {
        return attackSkillWithDr(id, label, spCost, hitCount, 0.0, variant);
    }

    private static CompiledSkill attackSkillWithDr(
            int id, String label, int spCost, int hitCount, double dr) {
        return attackSkillWithDr(id, label, spCost, hitCount, dr, AttackVariant.STANDARD);
    }

    private static CompiledSkill attackSkillWithDr(
            int id, String label, int spCost, int hitCount, double dr, AttackVariant variant) {
        List<CompiledHit> hits = new ArrayList<>(hitCount);
        for (int i = 0; i < hitCount; i++) {
            hits.add(new CompiledHit(i + 1, HitPhase.MAIN, 1.0 / hitCount));
        }
        CompiledSkillPart attackPart = new CompiledSkillPart(
                label,
                new EffectPrimitive.SkillAttack(variant.name(), variant),
                TargetType.SINGLE,
                "Slash",
                List.of("Light"),
                List.of(1000.0, 2000.0),
                List.of(0.0, 0.0),
                List.of(),
                0,
                100,
                new PartMultipliers(1.0, 1.0, dr),
                new StatWeights(1, 0, 1, 0, 0, 0),
                List.of(),
                hits,
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        return new CompiledSkill(
                id,
                label,
                new LocalizedText("", "", ""),
                new LocalizedText("", "", ""),
                hitCount,
                TargetType.SINGLE,
                ConsumeType.SP,
                spCost,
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

    private static CompiledSkillPart gaugePart(String key, double power) {
        return new CompiledSkillPart(
                "Test_" + key,
                new EffectPrimitive.ResourceGaugeBuff(key, key),
                TargetType.SELF,
                "",
                List.of(),
                List.of(power, 0.0),
                List.of(0.0, 0.0),
                List.of(),
                0,
                0,
                new PartMultipliers(0.0, 0.0, 0.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.ETERNAL, List.of()));
    }

    // ------------------------------------------------------------------
    // V2-P3 Wave 2B：鬼神、总攻击、ActionDslContext、技能形态覆盖、异常限制与破盾计数
    // ------------------------------------------------------------------

    @Test
    void ogreModeModifiersSoloChainAndMindEyeAndSpCost() throws Exception {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        CompiledSkill regularSkill = attackSkill(9001, "RegularSp", 6, 1, AttackVariant.STANDARD);
        CompiledSkill bySpSkill = attackSkill(9002, "BySp", 6, 1, AttackVariant.BY_SP);
        List<PartyMember> party = List.of(member(0, "31A", "Light", List.of("Light"), List.of(
                new SkillLoadout(regularSkill, 10, -1),
                new SkillLoadout(bySpSkill, 10, -1)), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, catalog);
        BattleSimulator sim = new BattleSimulator();
        DefaultActionResolver resolver = (DefaultActionResolver) sim.actionResolver();

        // SP 消耗：常规 SP 技能归零，BY_SP 不豁免
        MutableBattleState spState = sim.initialState(ctx).toMutable();
        spState.setSp(0, 5);
        assertTrue(sim.actionResolver().validate(ctx, spState, new ActionChoice(0, 9001, -1)).isPresent());
        spState.setOgreMode(0, true);
        assertTrue(sim.actionResolver().validate(ctx, spState, new ActionChoice(0, 9001, -1)).isEmpty(),
                "鬼神状态下常规 SP 技能 SP 消耗应归零");
        ActionOutcome regularOutcome = sim.actionResolver().resolve(
                ctx, spState, new ActionChoice(0, 9001, -1), new ArrayList<>());
        assertTrue(regularOutcome.valid());
        assertEquals(5, spState.sp(0), "鬼神状态下释放常规 SP 技能不消耗 SP");

        spState.setSp(0, 5);
        assertTrue(sim.actionResolver().validate(ctx, spState, new ActionChoice(0, 9002, -1)).isPresent(),
                "鬼神状态下 BY_SP 技能不豁免 SP 检查");
        spState.setSp(0, 10);
        assertTrue(sim.actionResolver().resolve(ctx, spState, new ActionChoice(0, 9002, -1), new ArrayList<>()).valid());
        assertEquals(4, spState.sp(0), "BY_SP 技能在鬼神状态下仍按原消耗扣减 SP（10 -> 4），不按 0 消耗处理");

        // 单独发动连击与心眼：直接断言 modifiersFor 返回的 ModifierSnapshot
        Method modifiersMethod = DefaultActionResolver.class.getDeclaredMethod(
                "modifiersFor", BattleContext.class, MutableBattleState.class, int.class, AttackProfile.class);
        modifiersMethod.setAccessible(true);
        AttackProfile profile = new AttackProfile(-1, "Slash", List.of("Light"), 1, true, -1);
        int funnelId = catalog.findByLabel("SpecialStatus.Funnel").orElseThrow().id();
        int mindEyeId = catalog.findByLabel("SpecialStatus.MindEye").orElseThrow().id();

        MutableBattleState plain = sim.initialState(ctx).toMutable();
        ModifierSnapshot baseSnap = invokeModifiers(modifiersMethod, resolver, ctx, plain, 0, profile);
        assertEquals(0, baseSnap.bigChain());
        assertFalse(baseSnap.mindEye());

        MutableBattleState ogreSolo = sim.initialState(ctx).toMutable();
        ogreSolo.setOgreMode(0, true);
        ModifierSnapshot soloSnap = invokeModifiers(modifiersMethod, resolver, ctx, ogreSolo, 0, profile);
        assertEquals(3, soloSnap.bigChain(), "鬼神单独发动应提供 3 段大连击（25% × 3）");
        assertEquals(0, soloSnap.superChain());
        assertEquals(0, soloSnap.midChain());
        assertEquals(0, soloSnap.smallChain());
        assertTrue(soloSnap.mindEye(), "鬼神单独发动应提供心眼");
        assertEquals(120.0, soloSnap.mindEyeBonus(), 1e-9, "鬼神单独发动心眼强度应为 +120%");

        // 主动弱连击（2×0.25=0.50 < 0.75）被替换为 3 大连击，被动连击保留
        MutableBattleState weakFunnel = sim.initialState(ctx).toMutable();
        weakFunnel.setOgreMode(0, true);
        weakFunnel.addStatus(funnelId, DefaultStatusEngine.encodeFunnelValue(2, 0.25), 5, 0, 0, false, EffectExitCond.NONE);
        weakFunnel.addStatus(funnelId, 1.0, 5, 0, 0, true, EffectExitCond.NONE);
        ModifierSnapshot weakSnap = invokeModifiers(modifiersMethod, resolver, ctx, weakFunnel, 0, profile);
        assertEquals(3, weakSnap.bigChain(), "弱主动连击应被替换为 3 段大连击而非叠加");
        assertEquals(0, weakSnap.superChain());
        assertEquals(1, weakSnap.smallChain(), "被动连击应完整保留");

        // 更强主动连击（2×0.50=1.00 > 0.75）保留不替换
        MutableBattleState strongFunnel = sim.initialState(ctx).toMutable();
        strongFunnel.setOgreMode(0, true);
        strongFunnel.addStatus(funnelId, DefaultStatusEngine.encodeFunnelValue(2, 0.50), 5, 0, 0, false, EffectExitCond.NONE);
        ModifierSnapshot strongSnap = invokeModifiers(modifiersMethod, resolver, ctx, strongFunnel, 0, profile);
        assertEquals(2, strongSnap.superChain(), "更强的主动超大连击应保留");
        assertEquals(0, strongSnap.bigChain(), "主动强度 >=0.75 时不再追加 3 段大连击");

        // 心眼：已有更高主动心眼保留更高值，低于 120 时提升到 120
        MutableBattleState higherMindEye = sim.initialState(ctx).toMutable();
        higherMindEye.setOgreMode(0, true);
        higherMindEye.addStatus(mindEyeId, 150.0, 5, 0, 0, false, EffectExitCond.NONE);
        ModifierSnapshot higherMeSnap = invokeModifiers(modifiersMethod, resolver, ctx, higherMindEye, 0, profile);
        assertTrue(higherMeSnap.mindEye());
        assertEquals(150.0, higherMeSnap.mindEyeBonus(), 1e-9, "已有更强心眼应保留 150% 而非降为 120%");

        MutableBattleState lowerMindEye = sim.initialState(ctx).toMutable();
        lowerMindEye.setOgreMode(0, true);
        lowerMindEye.addStatus(mindEyeId, 80.0, 5, 0, 0, false, EffectExitCond.NONE);
        ModifierSnapshot lowerMeSnap = invokeModifiers(modifiersMethod, resolver, ctx, lowerMindEye, 0, profile);
        assertEquals(120.0, lowerMeSnap.mindEyeBonus(), 1e-9, "较弱心眼应补足至 +120%");
    }

    @Test
    void allOutAttackIgnoresBuffsAndAppliesPenCritAndFixedBreakRate() {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        List<PartyMember> party = List.of(member(0, "31A", "Fire", List.of("Fire"), List.of(), List.of()));
        BattleContext baseCtx = context(party, SynchroConfig.NONE, catalog);
        EnemySetup enemy = new EnemySetup(
                "allout-boss", 100, 1.0, 1, 1, 0.0,
                EnemyResistancesIr.fromRaw(Map.of("Fire", -50), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 50_000_000L, "", false)),
                List.of(new EnemyBarIr("hp", 500_000_000L, "", false)),
                null, 1.0, 3.0, 1, 0);
        BattleContext ctx = new BattleContext(
                BattleMode.NORMAL, baseCtx.config(), party, enemy, List.of(), catalog, 20, Map.of(), SynchroConfig.NONE);
        BattleSimulator sim = new BattleSimulator();
        DefaultActionResolver resolver = (DefaultActionResolver) sim.actionResolver();

        int attackUpId = catalog.findByLabel("SpecialStatus.AttackUp").orElseThrow().id();
        int mindEyeId = catalog.findByLabel("SpecialStatus.MindEye").orElseThrow().id();

        MutableBattleState plain = sim.initialState(ctx).toMutable();
        MutableBattleState buffed = sim.initialState(ctx).toMutable();
        buffed.addStatus(attackUpId, 300.0, 5, 0, 0, false, EffectExitCond.ETERNAL);
        buffed.addStatus(mindEyeId, 200.0, 5, 0, 0, false, EffectExitCond.ETERNAL);
        buffed.addStatus(catalog.findByLabel("SpecialStatus.Funnel").orElseThrow().id(),
                DefaultStatusEngine.encodeFunnelValue(3, 0.5), 5, 0, 0, false, EffectExitCond.NONE);

        double plainDamage = resolver.resolveAllOutAttack(ctx, plain, 0, new ArrayList<>());
        double buffedDamage = resolver.resolveAllOutAttack(ctx, buffed, 0, new ArrayList<>());
        assertTrue(plainDamage > 0.0, "总攻击贯通暴击应造成正伤害");
        assertEquals(plainDamage, buffedDamage, 1e-6, "总攻击必须使用空修正快照忽略所有我方 Buff/连击/心眼");

        // 固定 +100% 破坏率（不受普通攻击破坏率参数影响），并受上限约束
        MutableBattleState brState = sim.initialState(ctx).toMutable();
        brState.setEnemyBreakRate(0, 0.5);
        resolver.resolveAllOutAttack(ctx, brState, 0, new ArrayList<>());
        assertEquals(1.5, brState.enemyBreakRate(0), 1e-9, "总攻击应固定 +100% 破坏率（0.5 -> 1.5）");

        brState.setEnemyBreakRate(0, 2.8);
        resolver.resolveAllOutAttack(ctx, brState, 0, new ArrayList<>());
        assertEquals(3.0, brState.enemyBreakRate(0), 1e-9, "破坏率超过上限 3.0 时应按 Math.max(cap, currentBr) 封顶");

        MutableBattleState overrideCap = sim.initialState(ctx).toMutable();
        overrideCap.setEnemyBreakRate(0, 0.5);
        overrideCap.setMaxBreakRateOverride(1.2);
        resolver.resolveAllOutAttack(ctx, overrideCap, 0, new ArrayList<>());
        assertEquals(1.2, overrideCap.enemyBreakRate(0), 1e-9, "存在 maxBreakRateOverride 时优先作为上限");

        // 总攻击破盾累加 breakHitCounts 并累加 totalDamage
        MutableBattleState breakState = sim.initialState(ctx).toMutable();
        breakState.setEnemyDp(0, 1.0);
        double totalBefore = breakState.totalDamage();
        double dmg = resolver.resolveAllOutAttack(ctx, breakState, 0, new ArrayList<>());
        assertEquals(1, breakState.breakHitCount(0), "总攻击导致破盾时应累加 actor 的破盾计数");
        assertEquals(totalBefore + dmg, breakState.totalDamage(), 1e-6, "总攻击伤害应累加到 totalDamage");
        assertTrue(breakState.maxSingleDamage() >= dmg - 1e-6);
    }

    @Test
    void actionDslContextPassedToAttackShieldIgnoreEvaluation() {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        EnemySetup shieldedEnemy = new EnemySetup(
                "shielded-boss", 100, 1.0, 1, 1, 0.0,
                EnemyResistancesIr.fromRaw(Map.of("fire", -150), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 50_000_000L, "", false)),
                List.of(new EnemyBarIr("hp", 500_000_000L, "", false)),
                new ElementShieldIr(1.0, 0L, List.of("Ice")), 1.0, 3.0, 1, 0);

        // 攻击技能带条件性无视元素护盾前置部位：仅在攻击期 DSL 上下文（attackNormal=false、consumeSp=7、hitWeak、原生 Fire 弱点）满足时无视护盾
        String cond = "IsAttackNormal() == 0 && ConsumeSp() == 7 && IsHitWeak() == 1 && IsTargetWeakNatureElement(Fire)";
        CompiledSkillPart shieldIgnorePart = new CompiledSkillPart(
                "ignore-eshield",
                new EffectPrimitive.EnemyShieldAndSummon("IgnoreEShield", EnemyGimmickMode.IGNORE_ESHIELD_ELEMENT),
                TargetType.SELF, "", List.of(), List.of(), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), cond, "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        CompiledSkill skill7 = skillWithFireAttackAndPre(9201, "FirePierce7", 7, shieldIgnorePart);
        CompiledSkill skill8 = skillWithFireAttackAndPre(9202, "FirePierce8", 8, shieldIgnorePart);

        List<PartyMember> party = List.of(member(0, "31A", "Fire", List.of("Fire"), List.of(
                new SkillLoadout(skill7, 10, -1),
                new SkillLoadout(skill8, 10, -1)), List.of()));
        BattleContext ctx = new BattleContext(
                BattleMode.NORMAL, BattleContext.dummy(BattleMode.NORMAL, 20, 1.0, 1.0).config(),
                party, shieldedEnemy, List.of(), catalog, 20, Map.of(), SynchroConfig.NONE);
        BattleSimulator sim = new BattleSimulator();

        MutableBattleState matchState = sim.initialState(ctx).toMutable();
        matchState.setSp(0, 20);
        ActionOutcome matchOutcome = sim.actionResolver().resolve(
                ctx, matchState, new ActionChoice(0, 9201, -1), new ArrayList<>());
        assertTrue(matchOutcome.valid(), "技能应释放成功");
        assertEquals(13, matchState.sp(0), "实际消耗 SP 应为 7");
        assertTrue(matchOutcome.totalDamage() > 0.0,
                "ActionDslContext 的 ConsumeSp/hitWeak/targetWeakNatureElements 满足条件时应无视元素护盾，实际伤害=" + matchOutcome.totalDamage());

        MutableBattleState mismatchState = sim.initialState(ctx).toMutable();
        mismatchState.setSp(0, 20);
        ActionOutcome mismatchOutcome = sim.actionResolver().resolve(
                ctx, mismatchState, new ActionChoice(0, 9202, -1), new ArrayList<>());
        assertTrue(mismatchOutcome.valid());
        assertEquals(12, mismatchState.sp(0), "技能 8 应消耗 8 SP（剩余 12）");
        assertEquals(0.0, mismatchOutcome.totalDamage(), 1e-9,
                "ConsumeSp 实际为 8 不满足 ==7 时条件性无视护盾不生效，攻击被元素护盾完全阻挡");
    }

    @Test
    void runtimeSkillFormOverrideUsesOriginalSlotUsesAndCooldown() {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        CompiledSkill baseSkill = attackSkillWithInterval(8001, "BaseSkill", 6, 1, 2);
        CompiledSkill overrideSkill = attackSkill(8802, "OverrideSkill", 3, 1, AttackVariant.STANDARD);
        CompiledSkill branchOverride = attackSkill(8804, "BranchOverride", 2, 1, AttackVariant.STANDARD);
        CompiledSkill branchBase = skillWithPreBranch(8003, "BranchBase", 5, 1, branchOverride);
        CompiledSkill condOverride = withCond(attackSkill(8805, "CondOverride", 0, 1, AttackVariant.STANDARD), "Sp() >= 99");

        List<PartyMember> party = List.of(member(0, "31A", "Light", List.of("Light"), List.of(
                new SkillLoadout(baseSkill, 10, 2),
                new SkillLoadout(overrideSkill, 10, 5),
                new SkillLoadout(branchBase, 10, 2),
                new SkillLoadout(condOverride, 10, 5)), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, catalog);
        BattleSimulator sim = new BattleSimulator();

        // 1. 装备技能中的运行时覆盖：剩余次数与冷却始终联动基础技能槽位
        MutableBattleState st = sim.initialState(ctx).toMutable();
        st.setSp(0, 4);
        st.setSkillFormOverride(0, 8001, 8802);
        assertTrue(sim.actionResolver().validate(ctx, st, new ActionChoice(0, 8001, -1)).isEmpty(),
                "validate 应使用覆盖技能的 SP 消耗（3），基础技能消耗 6 在 SP=4 下不可用");

        List<com.hbr.planner.simulator.TurnLogEntry> logs = new ArrayList<>();
        ActionOutcome outcome = sim.actionResolver().resolve(ctx, st, new ActionChoice(0, 8001, -1), logs);
        assertTrue(outcome.valid());
        assertEquals(1, st.sp(0), "执行覆盖技能应按覆盖技能消耗 3 SP（4 -> 1）");
        assertEquals(1, st.skillUse(0, 0), "基础技能槽位 skillIndex=0 剩余次数应减 1");
        assertEquals(5, st.skillUse(0, 1), "覆盖技能自身槽位的剩余次数不应被扣减");
        assertEquals(2, st.skillCooldown(0, 0), "冷却应写入基础技能槽位且取基础技能 intervalTurn=2");
        assertEquals(0, st.skillCooldown(0, 1), "覆盖技能槽位不应被设置冷却");
        assertTrue(outcome.log() != null && "OverrideSkill".equals(outcome.log().note()),
                "日志 note 应使用覆盖技能标签，实际=" + (outcome.log() == null ? "null" : outcome.log().note()));

        Optional<String> cooldownBlock = sim.actionResolver().validate(ctx, st, new ActionChoice(0, 8001, -1));
        assertTrue(cooldownBlock.isPresent() && cooldownBlock.get().contains("间隔回合"),
                "基础技能槽位冷却期间不得再次释放（即便覆盖技能 intervalTurn=0）");

        st.setSkillCooldown(0, 0, 0);
        st.setSkillUse(0, 0, 0);
        Optional<String> usesBlock = sim.actionResolver().validate(ctx, st, new ActionChoice(0, 8001, -1));
        assertTrue(usesBlock.isPresent() && usesBlock.get().contains("使用次数"),
                "基础技能槽位剩余次数为 0 时应拒绝释放（即便覆盖技能槽位仍有次数）");

        // 2. 覆盖技能 cond 校验
        MutableBattleState condState = sim.initialState(ctx).toMutable();
        condState.setSp(0, 10);
        condState.setSkillFormOverride(0, 8001, 8805);
        Optional<String> condBlock = sim.actionResolver().validate(ctx, condState, new ActionChoice(0, 8001, -1));
        assertTrue(condBlock.isPresent() && condBlock.get().contains("释放条件"),
                "覆盖技能的释放条件 cond 未满足时应拒绝释放，实际=" + condBlock);

        // 3. 未在 member.skills() 中、位于基础技能 preEffects 分支中的覆盖技能解析
        MutableBattleState branchState = sim.initialState(ctx).toMutable();
        branchState.setSp(0, 10);
        branchState.setSkillFormOverride(0, 8003, 8804);
        assertTrue(sim.actionResolver().validate(ctx, branchState, new ActionChoice(0, 8003, -1)).isEmpty());
        ActionOutcome branchOutcome = sim.actionResolver().resolve(
                ctx, branchState, new ActionChoice(0, 8003, -1), new ArrayList<>());
        assertTrue(branchOutcome.valid());
        assertEquals(8, branchState.sp(0), "分支覆盖技能消耗 2 SP（10 -> 8）");
        assertEquals(1, branchState.skillCooldown(0, 2), "分支覆盖仍按基础技能槽位 index=2 设置基础冷却 1 回合");
        assertEquals(1, branchState.skillUse(0, 2), "分支覆盖仍扣减基础技能槽位剩余次数（2 -> 1）");
        assertEquals("BranchOverride", branchOutcome.log().note());
    }

    @Test
    void statusAilmentRestrictsActionAndBreakHitCountsAccumulate() {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        int stunId = catalog.findByType("Stun").getFirst().id();
        int bindId = catalog.findByType("Bind").getFirst().id();
        CompiledSkill attackSkill = attackSkill(9101, "BreakSkill", 4, 1, AttackVariant.STANDARD);
        List<PartyMember> party = List.of(member(0, "31A", "Light", List.of("Light"), List.of(
                new SkillLoadout(attackSkill, 10, -1)), List.of()));
        BattleContext ctx = context(party, SynchroConfig.NONE, catalog);
        BattleSimulator sim = new BattleSimulator();

        MutableBattleState stunned = sim.initialState(ctx).toMutable();
        stunned.addStatus(stunId, 1.0, 2, 1, 0, false, EffectExitCond.ETERNAL);
        Optional<String> stunReject = sim.actionResolver().validate(ctx, stunned, new ActionChoice(0, -1, -1));
        assertTrue(stunReject.isPresent());
        assertEquals("成员处于限制行动异常状态，无法行动", stunReject.get());
        assertEquals("成员处于限制行动异常状态，无法行动",
                sim.actionResolver().validate(ctx, stunned, new ActionChoice(0, 9101, -1)).orElse(""));
        ActionOutcome invalidOutcome = sim.actionResolver().resolve(ctx, stunned, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertFalse(invalidOutcome.valid());
        assertEquals("成员处于限制行动异常状态，无法行动", invalidOutcome.reason());
        IllegalArgumentException flowError = assertThrows(IllegalArgumentException.class,
                () -> sim.stepTurn(ctx, stunned.freeze(), new TurnDecision(0, List.of(), List.of(new ActionChoice(0, -1, -1)), 0)));
        assertTrue(flowError.getMessage().contains("成员处于限制行动异常状态，无法行动"));

        // 移除眩晕后恢复可行动；换成束缚同样被拦截
        removeStatusById(stunned, stunId);
        assertTrue(sim.actionResolver().validate(ctx, stunned, new ActionChoice(0, -1, -1)).isEmpty());
        stunned.addStatus(bindId, 1.0, 2, 1, 0, false, EffectExitCond.ETERNAL);
        assertEquals("成员处于限制行动异常状态，无法行动",
                sim.actionResolver().validate(ctx, stunned, new ActionChoice(0, -1, -1)).orElse(""));

        // 普攻破盾累加 breakHitCounts
        MutableBattleState normalBreak = sim.initialState(ctx).toMutable();
        normalBreak.setEnemyDp(0, 1.0);
        normalBreak.setEnemyBreakRate(0, 3.0);
        ActionOutcome normalBreakOut = sim.actionResolver().resolve(
                ctx, normalBreak, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertTrue(normalBreakOut.dpBroken(), "1 DP 敌方应被普攻破盾");
        assertEquals(1, normalBreak.breakHitCount(0), "普攻破盾应累加 1 次 breakHitCount");

        // 主动技能攻击破盾累加 breakHitCounts
        MutableBattleState skillBreak = sim.initialState(ctx).toMutable();
        skillBreak.setEnemyDp(0, 1.0);
        skillBreak.setEnemyBreakRate(0, 3.0);
        skillBreak.setSp(0, 20);
        ActionOutcome skillBreakOut = sim.actionResolver().resolve(
                ctx, skillBreak, new ActionChoice(0, 9101, -1), new ArrayList<>());
        assertTrue(skillBreakOut.dpBroken(), "1 DP 敌方应被主动技能破盾");
        assertEquals(1, skillBreak.breakHitCount(0), "主动技能破盾应累加 1 次 breakHitCount");

        // 神威裂斩破盾累加 breakHitCounts
        MutableBattleState divineBreak = sim.initialState(ctx).toMutable();
        divineBreak.setEnemyDp(0, 1.0);
        divineBreak.setEnemyBreakRate(0, 3.0);
        divineBreak.setDivineMightMode(0, true);
        sim.actionResolver().resolve(ctx, divineBreak, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertTrue(divineBreak.breakHitCount(0) >= 1, "神威裂斩破盾应累加 breakHitCount，实际=" + divineBreak.breakHitCount(0));

        // 未破盾攻击不累加
        MutableBattleState noBreak = sim.initialState(ctx).toMutable();
        noBreak.setEnemyBreakRate(0, 0.0);
        ActionOutcome noBreakOut = sim.actionResolver().resolve(ctx, noBreak, new ActionChoice(0, -1, -1), new ArrayList<>());
        assertFalse(noBreakOut.dpBroken());
        assertEquals(0, noBreak.breakHitCount(0), "未破盾时不得累加 breakHitCount");
    }

    // ------------------------------------------------------------------
    // Wave 2B 测试辅助
    // ------------------------------------------------------------------

    private static ModifierSnapshot invokeModifiers(
            Method method, DefaultActionResolver resolver, BattleContext ctx,
            MutableBattleState st, int memberIndex, AttackProfile profile) throws Exception {
        return (ModifierSnapshot) method.invoke(resolver, ctx, st, memberIndex, profile);
    }

    private static void removeStatusById(MutableBattleState st, int statusId) {
        for (int i = st.statusCount() - 1; i >= 0; i--) {
            if (st.statusId(i) == statusId) {
                st.removeStatus(i);
            }
        }
    }

    private static CompiledSkill skillWithFireAttackAndPre(int id, String label, int spCost, CompiledSkillPart prePart) {
        CompiledSkill base = attackSkill(id, label, spCost, 1, AttackVariant.STANDARD);
        CompiledSkillPart atk = new CompiledSkillPart(
                "FireAtk", new EffectPrimitive.SkillAttack("Attack", AttackVariant.STANDARD),
                TargetType.SINGLE, "Slash", List.of("Fire"), List.of(1000.0, 2000.0), List.of(0.0, 0.0), List.of(),
                0, 100, new PartMultipliers(1.0, 1.0, 0.0), new StatWeights(1, 0, 1, 0, 0, 0),
                List.of(), base.skillHits(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        return new CompiledSkill(
                base.id(), base.label(), base.name(), base.description(), base.hitCount(),
                base.targetType(), base.consumeType(), base.spCost(), base.maxLevel(), base.intervalTurn(),
                base.restricted(), base.advSkill(), base.useCountByRank(), base.costModifier(),
                base.cond(), base.iucCond(), base.cardForm(), base.skillHits(),
                List.of(prePart), List.of(atk), List.of());
    }

    private static CompiledSkill skillWithPreBranch(
            int id, String label, int spCost, int intervalTurn, CompiledSkill branchSkill) {
        CompiledSkill base = attackSkillWithInterval(id, label, spCost, 1, intervalTurn);
        CompiledSkillPart holder = new CompiledSkillPart(
                "branch-holder", new EffectPrimitive.NormalAttack("BranchHolder"),
                TargetType.SELF, "", List.of(), List.of(), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.ETERNAL, List.of()),
                List.of(branchSkill));
        return new CompiledSkill(
                base.id(), base.label(), base.name(), base.description(), base.hitCount(),
                base.targetType(), base.consumeType(), base.spCost(), base.maxLevel(), base.intervalTurn(),
                base.restricted(), base.advSkill(), base.useCountByRank(), base.costModifier(),
                base.cond(), base.iucCond(), base.cardForm(), base.skillHits(),
                List.of(holder), base.attackParts(), base.postEffects());
    }

    private static CompiledSkill withCond(CompiledSkill base, String cond) {
        return new CompiledSkill(
                base.id(), base.label(), base.name(), base.description(), base.hitCount(),
                base.targetType(), base.consumeType(), base.spCost(), base.maxLevel(), base.intervalTurn(),
                base.restricted(), base.advSkill(), base.useCountByRank(), base.costModifier(),
                cond, base.iucCond(), base.cardForm(), base.skillHits(),
                base.preEffects(), base.attackParts(), base.postEffects());
    }
}
