package com.hbr.planner.simulator.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.AmplifierMode;
import com.hbr.planner.model.ir.AttackModMode;
import com.hbr.planner.model.ir.AttackVariant;
import com.hbr.planner.model.ir.ChargeModMode;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.CritModMode;
import com.hbr.planner.model.ir.DefenseModMode;
import com.hbr.planner.model.ir.DefenseUtilityMode;
import com.hbr.planner.model.ir.DestructionModMode;
import com.hbr.planner.model.ir.DispelMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.EpModifyMode;
import com.hbr.planner.model.ir.ExtraTurnMode;
import com.hbr.planner.model.ir.HealDpMode;
import com.hbr.planner.model.ir.NoOpReason;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.ResistModMode;
import com.hbr.planner.model.ir.SkillCountMode;
import com.hbr.planner.model.ir.SkillFormMode;
import com.hbr.planner.model.ir.SpModifyMode;
import com.hbr.planner.model.ir.StatTarget;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.model.ir.TokenModMode;
import com.hbr.planner.model.ir.ZoneModMode;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * P3-1 门禁测试：校验全部 28 种 {@link EffectPrimitive} 中，除显式豁免项外均产生可观测状态变化。
 */
class EffectPrimitiveRuntimeGateTest {

    /**
     * 明确豁免在 {@link DefaultEffectApplier} 层不直接修改状态的原语：
     * <ul>
     *   <li>{@code NormalAttack} / {@code SkillAttack}：由 {@code DefaultActionResolver} 攻击管线结算。</li>
     *   <li>{@code ExplicitNoOp}：编译器显式标记的空操作。</li>
     *   <li>{@code DefenseUtility} / {@code StatusAilment} / {@code EnemyShieldAndSummon}：V2 敌方回合与概率异常/机关。</li>
     * </ul>
     */
    private static final Map<Class<? extends EffectPrimitive>, String> EXEMPT_PRIMITIVES = Map.of(
            EffectPrimitive.NormalAttack.class, "handled by DefaultActionResolver",
            EffectPrimitive.SkillAttack.class, "handled by DefaultActionResolver",
            EffectPrimitive.ExplicitNoOp.class, "explicit compiler no-op",
            EffectPrimitive.DefenseUtility.class, "V2 defensive utility",
            EffectPrimitive.StatusAilment.class, "V2 probabilistic ailment",
            EffectPrimitive.EnemyShieldAndSummon.class, "V2 enemy gimmick (shield ignore handled in resolver)");

