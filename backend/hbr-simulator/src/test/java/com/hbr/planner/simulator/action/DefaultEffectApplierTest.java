package com.hbr.planner.simulator.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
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
                new EffectPrimitive.ModifyEp("Ep", com.hbr.planner.model.ir.EpModifyMode.HEAL),
                new EffectPrimitive.FunnelEffect("Funnel", false),
                new EffectPrimitive.ResourceGaugeBuff("Resource", "morale"),
                new EffectPrimitive.BuffDebuffAmplifier("Amplifier", com.hbr.planner.model.ir.AmplifierMode.GIVE_ATTACK_BUFF_UP),
                new EffectPrimitive.DefenseUtility("Defense", com.hbr.planner.model.ir.DefenseUtilityMode.INVINCIBLE, false),
                new EffectPrimitive.StatusAilment("Ailment", "Poison", false),
                new EffectPrimitive.AdditionalHitTrigger("Trigger", "OnHit"),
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
