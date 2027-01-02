package com.hbr.planner.simulator.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.AmplifierMode;
import com.hbr.planner.model.ir.AttackModMode;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.DefenseUtilityMode;
import com.hbr.planner.model.ir.DestructionModMode;
import com.hbr.planner.model.ir.DispelMode;
import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.SkillFormMode;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.model.ir.StatTarget;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.ProbabilisticMode;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.SynchroConfig;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** 效果应用器行为测试。 */
class DefaultEffectApplierTest {

    @Test
    void falseConditionSkipsEffect() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        st.setTurn(1);
        CompiledSkillPart part = part(
                new EffectPrimitive.ModifySp("SpHeal", com.hbr.planner.model.ir.SpModifyMode.HEAL, false),
                TargetType.SELF, List.of(5.0), "Turn()==2");
        applier.applyPart(ctx(), st, source(0), part, new ArrayList<>());
        assertEquals(0, engine.applications.size());
        assertEquals(1, st.sp(0));
    }

    @Test
    void modifySpAndOverDriveModesUpdateState() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.ModifySp("SpHeal", com.hbr.planner.model.ir.SpModifyMode.HEAL, false),
                TargetType.SELF, List.of(5.0), ""), new ArrayList<>());
        st.setSp(0, 10);
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.ModifySp("SpHeal", com.hbr.planner.model.ir.SpModifyMode.HEAL, false),
                TargetType.SELF, List.of(5.0), ""), new ArrayList<>());
        assertEquals(15, st.sp(0));
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.ModifyOverDrive("OdUp", com.hbr.planner.model.ir.OdModifyMode.POINT_UP, false),
                TargetType.SELF, List.of(1.0), ""), new ArrayList<>());
        assertEquals(100.0, st.odGauge());
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.ModifyOverDrive("OdDown", com.hbr.planner.model.ir.OdModifyMode.POINT_DOWN, false),
                TargetType.SELF, List.of(0.25), ""), new ArrayList<>());
        assertEquals(75.0, st.odGauge());
    }

    @Test
    void modifiersUseCatalogLabelsAndBorderRefUsesDv() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        StatusCatalog catalog = StatusCatalog.from(List.of(
                status(244000003, "SpecialStatus.DefenseDown", "DefenseDown"),
                status(244000030, "SpecialStatus.Virus", "Virus"),
                status(244000220, "SpecialStatus.Venom", "Venom"),
                status(244000079, "SpecialStatus.Restraint", "Restraint")));
        BattleContext ctx = context(catalog);
        CompiledSkillPart border = part(
                new EffectPrimitive.DefenseModifier("BorderRefPDownByAdmiral",
                        com.hbr.planner.model.ir.DefenseModMode.BORDER_REF_PARAM_DOWN, false),
                TargetType.SINGLE, List.of(0.0), "");
        border = new CompiledSkillPart(border.label(), border.primitive(), border.targetType(), border.weaponType(),
                border.elements(), border.power(), border.value(), border.strval(), 37, border.diffForMax(),
                border.multipliers(), border.statWeights(), border.growth(), border.hits(), border.cond(),
                border.hitCondition(), border.targetCondition(), List.of("DefenseDown"), border.lifecycle());
        applier.applyPart(ctx, st, source(0), border, new ArrayList<>());
        assertEquals(244000003, engine.applications.getLast().statusId());
        assertEquals(37.0, engine.applications.getLast().value());

        CompiledSkillPart virus = part(
                new EffectPrimitive.AttackModifier("Virus", com.hbr.planner.model.ir.AttackModMode.ATTACK_DOWN, false),
                TargetType.SINGLE, List.of(0.1), "");
        virus = new CompiledSkillPart(virus.label(), virus.primitive(), virus.targetType(), virus.weaponType(),
                virus.elements(), virus.power(), virus.value(), virus.strval(), virus.dv(), virus.diffForMax(),
                virus.multipliers(), virus.statWeights(), virus.growth(), virus.hits(), virus.cond(),
                virus.hitCondition(), virus.targetCondition(), List.of("Virus"), virus.lifecycle());
        applier.applyPart(ctx, st, source(0), virus, new ArrayList<>());
        assertEquals(244000030, engine.applications.getLast().statusId());
    }

    @Test
    void allImplementedEffectFamiliesExecute() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        List<CompiledSkillPart> parts = List.of(
                part(new EffectPrimitive.SkillAttack("Attack", com.hbr.planner.model.ir.AttackVariant.STANDARD),
                        TargetType.SINGLE, List.of(), ""),
                part(new EffectPrimitive.NormalAttack("Normal"), TargetType.SINGLE, List.of(), ""),
                part(new EffectPrimitive.AttackModifier("AttackUp", com.hbr.planner.model.ir.AttackModMode.ATTACK_UP, false),
                        TargetType.SINGLE, List.of(0.3), ""),
                part(new EffectPrimitive.CriticalModifier("CriticalDamageUp",
                        com.hbr.planner.model.ir.CritModMode.DAMAGE_UP, false), TargetType.SELF, List.of(0.2), ""),
                part(new EffectPrimitive.MindEyeModifier("MindEye"), TargetType.SELF, List.of(1.0), ""),
                part(new EffectPrimitive.ChargeModifier("Charge", com.hbr.planner.model.ir.ChargeModMode.CHARGE),
                        TargetType.SELF, List.of(1.0), ""),
                part(new EffectPrimitive.ZoneEffect("Zone", com.hbr.planner.model.ir.ZoneModMode.SET_ZONE, false),
                        TargetType.SELF, List.of(1.0), ""),
                part(new EffectPrimitive.WeaknessAndResistModifier("Fragile",
                        com.hbr.planner.model.ir.ResistModMode.FRAGILE, false), TargetType.SINGLE, List.of(0.2), ""),
                part(new EffectPrimitive.DestructionRateModifier("RateUp",
                        com.hbr.planner.model.ir.DestructionModMode.RATE_UP, false), TargetType.SINGLE, List.of(0.2), ""),
                part(new EffectPrimitive.TokenEffect("Token", com.hbr.planner.model.ir.TokenModMode.SET),
                        TargetType.SELF, List.of(2.0), ""),
                part(new EffectPrimitive.HealDp("Heal", com.hbr.planner.model.ir.HealDpMode.FLAT, false),
                        TargetType.SELF, List.of(100.0), ""),
                part(new EffectPrimitive.StatParamModifier("Stat", StatTarget.POWER, true, true, ""),
                        TargetType.SELF, List.of(0.2), ""),
                part(new EffectPrimitive.DispelEffect("Dispel", com.hbr.planner.model.ir.DispelMode.REMOVE_BUFF),
                        TargetType.SELF, List.of(), ""));
        for (CompiledSkillPart part : parts) {
            applier.applyPart(ctx(), st, source(0), part, new ArrayList<>());
        }
        assertTrue(engine.applications.size() >= 7);
        assertEquals(30.0, engine.applications.stream()
                .filter(application -> application.statusLabel().contains("AttackUp"))
                .findFirst().orElseThrow().value(), 1e-9);
        assertEquals(20.0, engine.applications.stream()
                .filter(application -> application.statusLabel().contains("CriticalDamageUp"))
                .findFirst().orElseThrow().value(), 1e-9);
        assertEquals(20.0, engine.applications.stream()
                .filter(application -> application.limitCategory().contains("Power"))
                .findFirst().orElseThrow().value(), 1e-9);
        assertEquals(2, st.token(0));
        assertTrue(engine.dispels.size() >= 1);
        assertEquals(0, engine.applications.stream().filter(a -> a.statusLabel().contains("NormalAttack")).count());
    }

    @Test
    void additionalTurnSetsMaskAndStatusAndDestructionHandlesSpecialModes() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.AdditionalTurnEffect("Extra", com.hbr.planner.model.ir.ExtraTurnMode.ADDITIONAL_TURN, false),
                TargetType.SELF, List.of(1.0), ""), new ArrayList<>());
        assertEquals(1, st.extraTurnMask());
        assertEquals(EffectExitCond.PLAYER_TURN_END, engine.applications.getLast().exitCond());
        st.setEnemyDp(50.0);
        st.setEnemyHp(1000.0);
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.DestructionRateModifier("DPBreak",
                        com.hbr.planner.model.ir.DestructionModMode.DP_BREAK, false),
                TargetType.SINGLE, List.of(), ""), new ArrayList<>());
        assertEquals(0.0, st.enemyDp());
        assertTrue(st.broken());
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.DestructionRateModifier("FixedHp",
                        com.hbr.planner.model.ir.DestructionModMode.FIXED_HP_DAMAGE_RATE, false),
                TargetType.SINGLE, List.of(0.25), ""), new ArrayList<>());
        assertEquals(750.0, st.enemyHp(), 1e-9);
    }

    @Test
    void allExplicitNoOpsAreSafe() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        // 无分支且无 strval 的形态切换、无召唤标签的 SUMMON、无视护盾属性与显式空操作均安全无副作用。
        List<EffectPrimitive> noOps = List.of(
                new EffectPrimitive.SkillFormControl("Form", SkillFormMode.SKILL_SWITCH),
                new EffectPrimitive.EnemyShieldAndSummon("Gimmick", EnemyGimmickMode.SUMMON),
                new EffectPrimitive.EnemyShieldAndSummon("Gimmick", EnemyGimmickMode.IGNORE_ESHIELD_ELEMENT),
                new EffectPrimitive.ExplicitNoOp("NoOp", com.hbr.planner.model.ir.NoOpReason.VISUAL_ONLY));
        for (EffectPrimitive primitive : noOps) {
            applier.applyPart(ctx(), st, source(0), part(primitive, TargetType.SINGLE, List.of(1.0), ""), new ArrayList<>());
        }
        assertTrue(engine.applications.isEmpty());
        assertTrue(engine.dispels.isEmpty());
        assertEquals(0, st.extraTurnMask());
        assertEquals(1000.0, st.enemyDp());
        assertEquals(0, st.skillFormOverrideCount());
    }

    @Test
    void healAndSkillCountModesUpdateState() {
        BattleContext ctx = ctxWithSkillUses(3);
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setDp(0, 100.0);
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.HealDp("Heal", com.hbr.planner.model.ir.HealDpMode.RATE, false),
                TargetType.SELF, List.of(0.5), ""), new ArrayList<>());
        assertEquals(5100.0, st.dp(0));
        CompiledSkillPart consume = new CompiledSkillPart(
                "consume",
                new EffectPrimitive.SkillCountModifier("Consume",
                        com.hbr.planner.model.ir.SkillCountMode.CONSUME_USED_COUNT),
                TargetType.SELF, "", List.of(), List.of(1.0), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.PLAYER_TURN_END, List.of(2)));
        st.setSkillUse(0, 0, 3);
        applier.applyPart(ctx, st, source(0), consume, new ArrayList<>());
        assertEquals(2, st.skillUse(0, 0));
        CompiledSkillPart heal = new CompiledSkillPart(
                "heal",
                new EffectPrimitive.SkillCountModifier("Heal",
                        com.hbr.planner.model.ir.SkillCountMode.HEAL_USED_COUNT),
                TargetType.SELF, "", List.of(), List.of(1.0), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.PLAYER_TURN_END, List.of(2)));
        applier.applyPart(ctx, st, source(0), heal, new ArrayList<>());
        assertEquals(3, st.skillUse(0, 0));
    }

    @Test
    void attackUpWithAllyOrNoneTargetDoesNotHitEnemy() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        CompiledSkillPart all = part(
                new EffectPrimitive.AttackModifier("AttackUp",
                        com.hbr.planner.model.ir.AttackModMode.ATTACK_UP, false),
                TargetType.ALL, List.of(0.3), "");
        applier.applyPart(ctx(), st, new EffectSource(
                0, 1, 1, 0, EffectTiming.NONE, false), all, new ArrayList<>());
        assertTrue(engine.applications.stream().noneMatch(app -> app.targetIndex() == -1));
        engine.applications.clear();
        CompiledSkillPart none = part(
                new EffectPrimitive.AttackModifier("AttackUp",
                        com.hbr.planner.model.ir.AttackModMode.ATTACK_UP, false),
                TargetType.NONE, List.of(0.3), "");
        applier.applyPart(ctx(), st, new EffectSource(
                0, 1, 1, 0, EffectTiming.NONE, false), none, new ArrayList<>());
        assertTrue(engine.applications.stream().noneMatch(app -> app.targetIndex() == -1));
    }

    @Test
    void attackUpNormalOnlyModesKeepDedicatedCatalogStatuses() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        StatusCatalog catalog = StatusCatalog.from(List.of(
                status(244000032, "SpecialStatus.AttackUpIncludeNormal", "AttackUpIncludeNormal"),
                status(244000043, "SpecialStatus.AttackUpOnlyNormal", "AttackUpOnlyNormal")));
        BattleContext ctx = context(catalog);
        applier.applyPart(ctx, st, source(0), part(
                new EffectPrimitive.AttackModifier("IncludeNormal",
                        com.hbr.planner.model.ir.AttackModMode.ATTACK_UP_INCLUDE_NORMAL, false),
                TargetType.SELF, List.of(0.3), ""), new ArrayList<>());
        assertEquals(244000032, engine.applications.getLast().statusId());
        assertEquals("SpecialStatus.AttackUpIncludeNormal", engine.applications.getLast().statusLabel());
        applier.applyPart(ctx, st, source(0), part(
                new EffectPrimitive.AttackModifier("OnlyNormal",
                        com.hbr.planner.model.ir.AttackModMode.ATTACK_UP_ONLY_NORMAL, false),
                TargetType.SELF, List.of(0.3), ""), new ArrayList<>());
        assertEquals(244000043, engine.applications.getLast().statusId());
        assertEquals("SpecialStatus.AttackUpOnlyNormal", engine.applications.getLast().statusLabel());
    }

    @Test
    void damageUpByOverDriveIsSkippedAsNoOp() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        StatusCatalog catalog = StatusCatalog.from(List.of(
                status(244000001, "SpecialStatus.AttackUp", "AttackUp")));
        BattleContext ctx = context(catalog);

        for (TargetType target : List.of(TargetType.SELF, TargetType.ALLY_ALL)) {
            CompiledSkillPart part = part(
                    new EffectPrimitive.AttackModifier("Overdrive_DamageUp",
                            com.hbr.planner.model.ir.AttackModMode.DAMAGE_UP_BY_OVERDRIVE, false),
                    target, List.of(0.3), "", EffectExitCond.OVER_DRIVE_END);
            applier.applyPart(ctx, st, source(0), part, new ArrayList<>());
        }

        assertTrue(engine.applications.isEmpty());
        assertTrue(engine.dispels.isEmpty());
    }

    @Test
    void targetConditionFiltersCandidatesAndVoidExpandsToAllElements() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        BattleContext ctx = ctxWithElements("Dark", "Fire", "Void");
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        CompiledSkillPart part = partWith(
                new EffectPrimitive.MindEyeModifier("MindEye"),
                TargetType.ALLY_ALL,
                List.of(),
                List.of(1.0),
                List.of(),
                "IsNatureElement(Dark)",
                List.of());
        applier.applyPart(ctx, st, source(0), part, new ArrayList<>());

        List<Integer> targets = engine.applications.stream()
                .map(StatusApplication::targetIndex)
                .toList();
        // Dark 成员命中，Fire 成员被目标条件过滤，Void 成员经属性扩展后同样命中。
        assertTrue(targets.contains(0));
        assertFalse(targets.contains(1));
        assertTrue(targets.contains(2));
    }

    @Test
    void modifySpHealRecoversFromNegativeSpWithoutClampingToZero() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        st.setSp(0, -8);
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.ModifySp("SpHeal", com.hbr.planner.model.ir.SpModifyMode.HEAL, false),
                TargetType.SELF, List.of(2.0), ""), new ArrayList<>());

        assertEquals(-6, st.sp(0));
    }

    @Test
    void modifySpHealCanBreakMaxSpCapByPartValue() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        BattleContext ctx = ctx();
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        assertEquals(20, ctx.config().maxSp());
        st.setSp(0, ctx.config().maxSp());
        applier.applyPart(ctx, st, source(0), partWith(
                new EffectPrimitive.ModifySp("SpHeal", com.hbr.planner.model.ir.SpModifyMode.HEAL, false),
                TargetType.SELF,
                List.of(),
                List.of(25.0),
                List.of(30.0),
                "",
                List.of()), new ArrayList<>());
        assertEquals(30, st.sp(0));

        st.setSp(0, ctx.config().maxSp());
        st.setToken(0, 2);
        applier.applyPart(ctx, st, source(0), partWith(
                new EffectPrimitive.ModifySp("SpHealByToken",
                        com.hbr.planner.model.ir.SpModifyMode.HEAL_BY_TOKEN, false),
                TargetType.SELF,
                List.of(),
                List.of(15.0),
                List.of(30.0),
                "",
                List.of()), new ArrayList<>());
        assertEquals(30, st.sp(0));
    }

    @Test
    void modifySpHealKeepsSpAlreadyAboveCap() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        st.setSp(0, 35);
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.ModifySp("SpHeal", com.hbr.planner.model.ir.SpModifyMode.HEAL, false),
                TargetType.SELF, List.of(5.0), ""), new ArrayList<>());

        assertEquals(35, st.sp(0));
    }

    @Test
    void skillLimitCountUpRaisesOnlyMatchingFiniteSkills() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        BattleContext ctx = ctxWithSkills(List.of(
                new com.hbr.planner.simulator.SkillLoadout(switchSkillWithLightBranch(), 1, 1),
                new com.hbr.planner.simulator.SkillLoadout(skillWithParts(901, List.of(), List.of(attackPart("Fire")), List.of()), 1, 1),
                new com.hbr.planner.simulator.SkillLoadout(skillWithParts(902, List.of(), List.of(attackPart("Light")), List.of()), 1, -1)));
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setSkillUse(0, 0, 1);
        st.setSkillUse(0, 1, 1);
        st.setSkillUse(0, 2, -1);

        CompiledSkillPart limitUp = partWith(
                new EffectPrimitive.SkillCountModifier("LimitCountUp",
                        com.hbr.planner.model.ir.SkillCountMode.LIMIT_COUNT_UP),
                TargetType.SELF,
                List.of("Light"),
                List.of(1.0),
                List.of(),
                "",
                List.of());
        applier.applyPart(ctx, st, source(0), limitUp, new ArrayList<>());

        // 嵌套在 SKILL_SWITCH 分支中的 Light 属性技能同样被提升。
        assertEquals(2, st.skillUse(0, 0));
        // 属性不匹配的技能不受影响。
        assertEquals(1, st.skillUse(0, 1));
        // 无限次数技能不受影响。
        assertEquals(-1, st.skillUse(0, 2));
        assertTrue(engine.applications.isEmpty());
    }

    @Test
    void additionalHitTriggerRecordsPassiveSkillIdWhenPowerMissing() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        CompiledSkillPart emptyPower = part(
                new EffectPrimitive.AdditionalHitTrigger("AdditionalHit", "OnAttack"),
                TargetType.SELF, List.of(), "");
        applier.applyPart(ctx(), st, new EffectSource(
                0, 1234, 1, BattleRuntimeState.ENEMY_TARGET_INDEX, EffectTiming.ON_BATTLE_START, true),
                emptyPower, new ArrayList<>());
        assertEquals(1234.0, engine.applications.getLast().value(), 1e-9);

        CompiledSkillPart zeroPower = part(
                new EffectPrimitive.AdditionalHitTrigger("AdditionalHit", "OnAttack"),
                TargetType.SELF, List.of(0.0), "");
        applier.applyPart(ctx(), st, new EffectSource(
                0, 1234, 1, BattleRuntimeState.ENEMY_TARGET_INDEX, EffectTiming.ON_BATTLE_START, false),
                zeroPower, new ArrayList<>());
        assertEquals(1.0, engine.applications.getLast().value(), 1e-9);
    }

    @Test
    void takenDamageLimitKeepsRawValueAndLifecycle() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.DefenseUtility("TakenDamageLimit",
                        com.hbr.planner.model.ir.DefenseUtilityMode.TAKEN_DAMAGE_LIMIT, false),
                TargetType.SELF, List.of(50_000_000.0), ""), new ArrayList<>());

        StatusApplication app = engine.applications.getLast();
        assertEquals(244000112, app.statusId());
        assertEquals("SpecialStatus.TakenDamageLimit", app.statusLabel());
        assertEquals("TakenDamageLimit", app.limitCategory());
        // 原始承伤上限不做百分比放大
        assertEquals(50_000_000.0, app.value(), 1e-9);
        assertEquals(EffectExitCond.PLAYER_TURN_END, app.exitCond());
        assertEquals(2, app.remaining());
    }

    @Test
    void takenDamageLimitUsesCatalogIdWhenPresent() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        StatusCatalog catalog = StatusCatalog.from(List.of(
                status(244000999, "SpecialStatus.TakenDamageLimit", "TakenDamageLimit")));
        applier.applyPart(context(catalog), st, source(0), part(
                new EffectPrimitive.DefenseUtility("TakenDamageLimit",
                        com.hbr.planner.model.ir.DefenseUtilityMode.TAKEN_DAMAGE_LIMIT, false),
                TargetType.SELF, List.of(50_000_000.0), ""), new ArrayList<>());

        assertEquals(244000999, engine.applications.getLast().statusId());
        assertEquals(50_000_000.0, engine.applications.getLast().value(), 1e-9);
    }

    @Test
    void forceOneDamageByHitAppliesEternalStatusAndOtherModesStayNoOp() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.DefenseUtility("ForceOneDamageByHit",
                        com.hbr.planner.model.ir.DefenseUtilityMode.FORCE_ONE_DAMAGE_BY_HIT, false),
                TargetType.SELF, List.of(50_000_000.0), ""), new ArrayList<>());

        StatusApplication app = engine.applications.getLast();
        assertEquals(244000209, app.statusId());
        assertEquals("SpecialStatus.ForceOneDamageByHit", app.statusLabel());
        assertEquals("ForceOneDamageByHit", app.limitCategory());
        assertEquals(1.0, app.value(), 1e-9);
        assertEquals(EffectExitCond.ETERNAL, app.exitCond());
        assertEquals(0, app.remaining());

        engine.applications.clear();
        for (com.hbr.planner.model.ir.DefenseUtilityMode mode : List.of(
                com.hbr.planner.model.ir.DefenseUtilityMode.PROVOKE,
                com.hbr.planner.model.ir.DefenseUtilityMode.BARRIER,
                com.hbr.planner.model.ir.DefenseUtilityMode.COVER,
                com.hbr.planner.model.ir.DefenseUtilityMode.EA_GUARD)) {
            applier.applyPart(ctx(), st, source(0), part(
                    new EffectPrimitive.DefenseUtility("Defense", mode, false),
                    TargetType.SELF, List.of(1.0), ""), new ArrayList<>());
        }
        assertEquals(4, engine.applications.size());
        assertEquals(List.of(244000012, 244000184, 244000057, 244000211),
                engine.applications.stream().map(StatusApplication::statusId).toList());
    }

    @Test
    void reinforcedModeNormalizesSelectedElementToPartElements() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        CompiledSkillPart part = partWith(
                new EffectPrimitive.ResourceGaugeBuff("ReinforcedMode", "ReinforcedMode"),
                TargetType.SELF, List.of("Fire", "Dark"), List.of(), List.of(), "", List.of());

        applier.applyPart(ctx(), st, new EffectSource(
                0, 1, 1, BattleRuntimeState.ENEMY_TARGET_INDEX, EffectTiming.ON_BATTLE_START, false, "dark"),
                part, new ArrayList<>());

        assertTrue(st.reinforcedMode(0));
        // 选取属性规范为部位属性列表中的标准大小写
        assertEquals("Dark", st.reinforcedElement(0));
        // 沉浸不写入任何状态，也不触碰资源槽
        assertTrue(engine.applications.isEmpty());
        assertEquals(0, st.specialGauge(0));
    }

    @Test
    void reinforcedModeFallsBackToFirstPartElement() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        CompiledSkillPart part = partWith(
                new EffectPrimitive.ResourceGaugeBuff("reinforcedmode", "reinforcedmode"),
                TargetType.SELF, List.of("Fire", "Dark"), List.of(), List.of(), "", List.of());

        applier.applyPart(ctx(), st, source(0), part, new ArrayList<>());

        assertTrue(st.reinforcedMode(0));
        assertEquals("Fire", st.reinforcedElement(0));
    }

    @Test
    void reinforcedModeRejectsUnknownElementAndReentry() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        CompiledSkillPart part = partWith(
                new EffectPrimitive.ResourceGaugeBuff("ReinforcedMode", "ReinforcedMode"),
                TargetType.SELF, List.of("Fire", "Dark"), List.of(), List.of(), "", List.of());

        assertThrows(IllegalArgumentException.class, () -> applier.applyPart(ctx(), st, new EffectSource(
                0, 1, 1, BattleRuntimeState.ENEMY_TARGET_INDEX, EffectTiming.ON_BATTLE_START, false, "Water"),
                part, new ArrayList<>()));
        assertFalse(st.reinforcedMode(0));

        st.setReinforcedMode(0, true, "Fire");
        assertThrows(IllegalArgumentException.class,
                () -> applier.applyPart(ctx(), st, source(0), part, new ArrayList<>()));
    }

    @Test
    void inscriptionTargetsEnemyAndKeepsAccumulatedCounters() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        st.setEnemyInscriptionDamage(1234.0);
        st.setEnemyInscriptionHits(7);

        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.ResourceGaugeBuff("Inscription", "Inscription"),
                TargetType.ALL, List.of(), ""), new ArrayList<>());

        StatusApplication app = engine.applications.getLast();
        assertEquals(BattleRuntimeState.ENEMY_TARGET_INDEX, app.targetIndex());
        assertEquals(244000223, app.statusId());
        assertEquals("SpecialStatus.Inscription", app.statusLabel());
        assertEquals("Inscription", app.limitCategory());
        assertEquals(1.0, app.value(), 1e-9);
        assertEquals(EffectExitCond.ETERNAL, app.exitCond());
        assertEquals(0, app.remaining());
        assertEquals(0, app.ownerIndex());
        assertFalse(app.passive());
        // 施加铭刻不得重置已累积的铭刻伤害与命中数
        assertEquals(1234.0, st.enemyInscriptionDamage(), 1e-9);
        assertEquals(7, st.enemyInscriptionHits());
        // 铭刻不落入特殊资源槽
        assertEquals(0, st.specialGauge(0));
    }

    @Test
    void tokenChangeTimelineIsNoOp() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        st.setToken(0, 3);

        applier.applyPart(ctx(), st, source(0), part(
                new EffectPrimitive.TokenEffect("TokenChangeTimeline",
                        com.hbr.planner.model.ir.TokenModMode.CHANGE_TIMELINE),
                TargetType.SELF, List.of(2.0), ""), new ArrayList<>());

        assertEquals(3, st.token(0));
        assertTrue(engine.applications.isEmpty());
    }

    @Test
    void attackUpPerTokenScalesByTokenCountAndSkipsZeroTokens() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        CompiledSkillPart part = part(
                new EffectPrimitive.AttackModifier("AttackUpPerToken",
                        com.hbr.planner.model.ir.AttackModMode.ATTACK_UP_PER_TOKEN, false),
                TargetType.SELF, List.of(0.03), "");

        st.setToken(0, 4);
        applier.applyPart(ctx(), st, source(0), part, new ArrayList<>());
        assertEquals(12.0, engine.applications.getLast().value(), 1e-9);

        // Token 为 0 时跳过施加，也不会空消耗放大器
        engine.applications.clear();
        st.setToken(0, 0);
        applier.applyPart(ctx(), st, source(0), part, new ArrayList<>());
        assertTrue(engine.applications.isEmpty());
    }

    @Test
    void destructionRateUpPerTokenScalesByTokenCountAndSkipsZeroTokens() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        CompiledSkillPart part = part(
                new EffectPrimitive.DestructionRateModifier("RateUpPerToken",
                        com.hbr.planner.model.ir.DestructionModMode.RATE_UP_PER_TOKEN, false),
                TargetType.SELF, List.of(0.10), "");

        st.setToken(0, 5);
        applier.applyPart(ctx(), st, source(0), part, new ArrayList<>());
        assertEquals(50.0, engine.applications.getLast().value(), 1e-9);

        engine.applications.clear();
        st.setToken(0, 0);
        applier.applyPart(ctx(), st, source(0), part, new ArrayList<>());
        assertTrue(engine.applications.isEmpty());
    }

    @Test
    void elementMaskPropagatesToAllStatusApplications() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = state();
        StatusCatalog catalog = StatusCatalog.from(List.of(
                status(244000001, "SpecialStatus.AttackUp", "AttackUp"),
                status(244000003, "SpecialStatus.Morale", "Morale"),
                status(244000004, "SpecialStatus.FireMark", "FireMark")));
        BattleContext ctx = context(catalog);
        int expectedMask = StatusCatalog.ELEMENT_ICE | StatusCatalog.ELEMENT_LIGHT;
        List<String> elements = List.of("Ice", "Light");

        List<CompiledSkillPart> parts = List.of(
                partWith(new EffectPrimitive.AttackModifier("AttackUp", AttackModMode.ATTACK_UP, false),
                        TargetType.SELF, elements, List.of(0.3), List.of(), "", List.of()),
                partWith(new EffectPrimitive.DefenseModifier("DefenseDown",
                                com.hbr.planner.model.ir.DefenseModMode.DEFENSE_DOWN, false),
                        TargetType.SELF, elements, List.of(0.2), List.of(), "", List.of()),
                partWith(new EffectPrimitive.CriticalModifier("CritUp",
                                com.hbr.planner.model.ir.CritModMode.RATE_UP, false),
                        TargetType.SELF, elements, List.of(0.2), List.of(), "", List.of()),
                partWith(new EffectPrimitive.MindEyeModifier("MindEye"),
                        TargetType.SELF, elements, List.of(1.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.ChargeModifier("Charge",
                                com.hbr.planner.model.ir.ChargeModMode.CHARGE),
                        TargetType.SELF, elements, List.of(1.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.ZoneEffect("Zone",
                                com.hbr.planner.model.ir.ZoneModMode.SET_ZONE, false),
                        TargetType.SELF, elements, List.of(1.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.WeaknessAndResistModifier("Fragile",
                                com.hbr.planner.model.ir.ResistModMode.FRAGILE, false),
                        TargetType.SELF, elements, List.of(0.2), List.of(), "", List.of()),
                partWith(new EffectPrimitive.DestructionRateModifier("RateUp",
                                DestructionModMode.RATE_UP, false),
                        TargetType.SELF, elements, List.of(0.2), List.of(), "", List.of()),
                partWith(new EffectPrimitive.AdditionalTurnEffect("Extra",
                                com.hbr.planner.model.ir.ExtraTurnMode.ADDITIONAL_TURN, false),
                        TargetType.SELF, elements, List.of(1.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.StatParamModifier("Stat", StatTarget.POWER, true, true, ""),
                        TargetType.SELF, elements, List.of(0.2), List.of(), "", List.of()),
                partWith(new EffectPrimitive.BuffDebuffAmplifier("Amp", AmplifierMode.GIVE_ATTACK_BUFF_UP),
                        TargetType.SELF, elements, List.of(0.3), List.of(), "", List.of()),
                partWith(new EffectPrimitive.DefenseUtility("Invincible", DefenseUtilityMode.INVINCIBLE, false),
                        TargetType.SELF, elements, List.of(1.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.DefenseUtility("TakenDamageLimit",
                                DefenseUtilityMode.TAKEN_DAMAGE_LIMIT, false),
                        TargetType.SELF, elements, List.of(50_000.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.DefenseUtility("ForceOneDamageByHit",
                                DefenseUtilityMode.FORCE_ONE_DAMAGE_BY_HIT, false),
                        TargetType.SELF, elements, List.of(1.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.ModifyOverDrive("OdHit",
                                com.hbr.planner.model.ir.OdModifyMode.POINT_UP_BY_HIT, false),
                        TargetType.SELF, elements, List.of(0.05), List.of(), "", List.of()),
                partWith(new EffectPrimitive.FunnelEffect("Funnel", false),
                        TargetType.SELF, elements, List.of(3.0), List.of(0.25), "", List.of()),
                partWith(new EffectPrimitive.ResourceGaugeBuff("Morale", "Morale"),
                        TargetType.SELF, elements, List.of(2.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.ResourceGaugeBuff("FireMark", "FireMark"),
                        TargetType.SELF, elements, List.of(1.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.ResourceGaugeBuff("Inscription", "Inscription"),
                        TargetType.ALL, elements, List.of(1.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.AdditionalHitTrigger("AdditionalHit", "OnAttack"),
                        TargetType.SELF, elements, List.of(1.0), List.of(), "", List.of()),
                partWith(new EffectPrimitive.StatusAilment("Virus", "Virus", false),
                        TargetType.SINGLE, elements, List.of(1.0), List.of(), "", List.of()));

        for (CompiledSkillPart part : parts) {
            applier.applyPart(ctx, st, source(0), part, new ArrayList<>());
        }

        assertEquals(parts.size(), engine.applications.size());
        for (StatusApplication app : engine.applications) {
            assertEquals(expectedMask, app.elementMask(), "状态申请应透传部位属性掩码: " + app.statusLabel());
        }
    }

    @Test
    void elementMaskHandlesSingleEmptyAmplifierCloneAndTokenScale() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        StatusCatalog catalog = StatusCatalog.from(List.of(
                status(244000001, "SpecialStatus.AttackUp", "AttackUp"),
                status(244000050, "SpecialStatus.GiveAttackBuffUp", "GiveAttackBuffUp")));
        BattleContext ctx = context(catalog);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();

        // 单属性与空属性列表分别映射到对应属性位和 ELEMENT_NONE。
        applier.applyPart(ctx, st, source(0), partWith(
                new EffectPrimitive.AttackModifier("AttackUp", AttackModMode.ATTACK_UP, false),
                TargetType.SELF, List.of("Fire"), List.of(0.3), List.of(), "", List.of()), new ArrayList<>());
        assertEquals(StatusCatalog.ELEMENT_FIRE, engine.applications.getLast().elementMask());

        applier.applyPart(ctx, st, source(0), partWith(
                new EffectPrimitive.AttackModifier("AttackUp", AttackModMode.ATTACK_UP, false),
                TargetType.SELF, List.of(), List.of(0.3), List.of(), "", List.of()), new ArrayList<>());
        assertEquals(StatusCatalog.ELEMENT_NONE, engine.applications.getLast().elementMask());

        // 持有 GiveAttackBuffUp 放大器时，克隆分支需保留原申请属性掩码并放大数值。
        MutableBattleState ampState = new BattleSimulator().initialState(ctx).toMutable();
        ampState.addStatus(244000050, 0.5, 3, 0, 0, false, EffectExitCond.COUNT);
        engine.applications.clear();
        applier.applyPart(ctx, ampState, source(0), partWith(
                new EffectPrimitive.AttackModifier("AttackUp", AttackModMode.ATTACK_UP, false),
                TargetType.SELF, List.of("Fire", "Dark"), List.of(0.2), List.of(), "", List.of()), new ArrayList<>());
        assertEquals(1, engine.applications.size());
        assertEquals(30.0, engine.applications.get(0).value(), 1e-9);
        assertEquals(StatusCatalog.ELEMENT_FIRE | StatusCatalog.ELEMENT_DARK,
                engine.applications.get(0).elementMask());

        // 按 Token 数缩放的 scaleValue 分支同样保留属性掩码。
        MutableBattleState tokenState = new BattleSimulator().initialState(ctx).toMutable();
        tokenState.setToken(0, 4);
        engine.applications.clear();
        applier.applyPart(ctx, tokenState, source(0), partWith(
                new EffectPrimitive.AttackModifier("AttackUpPerToken", AttackModMode.ATTACK_UP_PER_TOKEN, false),
                TargetType.SELF, List.of("Light", "Void"), List.of(0.03), List.of(), "", List.of()), new ArrayList<>());
        assertEquals(1, engine.applications.size());
        assertEquals(12.0, engine.applications.get(0).value(), 1e-9);
        assertEquals(StatusCatalog.ELEMENT_LIGHT | StatusCatalog.ELEMENT_VOID,
                engine.applications.get(0).elementMask());
    }

    @Test
    void dispelCounterIncrementsOnlyForRemovedDebuffsOnValidPartyOwner() {
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(statusEngine);
        StatusCatalog catalog = StatusCatalog.from(List.of(
                dispelStatus(245000001, "BuffA", "Buff"),
                dispelStatus(245000002, "BuffB", "Buff"),
                dispelStatus(245000101, "DebuffA", "Debuff"),
                dispelStatus(245000102, "DebuffB", "Debuff")));
        BattleContext ctx = context(catalog);

        // REMOVE_DEBUFF 驱散 2 个减益，只给施法者 owner=0 累加计数。
        MutableBattleState st = seedDispelTargets(catalog);
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, 1, EffectTiming.NONE, false),
                partFull(new EffectPrimitive.DispelEffect("Dispel", DispelMode.REMOVE_DEBUFF),
                        TargetType.ALLY_SINGLE, List.of(), List.of(), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()),
                new ArrayList<>());
        assertEquals(2, st.removeDebuffCount(0));
        assertEquals(0, st.removeDebuffCount(1));
        assertEquals(2, st.statusCount());
        assertTrue(hasStatusId(st, 245000001) && hasStatusId(st, 245000002));

        // REMOVE_ALL（REMOVE_SPECIAL_STATUS）达到上限后不再驱散增益，且只累计减益驱散数。
        st = seedDispelTargets(catalog);
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, 1, EffectTiming.NONE, false),
                partFull(new EffectPrimitive.DispelEffect("Dispel", DispelMode.REMOVE_SPECIAL_STATUS),
                        TargetType.ALLY_SINGLE, List.of(), List.of(), List.of(), List.of(1),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()),
                new ArrayList<>());
        assertEquals(1, st.removeDebuffCount(0));
        assertEquals(3, st.statusCount());
        assertTrue(hasStatusId(st, 245000001) && hasStatusId(st, 245000002));

        // REMOVE_ALL 上限为 3 时先驱散 2 个减益，再用剩余 1 次上限驱散 1 个增益。
        st = seedDispelTargets(catalog);
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, 1, EffectTiming.NONE, false),
                partFull(new EffectPrimitive.DispelEffect("Dispel", DispelMode.REMOVE_SPECIAL_STATUS),
                        TargetType.ALLY_SINGLE, List.of(), List.of(), List.of(), List.of(3),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()),
                new ArrayList<>());
        assertEquals(2, st.removeDebuffCount(0));
        assertEquals(0, st.removeDebuffCount(1));
        assertEquals(1, st.statusCount());
        assertTrue(hasStatusId(st, 245000001) || hasStatusId(st, 245000002));

        // 无上限 REMOVE_ALL 驱散全部增益与减益，但计数只包含 2 个减益。
        st = seedDispelTargets(catalog);
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, 1, EffectTiming.NONE, false),
                partFull(new EffectPrimitive.DispelEffect("Dispel", DispelMode.REMOVE_SPECIAL_STATUS),
                        TargetType.ALLY_SINGLE, List.of(), List.of(), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()),
                new ArrayList<>());
        assertEquals(0, st.statusCount());
        assertEquals(2, st.removeDebuffCount(0));

        // REMOVE_BUFF 只驱散增益，不累加驱散减益计数。
        st = seedDispelTargets(catalog);
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, 1, EffectTiming.NONE, false),
                partFull(new EffectPrimitive.DispelEffect("Dispel", DispelMode.REMOVE_BUFF),
                        TargetType.ALLY_SINGLE, List.of(), List.of(), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()),
                new ArrayList<>());
        assertEquals(2, st.statusCount());
        assertTrue(hasStatusId(st, 245000101) && hasStatusId(st, 245000102));
        for (int member = 0; member < ctx.partySize(); member++) {
            assertEquals(0, st.removeDebuffCount(member));
        }

        // 敌方来源（ownerIndex < 0）驱散减益时不写入任何我方驱散计数。
        st = seedDispelTargets(catalog);
        applier.applyPart(ctx, st, new EffectSource(-1, 1, 1, 1, EffectTiming.NONE, false),
                partFull(new EffectPrimitive.DispelEffect("Dispel", DispelMode.REMOVE_DEBUFF),
                        TargetType.ALLY_SINGLE, List.of(), List.of(), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()),
                new ArrayList<>());
        assertEquals(2, st.statusCount());
        for (int member = 0; member < ctx.partySize(); member++) {
            assertEquals(0, st.removeDebuffCount(member));
        }

        // REMOVE_BUFF 对 StatusEngine 仅发起一次 buffs=true、debuffs=false 的调用并透传 limit。
        RecordingStatusEngine recording = new RecordingStatusEngine();
        DefaultEffectApplier recordingApplier = new DefaultEffectApplier(recording);
        recordingApplier.applyPart(ctx, st, new EffectSource(0, 1, 1, 1, EffectTiming.NONE, false),
                partFull(new EffectPrimitive.DispelEffect("Dispel", DispelMode.REMOVE_BUFF),
                        TargetType.ALLY_SINGLE, List.of(), List.of(), List.of(), List.of(5),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()),
                new ArrayList<>());
        assertEquals(List.of("1:true:false:5"), recording.dispels);
    }

    @Test
    void destructionModesAffectTargetedEnemySlotsAndSkipDeadSlots() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        BattleContext ctx = ctx();
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        EnemySetup minion = EnemySetup.dummy(800, 1_500);
        assertEquals(1, st.summonEnemy(minion));
        assertEquals(2, st.summonEnemy(EnemySetup.dummy(600, 1_000)));

        st.setEnemyDp(0, 1_000.0);
        st.setEnemyHp(0, 2_000.0);
        st.setEnemyDp(1, 800.0);
        st.setEnemyHp(1, 1_500.0);
        st.setEnemyDp(2, 600.0);
        st.setEnemyHp(2, 1_000.0);

        EffectPrimitive dpBreak = new EffectPrimitive.DestructionRateModifier(
                "DPBreak", DestructionModMode.DP_BREAK, false);
        EffectPrimitive fixedHp = new EffectPrimitive.DestructionRateModifier(
                "FixedHp", DestructionModMode.FIXED_HP_DAMAGE_RATE, false);

        // 单体 DP_BREAK 指定槽位 1（目标索引 -2），不影响槽位 0 和槽位 2。
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, -2, EffectTiming.NONE, false),
                part(dpBreak, TargetType.SINGLE, List.of(), ""), new ArrayList<>());
        assertEquals(0.0, st.enemyDp(1));
        assertTrue(st.enemyBroken(1));
        assertEquals(1_000.0, st.enemyDp(0));
        assertFalse(st.enemyBroken(0));
        assertEquals(600.0, st.enemyDp(2));
        assertFalse(st.enemyBroken(2));

        // 单体 FIXED_HP_DAMAGE_RATE 指定槽位 2（目标索引 -3）。
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, -3, EffectTiming.NONE, false),
                part(fixedHp, TargetType.SINGLE, List.of(0.25), ""), new ArrayList<>());
        assertEquals(750.0, st.enemyHp(2), 1e-9);
        assertEquals(2_000.0, st.enemyHp(0), 1e-9);
        assertEquals(1_500.0, st.enemyHp(1), 1e-9);

        // 槽位 1 标记为死亡但保留非零 DP/HP，全体效果不得触碰死亡槽位。
        st.setEnemyDp(1, 500.0);
        st.setEnemyHp(1, 1_234.0);
        st.setEnemyBroken(1, false);
        st.setEnemyAlive(1, false);

        applier.applyPart(ctx, st, source(0), part(fixedHp, TargetType.ALL, List.of(0.5), ""), new ArrayList<>());
        assertEquals(1_000.0, st.enemyHp(0), 1e-9);
        assertEquals(375.0, st.enemyHp(2), 1e-9);
        assertEquals(1_234.0, st.enemyHp(1), 1e-9);

        applier.applyPart(ctx, st, source(0), part(dpBreak, TargetType.ALL, List.of(), ""), new ArrayList<>());
        assertEquals(0.0, st.enemyDp(0));
        assertTrue(st.enemyBroken(0));
        assertEquals(0.0, st.enemyDp(2));
        assertTrue(st.enemyBroken(2));
        assertEquals(500.0, st.enemyDp(1));
        assertFalse(st.enemyBroken(1));
    }

    @Test
    void enemyShieldReviveHealAndCountdownModesUpdateSlotsAndLogs() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        EnemySetup boss = shieldEnemy("shield-boss", List.of("Fire", "Ice"));
        EnemySetup minion = shieldEnemy("shield-minion", List.of("Fire", "Ice", "Thunder"));
        EnemySetup plain = shieldEnemy("plain-minion", null);
        Map<String, EnemySetup> summons = Map.of(
                "shield-minion", minion,
                "plain-minion", plain);
        BattleContext ctx = contextWith(
                StatusCatalog.empty(), boss, summons, ProbabilisticMode.PESSIMISTIC);
        EffectPrimitive revive = new EffectPrimitive.EnemyShieldAndSummon("Gimmick", EnemyGimmickMode.REVIVE_ESHIELD);
        EffectPrimitive heal = new EffectPrimitive.EnemyShieldAndSummon("Gimmick", EnemyGimmickMode.HEAL_ESHIELD);
        EffectPrimitive countdown = new EffectPrimitive.EnemyShieldAndSummon("Gimmick", EnemyGimmickMode.COUNTDOWN_START);

        // REVIVE_ESHIELD 优先取 EnemySetup.elementShield 的属性个数。
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setEnemyElementShieldRemaining(0, 0);
        List<TurnLogEntry> log = new ArrayList<>();
        applier.applyPart(ctx, st, source(0), partFull(revive, TargetType.SINGLE,
                List.of("Light"), List.of(), List.of(), List.of(),
                EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), log);
        assertEquals(2, st.enemyElementShieldRemaining(0));
        assertEquals(1, log.size());
        assertEquals("REVIVE_ESHIELD", ((TurnEventLog) log.get(0)).phase());

        // 召唤到槽位 1 的敌人按自身标签从 summonCatalog 查到 3 层护盾配置。
        st = new BattleSimulator().initialState(ctx).toMutable();
        assertEquals(1, st.summonEnemy(minion));
        st.setEnemyElementShieldRemaining(1, 0);
        st.setEnemyElementShieldRemaining(0, 0);
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, -2, EffectTiming.NONE, false),
                partFull(revive, TargetType.SINGLE, List.of("Fire"), List.of(), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        assertEquals(3, st.enemyElementShieldRemaining(1));
        assertEquals(0, st.enemyElementShieldRemaining(0));

        // 无 EnemySetup.elementShield 时依次回退到部位属性个数、四舍五入威力、默认 1。
        st = new BattleSimulator().initialState(ctx).toMutable();
        assertEquals(1, st.summonEnemy(plain));
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, -2, EffectTiming.NONE, false),
                partFull(revive, TargetType.SINGLE, List.of("Fire", "Dark"), List.of(5.0), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        assertEquals(2, st.enemyElementShieldRemaining(1));

        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, -2, EffectTiming.NONE, false),
                partFull(revive, TargetType.SINGLE, List.of(), List.of(2.6), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        assertEquals(3, st.enemyElementShieldRemaining(1));

        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, -2, EffectTiming.NONE, false),
                partFull(revive, TargetType.SINGLE, List.of(), List.of(), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        assertEquals(1, st.enemyElementShieldRemaining(1));

        // HEAL_ESHIELD 有 elementShield 配置时封顶层数，无配置时纯累加。
        st = new BattleSimulator().initialState(ctx).toMutable();
        st.setEnemyElementShieldRemaining(0, 1);
        log = new ArrayList<>();
        applier.applyPart(ctx, st, source(0), partFull(heal, TargetType.SINGLE,
                List.of(), List.of(3.0), List.of(), List.of(),
                EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), log);
        assertEquals(2, st.enemyElementShieldRemaining(0));
        assertEquals("HEAL_ESHIELD", ((TurnEventLog) log.getLast()).phase());

        assertEquals(1, st.summonEnemy(plain));
        st.setEnemyElementShieldRemaining(1, 4);
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, -2, EffectTiming.NONE, false),
                partFull(heal, TargetType.SINGLE, List.of(), List.of(2.0), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        assertEquals(6, st.enemyElementShieldRemaining(1));
        // power 为空时取 value 首个正数（4 -> 累加 4），皆无有效正数时兜底回复 1 层。
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, -2, EffectTiming.NONE, false),
                partFull(heal, TargetType.SINGLE, List.of(), List.of(), List.of(4.0), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        assertEquals(10, st.enemyElementShieldRemaining(1));
        applier.applyPart(ctx, st, new EffectSource(0, 1, 1, -2, EffectTiming.NONE, false),
                partFull(heal, TargetType.SINGLE, List.of(), List.of(), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        assertEquals(11, st.enemyElementShieldRemaining(1));

        // COUNTDOWN_START 依次取 power、value、exitVal，兜底 1 回合，并写入事件日志。
        st = new BattleSimulator().initialState(ctx).toMutable();
        log = new ArrayList<>();
        applier.applyPart(ctx, st, source(0), partFull(countdown, TargetType.SINGLE,
                List.of(), List.of(3.0), List.of(), List.of(),
                EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), log);
        assertEquals(3, st.enemyCountdownTurn(0));
        applier.applyPart(ctx, st, source(0), partFull(countdown, TargetType.SINGLE,
                List.of(), List.of(0.0), List.of(4.0), List.of(),
                EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), log);
        assertEquals(4, st.enemyCountdownTurn(0));
        applier.applyPart(ctx, st, source(0), partFull(countdown, TargetType.SINGLE,
                List.of(), List.of(), List.of(), List.of(),
                EffectExitCond.PLAYER_TURN_END, List.of(5), List.of(), List.of()), log);
        assertEquals(5, st.enemyCountdownTurn(0));
        applier.applyPart(ctx, st, source(0), partFull(countdown, TargetType.SINGLE,
                List.of(), List.of(), List.of(), List.of(),
                EffectExitCond.PLAYER_TURN_END, List.of(), List.of(), List.of()), log);
        assertEquals(1, st.enemyCountdownTurn(0));
        assertEquals(4, log.size());
        assertTrue(log.stream().allMatch(entry -> "COUNTDOWN_START".equals(((TurnEventLog) entry).phase())));

        // SUMMON 原有逻辑保持不变，按 strvalTexts 标签召唤并写入日志。
        st = new BattleSimulator().initialState(ctx).toMutable();
        log = new ArrayList<>();
        applier.applyPart(ctx, st, source(0), partFull(
                new EffectPrimitive.EnemyShieldAndSummon("Gimmick", EnemyGimmickMode.SUMMON),
                TargetType.SELF, List.of(), List.of(), List.of(), List.of(),
                EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of("plain-minion")), log);
        assertTrue(st.enemyAlive(1));
        assertEquals("plain-minion", st.enemyLabel(1));
        assertEquals(1, log.size());
        assertEquals("SUMMON", ((TurnEventLog) log.get(0)).phase());
    }

    @Test
    void statusAilmentHonorsDeterministicAndProbabilisticModes() {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);

        // 非随机异常在悲观/乐观口径下均必中，并透传属性掩码。
        for (ProbabilisticMode mode : List.of(ProbabilisticMode.PESSIMISTIC, ProbabilisticMode.OPTIMISTIC)) {
            MutableBattleState st = state();
            engine.applications.clear();
            BattleContext ctx = contextWith(catalog, null, Map.of(), mode);
            applier.applyPart(ctx, st, source(0), partWith(
                    new EffectPrimitive.StatusAilment("Stun", "Stun", false),
                    TargetType.SINGLE, List.of("Fire"), List.of(0.2), List.of(), "", List.of()), new ArrayList<>());
            assertEquals(1, engine.applications.size());
            StatusApplication app = engine.applications.getFirst();
            assertEquals(-1, app.targetIndex());
            assertEquals("SpecialStatus.Stun", app.statusLabel());
            assertEquals(StatusCatalog.ELEMENT_FIRE, app.elementMask());
        }

        // random=true 但部位 power 非空且插值 >= 1.0 时视为确定性异常，乐观/悲观均施加。
        for (ProbabilisticMode mode : List.of(ProbabilisticMode.PESSIMISTIC, ProbabilisticMode.OPTIMISTIC)) {
            engine.applications.clear();
            BattleContext ctx = contextWith(catalog, null, Map.of(), mode);
            applier.applyPart(ctx, state(), source(0), partWith(
                    new EffectPrimitive.StatusAilment("Stun", "Stun", true),
                    TargetType.SINGLE, List.of(), List.of(1.0), List.of(), "", List.of()), new ArrayList<>());
            assertEquals(1, engine.applications.size());
        }

        // ailmentKey 为空串时回退使用 sourceSkillType 解析状态类型。
        engine.applications.clear();
        applier.applyPart(ctx(), state(), source(0), part(
                new EffectPrimitive.StatusAilment("Virus", "", false),
                TargetType.SINGLE, List.of(1.0), ""), new ArrayList<>());
        // ctx() 为空目录，回退标签仍按回退类型 Virus 生成。
        assertEquals(1, engine.applications.size());
        assertEquals("SpecialStatus.Virus", engine.applications.getFirst().statusLabel());

        // 概率异常在悲观口径下：敌方对我方生效，我方对敌方跳过。
        BattleContext pessimistic = contextWith(catalog, null, Map.of(), ProbabilisticMode.PESSIMISTIC);
        engine.applications.clear();
        applier.applyPart(pessimistic, state(), source(0), part(
                new EffectPrimitive.StatusAilment("Stun", "Stun", true),
                TargetType.SINGLE, List.of(0.3), ""), new ArrayList<>());
        assertTrue(engine.applications.isEmpty());

        applier.applyPart(pessimistic, state(), new EffectSource(-1, 1, 1, 0, EffectTiming.NONE, false),
                part(new EffectPrimitive.StatusAilment("Stun", "Stun", true),
                        TargetType.ALLY_SINGLE, List.of(0.3), ""), new ArrayList<>());
        assertEquals(1, engine.applications.size());
        assertEquals(0, engine.applications.getFirst().targetIndex());

        // 概率异常在乐观口径下：我方对敌方生效，敌方对我方跳过。
        BattleContext optimistic = contextWith(catalog, null, Map.of(), ProbabilisticMode.OPTIMISTIC);
        engine.applications.clear();
        applier.applyPart(optimistic, state(), new EffectSource(-1, 1, 1, 0, EffectTiming.NONE, false),
                part(new EffectPrimitive.StatusAilment("Stun", "Stun", true),
                        TargetType.ALLY_SINGLE, List.of(0.3), ""), new ArrayList<>());
        assertTrue(engine.applications.isEmpty());

        applier.applyPart(optimistic, state(), source(0), part(
                new EffectPrimitive.StatusAilment("Stun", "Stun", true),
                TargetType.SINGLE, List.of(0.3), ""), new ArrayList<>());
        assertEquals(1, engine.applications.size());
        assertEquals(-1, engine.applications.getFirst().targetIndex());
    }

    @Test
    void statusAilmentConsumesDebuffGuardAndIncrementsInfantilizedLevel() {
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(statusEngine);
        BattleContext ctx = context(catalog);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        List<TurnLogEntry> log = new ArrayList<>();

        // 通过 DefenseUtility 施加 2 次 COUNT 型减益守护。
        applier.applyPart(ctx, st, source(0), partFull(
                new EffectPrimitive.DefenseUtility("DebuffGuard", DefenseUtilityMode.DEBUFF_GUARD, false),
                TargetType.SELF, List.of(), List.of(1.0), List.of(), List.of(),
                EffectExitCond.COUNT, List.of(2), List.of(), List.of()), log);
        assertEquals(1, st.statusCount());
        assertEquals(EffectExitCond.COUNT.ordinal(), st.statusExitCond(0));
        assertEquals(2, st.statusRemaining(0));

        CompiledSkillPart enemyStun = part(
                new EffectPrimitive.StatusAilment("Stun", "Stun", false),
                TargetType.ALLY_SINGLE, List.of(1.0), "");
        EffectSource enemySource = new EffectSource(-1, 1, 1, 0, EffectTiming.NONE, false);
        int stunId = catalog.findByLabel("SpecialStatus.Stun").orElseThrow().id();

        // 前两次敌方异常被减益守护抵消并消耗层数，第三次守护耗尽后 Stun 成功入池。
        applier.applyPart(ctx, st, enemySource, enemyStun, log);
        assertEquals(1, st.statusCount());
        assertEquals(1, st.statusRemaining(0));
        assertEquals(EffectExitCond.COUNT.ordinal(), st.statusExitCond(0));

        applier.applyPart(ctx, st, enemySource, enemyStun, log);
        assertEquals(0, st.statusCount());

        applier.applyPart(ctx, st, enemySource, enemyStun, log);
        assertEquals(1, st.statusCount());
        assertEquals(stunId, st.statusId(0));

        // Infantilized 在写入状态的同时按 value（缺省 1）累加目标退化等级，兼容我方与敌方索引。
        MutableBattleState infState = new BattleSimulator().initialState(ctx).toMutable();
        EffectPrimitive infantilized = new EffectPrimitive.StatusAilment("Infantilized", "Infantilized", false);
        applier.applyPart(ctx, infState, new EffectSource(0, 1, 1, 1, EffectTiming.NONE, false),
                partFull(infantilized, TargetType.ALLY_SINGLE, List.of(), List.of(), List.of(2.0), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), log);
        assertEquals(2, infState.infantilizedLevel(1));
        applier.applyPart(ctx, infState, new EffectSource(0, 1, 1, 1, EffectTiming.NONE, false),
                partFull(infantilized, TargetType.ALLY_SINGLE, List.of(), List.of(), List.of(), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), log);
        assertEquals(3, infState.infantilizedLevel(1));

        applier.applyPart(ctx, infState, new EffectSource(0, 1, 1, -1, EffectTiming.NONE, false),
                partFull(infantilized, TargetType.SINGLE, List.of(), List.of(), List.of(2.0), List.of(),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), log);
        assertEquals(2, infState.infantilizedLevel(-1));
    }

    @Test
    void skillFormControlWritesBranchAndStrvalOverridesWithGuards() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        BattleContext ctx = ctx();
        EffectPrimitive condition = new EffectPrimitive.SkillFormControl("Form", SkillFormMode.SKILL_CONDITION);
        EffectPrimitive switchForm = new EffectPrimitive.SkillFormControl("Form", SkillFormMode.SKILL_SWITCH);
        EffectSource baseSource = new EffectSource(0, 500, 1, -1, EffectTiming.NONE, false);

        // SKILL_CONDITION 按 DSL 条件选择首个成立分支（Turn=1 时选中 512）。
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setTurn(1);
        List<CompiledSkill> condBranches = List.of(
                branchSkill(511, "Turn()==2", "Fire"),
                branchSkill(512, "Turn()==1", "Ice"),
                branchSkill(513, "", "Dark"));
        applier.applyPart(ctx, st, baseSource, partWith(condition, TargetType.SELF,
                List.of(), List.of(), List.of(), "", condBranches), new ArrayList<>());
        assertEquals(512, st.skillFormOverride(0, 500));

        // 所有分支条件均不成立时回退到第一个分支。
        st = new BattleSimulator().initialState(ctx).toMutable();
        st.setTurn(1);
        applier.applyPart(ctx, st, baseSource, partWith(condition, TargetType.SELF,
                List.of(), List.of(), List.of(), "",
                List.of(branchSkill(521, "Turn()==5", "Fire"), branchSkill(522, "Turn()==6", "Ice"))),
                new ArrayList<>());
        assertEquals(521, st.skillFormOverride(0, 500));

        // SKILL_SWITCH 带 selectedElement 时优先匹配分支属性，而非首个空条件分支。
        List<CompiledSkill> elemBranches = List.of(
                branchSkill(531, "", "Fire"),
                branchSkill(532, "", "Dark"));
        st = new BattleSimulator().initialState(ctx).toMutable();
        EffectSource darkSource = new EffectSource(0, 500, 1, -1, EffectTiming.NONE, false, "dark");
        applier.applyPart(ctx, st, darkSource, partWith(switchForm, TargetType.SELF,
                List.of(), List.of(), List.of(), "", elemBranches), new ArrayList<>());
        assertEquals(532, st.skillFormOverride(0, 500));

        // 非 SKILL_SWITCH 模式不按 selectedElement 优先匹配，仍按条件顺序选择。
        st = new BattleSimulator().initialState(ctx).toMutable();
        applier.applyPart(ctx, st, darkSource, partWith(condition, TargetType.SELF,
                List.of(), List.of(), List.of(), "", elemBranches), new ArrayList<>());
        assertEquals(531, st.skillFormOverride(0, 500));

        // 无分支时回退 strval：TargetType.NONE 触发 owner 回退写入，ALLY_SINGLE 写入指定成员。
        st = new BattleSimulator().initialState(ctx).toMutable();
        applier.applyPart(ctx, st, new EffectSource(1, 500, 1, -1, EffectTiming.NONE, false),
                partFull(condition, TargetType.NONE, List.of(), List.of(), List.of(), List.of(777),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        assertEquals(777, st.skillFormOverride(1, 500));
        assertEquals(0, st.skillFormOverride(0, 500));

        applier.applyPart(ctx, st, new EffectSource(0, 500, 1, 2, EffectTiming.NONE, false),
                partFull(condition, TargetType.ALLY_SINGLE, List.of(), List.of(), List.of(), List.of(888),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        assertEquals(888, st.skillFormOverride(2, 500));

        // 防御性守卫：source.skillId<=0、覆盖目标与源技能相同、strval 非正数、非我方目标均不写入。
        MutableBattleState guarded = new BattleSimulator().initialState(ctx).toMutable();
        CompiledSkillPart strvalPart = partFull(condition, TargetType.SELF,
                List.of(), List.of(), List.of(), List.of(777),
                EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of());
        applier.applyPart(ctx, guarded, new EffectSource(0, 0, 1, -1, EffectTiming.NONE, false),
                strvalPart, new ArrayList<>());
        applier.applyPart(ctx, guarded, new EffectSource(0, 777, 1, -1, EffectTiming.NONE, false),
                strvalPart, new ArrayList<>());
        applier.applyPart(ctx, guarded, baseSource, partFull(condition, TargetType.SELF,
                List.of(), List.of(), List.of(), List.of(0),
                EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        applier.applyPart(ctx, guarded, new EffectSource(-1, 500, 1, -1, EffectTiming.NONE, false),
                partFull(condition, TargetType.SINGLE, List.of(), List.of(), List.of(), List.of(777),
                        EffectExitCond.PLAYER_TURN_END, List.of(2), List.of(), List.of()), new ArrayList<>());
        assertEquals(0, guarded.skillFormOverrideCount());
    }

    /** 构造驱散测试用状态定义：按 category 区分增益/减益，limitCategory 取类型名避免混组。 */
    private static SpecialStatusIr dispelStatus(int id, String type, String category) {
        return new SpecialStatusIr(
                id, id - 245000000, "SpecialStatus." + type, type, "None", category, type,
                false, false, false, false, false, false);
    }

    /** 在成员 1 身上按固定顺序放入 2 个增益和 2 个减益（末尾为减益，逆序驱散先命中 DebuffB）。 */
    private static MutableBattleState seedDispelTargets(StatusCatalog catalog) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 20, 1000, 1000);
        BattleContext ctx = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(), List.of(), catalog, 20);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.addStatus(245000001, 10.0, 3, 0, 1, false, EffectExitCond.PLAYER_TURN_END);
        st.addStatus(245000101, 10.0, 3, 0, 1, false, EffectExitCond.PLAYER_TURN_END);
        st.addStatus(245000002, 10.0, 3, 0, 1, false, EffectExitCond.PLAYER_TURN_END);
        st.addStatus(245000102, 10.0, 3, 0, 1, false, EffectExitCond.PLAYER_TURN_END);
        return st;
    }

    /** 判断状态池中是否存在指定状态 ID。 */
    private static boolean hasStatusId(MutableBattleState st, int statusId) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusId(index) == statusId) {
                return true;
            }
        }
        return false;
    }

    /** 构造带指定属性护盾（可为 null）的敌方配置。 */
    private static EnemySetup shieldEnemy(String label, List<String> shieldElements) {
        return new EnemySetup(
                label, 200, 1.0, 0, 0, 10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 5_000L, label, false)),
                List.of(new EnemyBarIr("hp", 20_000L, label, false)),
                shieldElements == null ? null : new ElementShieldIr(0.5, 50_000L, shieldElements),
                1.0, 3.0, 1, 100);
    }

    /** 构造可完整指定属性、威力、数值、strval、生命周期、分支与字符串参数的部位。 */
    private static CompiledSkillPart partFull(
            EffectPrimitive primitive,
            TargetType target,
            List<String> elements,
            List<Double> power,
            List<Double> value,
            List<Integer> strval,
            EffectExitCond exitCond,
            List<Integer> exitVal,
            List<CompiledSkill> branches,
            List<String> strvalTexts) {
        return new CompiledSkillPart(
                "test", primitive, target, "", elements, power, value, strval,
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, exitCond, exitVal),
                branches, strvalTexts);
    }

    /** 构造带指定触发条件与攻击属性的分支子技能。 */
    private static CompiledSkill branchSkill(int id, String cond, String element) {
        return new CompiledSkill(
                id, "branch-" + id,
                new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                1, TargetType.SINGLE, com.hbr.planner.model.ir.ConsumeType.SP, 0, 10, 0,
                false, false, List.of(1), null, cond, "", "", List.of(),
                List.of(), List.of(attackPart(element)), List.of());
    }

    /** 构造支持指定敌方配置、召唤目录与概率口径的上下文。 */
    private static BattleContext contextWith(
            StatusCatalog catalog,
            EnemySetup enemy,
            Map<String, EnemySetup> summonCatalog,
            ProbabilisticMode probabilisticMode) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 20, 1000, 1000);
        return new BattleContext(
                base.mode(), base.config(), base.party(),
                enemy != null ? enemy : base.enemy(),
                List.of(), catalog, 20, summonCatalog, SynchroConfig.NONE,
                IncomingDamageMode.AVERAGE, probabilisticMode);
    }

    /** 构造带属性、威力、数值、目标条件与嵌套分支的部位。 */
    private static CompiledSkillPart partWith(
            EffectPrimitive primitive,
            TargetType target,
            List<String> elements,
            List<Double> power,
            List<Double> value,
            String targetCondition,
            List<CompiledSkill> branches) {
        return new CompiledSkillPart(
                "test", primitive, target, "", elements, power, value, List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", targetCondition, List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.PLAYER_TURN_END, List.of(2)),
                branches);
    }

    /** 构造指定属性的攻击部位。 */
    private static CompiledSkillPart attackPart(String element) {
        return new CompiledSkillPart(
                "attack",
                new EffectPrimitive.SkillAttack("Attack", com.hbr.planner.model.ir.AttackVariant.STANDARD),
                TargetType.SINGLE, "", List.of(element), List.of(100.0), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
    }

    /** 构造指定前后置与攻击部位的技能。 */
    private static CompiledSkill skillWithParts(
            int id,
            List<CompiledSkillPart> pre,
            List<CompiledSkillPart> attack,
            List<CompiledSkillPart> post) {
        return new CompiledSkill(
                id, "skill-" + id,
                new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                1, TargetType.SINGLE, com.hbr.planner.model.ir.ConsumeType.SP, 0, 10, 0,
                false, false, List.of(1), null, "", "", "", List.of(), pre, attack, post);
    }

    /** 构造仅在 SKILL_SWITCH 嵌套分支中携带 Light 属性的技能。 */
    private static CompiledSkill switchSkillWithLightBranch() {
        CompiledSkill lightBranch = skillWithParts(910, List.of(), List.of(attackPart("Light")), List.of());
        CompiledSkillPart switchPart = partWith(
                new EffectPrimitive.SkillFormControl("SkillSwitch", SkillFormMode.SKILL_SWITCH),
                TargetType.SELF,
                List.of(),
                List.of(),
                List.of(),
                "",
                List.of(lightBranch));
        return skillWithParts(900, List.of(switchPart), List.of(), List.of());
    }

    /** 构造按顺序指定前若干名成员属性的上下文。 */
    private static BattleContext ctxWithElements(String... elements) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 20, 1000, 1000);
        List<com.hbr.planner.simulator.PartyMember> party = new ArrayList<>();
        for (int index = 0; index < base.party().size(); index++) {
            var member = base.party().get(index);
            String element = index < elements.length ? elements[index] : member.element();
            party.add(new com.hbr.planner.simulator.PartyMember(
                    member.index(), member.characterLabel(), member.styleId(), member.role(),
                    element, member.weaponType(), member.stats(), member.skills(),
                    member.passives(), member.equipment(), member.limitBreak()));
        }
        return new BattleContext(base.mode(), base.config(), party, base.enemy(),
                List.of(), base.statusCatalog(), 20);
    }

    /** 构造首位成员携带指定技能配置的上下文。 */
    private static BattleContext ctxWithSkills(List<com.hbr.planner.simulator.SkillLoadout> loadouts) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 20, 1000, 1000);
        var member = base.party().get(0);
        var partyMember = new com.hbr.planner.simulator.PartyMember(
                member.index(), member.characterLabel(), member.styleId(), member.role(),
                member.element(), member.weaponType(), member.stats(), loadouts,
                member.passives(), member.equipment(), member.limitBreak());
        var party = new ArrayList<>(base.party());
        party.set(0, partyMember);
        return new BattleContext(base.mode(), base.config(), party, base.enemy(),
                List.of(), base.statusCatalog(), 20);
    }

    private static CompiledSkillPart part(
            EffectPrimitive primitive, TargetType target, List<Double> power, String condition) {
        return part(primitive, target, power, condition, EffectExitCond.PLAYER_TURN_END);
    }

    private static CompiledSkillPart part(
            EffectPrimitive primitive,
            TargetType target,
            List<Double> power,
            String condition,
            EffectExitCond exitCond) {
        return new CompiledSkillPart(
                "test", primitive, target, "", List.of(), power, List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), condition, "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, exitCond, List.of(2)));
    }

    private static SpecialStatusIr status(int id, String label, String type) {
        return new SpecialStatusIr(id, id - 244000000, label, type, "None", "Buff", type,
                false, false, false, false, false, false);
    }

    private static EffectSource source(int owner) {
        return new EffectSource(owner, 1, 1, BattleRuntimeState.ENEMY_TARGET_INDEX, EffectTiming.ON_BATTLE_START, false);
    }

    private static BattleContext ctx() {
        return context(StatusCatalog.empty());
    }

    private static BattleContext context(StatusCatalog catalog) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 20, 1000, 1000);
        return new BattleContext(base.mode(), base.config(), base.party(), base.enemy(), List.of(), catalog, 20);
    }

    private static BattleContext ctxWithSkillUses(int uses) {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 20, 1000, 1000);
        var member = base.party().get(0);
        var skill = new com.hbr.planner.model.ir.CompiledSkill(
                900, "skill", new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                new com.hbr.planner.model.ir.LocalizedText("", "", ""), 1,
                TargetType.SINGLE, com.hbr.planner.model.ir.ConsumeType.SP, 0, 1, 0,
                false, false, List.of(uses), null, "", "", "", List.of(),
                List.of(), List.of(), List.of());
        var loadout = new com.hbr.planner.simulator.SkillLoadout(skill, 1, uses);
        var partyMember = new com.hbr.planner.simulator.PartyMember(
                member.index(), member.characterLabel(), member.styleId(), member.role(),
                member.element(), member.weaponType(), member.stats(), List.of(loadout),
                List.of(), member.equipment(), member.limitBreak());
        var party = new ArrayList<>(base.party());
        party.set(0, partyMember);
        return new BattleContext(base.mode(), base.config(), party, base.enemy(),
                List.of(), base.statusCatalog(), 20);
    }

    private static MutableBattleState state() {
        return new BattleSimulator().initialState(ctx()).toMutable();
    }

    @Test
    void healDpReviveFlatUsesPowerWhenValueIsZeroPlaceholder() {
        RecordingStatusEngine engine = new RecordingStatusEngine();
        DefaultEffectApplier applier = new DefaultEffectApplier(engine);
        MutableBattleState st = new BattleSimulator().initialState(ctx()).toMutable();
        st.setDp(0, 0.0);
        st.setHp(0, 0.0);

        CompiledSkillPart revive = new CompiledSkillPart(
                "ReviveDp",
                new EffectPrimitive.HealDp("ReviveDp", com.hbr.planner.model.ir.HealDpMode.REVIVE_FLAT, false),
                TargetType.SELF,
                "",
                List.of(),
                List.of(1169.0, 3507.0),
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
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));

        applier.applyPart(ctx(), st, source(0), revive, new ArrayList<>());

        assertEquals(1169.0, st.dp(0), 1e-6, "value=[0.0,0.0] 占位时应读取 power 插值治疗量");
        assertEquals(1.0, st.hp(0), 1e-6, "REVIVE_FLAT 应复活倒地目标至至少 1 HP");
    }

    private static final class RecordingStatusEngine implements StatusEngine {
        private final List<StatusApplication> applications = new ArrayList<>();
        private final List<String> dispels = new ArrayList<>();

        @Override
        public void apply(BattleContext ctx, MutableBattleState st, StatusApplication application) {
            applications.add(application);
        }

        @Override
        public ModifierSnapshot modifiersFor(
                BattleContext ctx, MutableBattleState st, int attackerIndex, AttackProfile profile) {
            return ModifierSnapshot.empty();
        }

        @Override
        public void onAttackSkillUsed(
                BattleContext ctx, MutableBattleState st, int attackerIndex, AttackProfile profile) {
        }

        @Override
        public void onPlayerTurnEnd(BattleContext ctx, MutableBattleState st, TurnKind turnKind, int actorMask) {
        }

        @Override
        public void onEnemyTurnEnd(BattleContext ctx, MutableBattleState st) {
        }

        @Override
        public int dispel(
                BattleContext ctx, MutableBattleState st, int targetIndex,
                boolean buffs, boolean debuffs, int maxCount) {
            dispels.add(targetIndex + ":" + buffs + ":" + debuffs + ":" + maxCount);
            return 0;
        }
    }

    @Test
    void healDpAppliesHighBoostMultiplierAndMoraleClampsAtTen() {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 10, 10_000.0, 10_000.0);
        com.hbr.planner.simulator.PartyMember m0 = base.party().getFirst();
        com.hbr.planner.simulator.PartyMember synchroMember = new com.hbr.planner.simulator.PartyMember(
                m0.index(), m0.characterLabel(), m0.styleId(), m0.role(), "Fire", m0.weaponType(),
                m0.stats(), m0.skills(), m0.passives(), m0.equipment(), m0.limitBreak(), m0.initialSpBonus(),
                "31A", List.of("Fire"));
        BattleContext ctx = new BattleContext(
                base.mode(), base.config(), List.of(synchroMember), base.enemy(), base.activeRules(),
                StatusCatalog.empty(), base.maxTurns(), java.util.Map.of(),
                new com.hbr.planner.simulator.SynchroConfig("31A", 500.0),
                com.hbr.planner.simulator.IncomingDamageMode.AVERAGE,
                com.hbr.planner.simulator.ProbabilisticMode.PESSIMISTIC,
                List.of(),
                com.hbr.planner.simulator.ElementTranscendenceConfig.NONE);
        DefaultEffectApplier applier = new DefaultEffectApplier(new DefaultStatusEngine());
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setDp(0, 1000.0);

        CompiledSkillPart healPart = partFull(
                new EffectPrimitive.HealDp("HealDp", com.hbr.planner.model.ir.HealDpMode.FLAT, false),
                TargetType.SELF, List.of(), List.of(1000.0), List.of(), List.of(),
                EffectExitCond.NONE, List.of(), List.of(), List.of());
        applier.applyPart(ctx, st, source(0), healPart, new ArrayList<>());
        assertEquals(2500.0, st.dp(0), 1e-6, "高阶增强下 DP 回复应为 1000 * 1.5 = 1500");

        // 士气上限 10 层
        CompiledSkillPart moralePart = partFull(
                new EffectPrimitive.ResourceGaugeBuff("Morale", "Morale"),
                TargetType.SELF, List.of(), List.of(12.0), List.of(), List.of(),
                EffectExitCond.ETERNAL, List.of(), List.of(), List.of());
        applier.applyPart(ctx, st, source(0), moralePart, new ArrayList<>());
        assertEquals(10, st.morale(0), "士气叠加应夹紧在 10 层");
    }

    @Test
    void extraEffectIgnoresSkillLevelAndOrbEnhancementBoostsHealDp() {
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 10, 10_000.0, 10_000.0);
        com.hbr.planner.simulator.PartyMember m0 = base.party().getFirst();
        com.hbr.planner.simulator.PartyMember orbMember = new com.hbr.planner.simulator.PartyMember(
                m0.index(), m0.characterLabel(), m0.styleId(), m0.role(), "Fire", m0.weaponType(),
                m0.stats(), m0.skills(), m0.passives(), m0.equipment(), m0.limitBreak(), m0.initialSpBonus(),
                m0.team(), m0.elements(), new com.hbr.planner.simulator.OrbEnhancementConfig(0, 0, 0, 5, 0, 0));
        BattleContext ctx = new BattleContext(
                base.mode(), base.config(), List.of(orbMember), base.enemy(), base.activeRules(),
                StatusCatalog.empty(), base.maxTurns());
        DefaultEffectApplier applier = new DefaultEffectApplier(new DefaultStatusEngine());

        // 回复宝珠 Lv5 应高于无宝珠（diffForMax=100）
        MutableBattleState stOrb = new BattleSimulator().initialState(ctx).toMutable();
        stOrb.setDp(0, 0.0);
        CompiledSkillPart healPart = new CompiledSkillPart(
                "HealDp",
                new EffectPrimitive.HealDp("HealDp", com.hbr.planner.model.ir.HealDpMode.FLAT, false),
                TargetType.SELF, "", List.of(), List.of(500.0, 1000.0), List.of(), List.of(),
                0, 100, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()),
                List.of(), List.of(), false);
        applier.applyPart(ctx, stOrb, new EffectSource(0, 1, 10, -1, EffectTiming.NONE, false), healPart, new ArrayList<>());
        double withOrb = stOrb.dp(0);

        MutableBattleState stNoOrb = new BattleSimulator().initialState(base).toMutable();
        stNoOrb.setDp(0, 0.0);
        applier.applyPart(base, stNoOrb, new EffectSource(0, 1, 10, -1, EffectTiming.NONE, false), healPart, new ArrayList<>());
        assertTrue(withOrb > stNoOrb.dp(0), "回复宝珠 Lv5 应提升回复量: withOrb=" + withOrb + ", noOrb=" + stNoOrb.dp(0));

        // extraEffect=true 不随技能等级提升
        RecordingStatusEngine rec = new RecordingStatusEngine();
        DefaultEffectApplier recApplier = new DefaultEffectApplier(rec);
        CompiledSkillPart extraBuff = new CompiledSkillPart(
                "AttackUp",
                new EffectPrimitive.AttackModifier("AttackUp", com.hbr.planner.model.ir.AttackModMode.ATTACK_UP, false),
                TargetType.SELF, "", List.of(), List.of(0.3, 0.6), List.of(), List.of(),
                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.COUNT, List.of(1)),
                List.of(), List.of(), true);
        recApplier.applyPart(base, stNoOrb, new EffectSource(0, 1, 10, -1, EffectTiming.NONE, false), extraBuff, new ArrayList<>());
        assertEquals(30.0, rec.applications.getFirst().value(), 1e-9, "extraEffect=true 时技能 10 级仍应取基础值 30%");
    }
}