    @Test
    void everyNonExemptPrimitiveProducesObservableStateEffect() {
        List<EffectPrimitive> samples = List.of(
                new EffectPrimitive.NormalAttack("Normal"),
                new EffectPrimitive.SkillAttack("Attack", AttackVariant.STANDARD),
                new EffectPrimitive.HealDp("HealDp", HealDpMode.FLAT, false),
                new EffectPrimitive.ModifySp("SpHeal", SpModifyMode.HEAL, false),
                new EffectPrimitive.ModifyEp("EpHeal", EpModifyMode.HEAL),
                new EffectPrimitive.ModifyOverDrive("OdUp", OdModifyMode.POINT_UP, false),
                new EffectPrimitive.AttackModifier("AttackUp", AttackModMode.ATTACK_UP, false),
                new EffectPrimitive.DefenseModifier("DefenseDown", DefenseModMode.DEFENSE_DOWN, false),
                new EffectPrimitive.CriticalModifier("CritUp", CritModMode.RATE_UP, false),
                new EffectPrimitive.MindEyeModifier("MindEye"),
                new EffectPrimitive.ChargeModifier("Charge", ChargeModMode.BUFF_CHARGE),
                new EffectPrimitive.FunnelEffect("Funnel", false),
                new EffectPrimitive.ZoneEffect("Zone", ZoneModMode.SET_ZONE, false),
                new EffectPrimitive.WeaknessAndResistModifier("Fragile", ResistModMode.FRAGILE, false),
                new EffectPrimitive.DestructionRateModifier("RateUp", DestructionModMode.RATE_UP, false),
                new EffectPrimitive.AdditionalTurnEffect("Extra", ExtraTurnMode.ADDITIONAL_TURN, false),
                new EffectPrimitive.TokenEffect("Token", TokenModMode.SET),
                new EffectPrimitive.ResourceGaugeBuff("Morale", "Morale"),
                new EffectPrimitive.StatParamModifier("Stat", StatTarget.POWER, true, true, ""),
                new EffectPrimitive.BuffDebuffAmplifier("Amp", AmplifierMode.GIVE_ATTACK_BUFF_UP),
                new EffectPrimitive.DefenseUtility("DefUtil", DefenseUtilityMode.INVINCIBLE, false),
                new EffectPrimitive.StatusAilment("Ailment", "Poison", false),
                new EffectPrimitive.DispelEffect("Dispel", DispelMode.REMOVE_BUFF),
                new EffectPrimitive.SkillCountModifier("Count", SkillCountMode.CONSUME_USED_COUNT),
                new EffectPrimitive.AdditionalHitTrigger("Trigger", "Breaking"),
                new EffectPrimitive.SkillFormControl("Form", SkillFormMode.SKILL_SWITCH),
                new EffectPrimitive.EnemyShieldAndSummon("Gimmick", EnemyGimmickMode.SUMMON),
                new EffectPrimitive.ExplicitNoOp("NoOp", NoOpReason.VISUAL_ONLY));

        Set<Class<?>> permitted = new LinkedHashSet<>(Arrays.asList(EffectPrimitive.class.getPermittedSubclasses()));
        Set<Class<?>> tested = new LinkedHashSet<>();
        for (EffectPrimitive sample : samples) {
            tested.add(sample.getClass());
        }
        assertEquals(permitted, tested, "门禁测试必须覆盖 EffectPrimitive 的全部密封子类型");

        StatusCatalog catalog = StatusCatalog.from(CompiledDataFixtures.load().specialStatuses());
        BattleContext base = BattleContext.dummy(BattleMode.NORMAL, 10, 10_000, 10_000);
        var dummySkill = new com.hbr.planner.model.ir.CompiledSkill(
                901, "gate-skill",
                new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                1, TargetType.SINGLE, com.hbr.planner.model.ir.ConsumeType.SP, 0, 1, 0,
                false, false, List.of(3), null, "", "", "", List.of(),
                List.of(), List.of(), List.of());
        var m0 = base.party().get(0);
        var equipped = new com.hbr.planner.simulator.PartyMember(
                m0.index(), m0.characterLabel(), m0.styleId(), m0.role(), m0.element(), m0.weaponType(),
                m0.stats(), List.of(new com.hbr.planner.simulator.SkillLoadout(dummySkill, 1, 3)),
                m0.passives(), m0.equipment(), m0.limitBreak());
        List<com.hbr.planner.simulator.PartyMember> party = new ArrayList<>(base.party());
        party.set(0, equipped);
        BattleContext ctx = new BattleContext(
                base.mode(), base.config(), party, base.enemy(), List.of(), catalog, 10);

        List<String> failures = new ArrayList<>();
        for (EffectPrimitive primitive : samples) {
            if (EXEMPT_PRIMITIVES.containsKey(primitive.getClass())) {
                continue;
            }
            RecordingStatusEngine engine = new RecordingStatusEngine();
            DefaultEffectApplier applier = new DefaultEffectApplier(engine);
            MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
            st.setDp(0, 5_000.0); // 让 HealDp 有增长空间
            long beforeHash = st.freeze().stateHash();

            if (primitive instanceof EffectPrimitive.SkillFormControl) {
                var branch = new com.hbr.planner.model.ir.CompiledSkill(
                        999, "gate-branch",
                        new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                        new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                        1, TargetType.SELF, com.hbr.planner.model.ir.ConsumeType.SP, 0, 1, 0,
                        false, false, List.of(-1), null, "", "", "", List.of(),
                        List.of(new CompiledSkillPart(
                                "branch-sp",
                                new EffectPrimitive.ModifySp("SpHeal", SpModifyMode.HEAL, false),
                                TargetType.SELF, "", List.of(), List.of(2.0), List.of(), List.of(),
                                0, 0, null, null, List.of(), List.of(), "", "", "", List.of(),
                                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()))),
                        List.of(), List.of());
                var formPart = new CompiledSkillPart(
                        "gate-form", primitive, TargetType.SELF, "", List.of(),
                        List.of(), List.of(), List.of(), 0, 0, null, null,
                        List.of(), List.of(), "", "", "", List.of(),
                        new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()),
                        List.of(branch));
                var formSkill = new com.hbr.planner.model.ir.CompiledSkill(
                        902, "gate-form-skill",
                        new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                        new com.hbr.planner.model.ir.LocalizedText("", "", ""),
                        1, TargetType.SELF, com.hbr.planner.model.ir.ConsumeType.SP, 0, 1, 0,
                        false, false, List.of(-1), null, "", "", "", List.of(),
                        List.of(formPart), List.of(), List.of());
                var fm0 = ctx.party().get(0);
                var formEquipped = new com.hbr.planner.simulator.PartyMember(
                        fm0.index(), fm0.characterLabel(), fm0.styleId(), fm0.role(), fm0.element(), fm0.weaponType(),
                        fm0.stats(), List.of(new com.hbr.planner.simulator.SkillLoadout(formSkill, 1, -1)),
                        fm0.passives(), fm0.equipment(), fm0.limitBreak());
                List<com.hbr.planner.simulator.PartyMember> formParty = new ArrayList<>(ctx.party());
                formParty.set(0, formEquipped);
                BattleContext formCtx = new BattleContext(
                        ctx.mode(), ctx.config(), formParty, ctx.enemy(), List.of(), catalog, 10);
                MutableBattleState formState = new BattleSimulator().initialState(formCtx).toMutable();
                long formBefore = formState.freeze().stateHash();
                new DefaultActionResolver(engine, applier).resolve(
                        formCtx, formState, new com.hbr.planner.simulator.ActionChoice(0, 902, 0), new ArrayList<>());
                if (formState.freeze().stateHash() == formBefore
                        && engine.applications.isEmpty()
                        && engine.dispels.isEmpty()) {
                    failures.add(primitive.getClass().getSimpleName());
                }
                continue;
            }
            CompiledSkillPart part = new CompiledSkillPart(
                    "gate", primitive, TargetType.SELF, "", List.of("Fire"),
                    List.of(2.0), List.of(0.25), List.of(), 0, 0, null, null,
                    List.of(), List.of(), "", "", "", List.of(),
                    new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.PLAYER_TURN_END, List.of(2)));
            EffectSource source = new EffectSource(0, 1, 1, 0, EffectTiming.NONE, false);
            applier.applyPart(ctx, st, source, part, new ArrayList<>());

            long afterHash = st.freeze().stateHash();
            boolean observed = afterHash != beforeHash
                    || !engine.applications.isEmpty()
                    || !engine.dispels.isEmpty();
            if (!observed) {
                failures.add(primitive.getClass().getSimpleName());
            }
        }
        assertTrue(failures.isEmpty(), "以下非豁免 EffectPrimitive 未产生任何可观测效果: " + failures);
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
            dispels.add(targetIndex + ":" + buffs + ":" + debuffs);
            return 0;
        }
    }
}
