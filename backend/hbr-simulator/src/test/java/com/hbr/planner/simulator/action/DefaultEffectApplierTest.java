package com.hbr.planner.simulator.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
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
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import java.util.ArrayList;
import java.util.List;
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
        List<EffectPrimitive> noOps = List.of(
                new EffectPrimitive.StatusAilment("Ailment", "Poison", false),
                new EffectPrimitive.SkillFormControl("Form", com.hbr.planner.model.ir.SkillFormMode.SKILL_SWITCH),
                new EffectPrimitive.EnemyShieldAndSummon("Gimmick", com.hbr.planner.model.ir.EnemyGimmickMode.SUMMON),
                new EffectPrimitive.ExplicitNoOp("NoOp", com.hbr.planner.model.ir.NoOpReason.VISUAL_ONLY));
        for (EffectPrimitive primitive : noOps) {
            applier.applyPart(ctx(), st, source(0), part(primitive, TargetType.SINGLE, List.of(1.0), ""), new ArrayList<>());
        }
        assertTrue(engine.applications.isEmpty());
        assertTrue(engine.dispels.isEmpty());
        assertEquals(0, st.extraTurnMask());
        assertEquals(1000.0, st.enemyDp());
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
}
