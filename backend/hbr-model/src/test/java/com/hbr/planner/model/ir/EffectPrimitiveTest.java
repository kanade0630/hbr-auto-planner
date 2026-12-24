package com.hbr.planner.model.ir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link EffectPrimitive} 28 变体的穷举、非空校验与 Jackson 3 多态往返测试。
 */
class EffectPrimitiveTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static final String SOURCE = "skill_type_sample";

    @Test
    void sealedInterfacePermitsExactlyTwentyEightVariants() {
        Class<?>[] permitted = EffectPrimitive.class.getPermittedSubclasses();
        assertNotNull(permitted, "permits 列表不应为 null");
        assertEquals(28, permitted.length, "应恰好登记 28 个变体");
        assertEquals(28, variantFactories().size(), "测试夹具应覆盖 28 个变体");
    }

    @Test
    void exhaustiveSwitchCoversEveryVariant() {
        Set<String> names = new HashSet<>();
        for (Supplier<EffectPrimitive> factory : variantFactories()) {
            EffectPrimitive primitive = factory.get();
            String described = describe(primitive);
            assertEquals(primitive.getClass().getSimpleName(), described, "switch 分支应与变体一致");
            names.add(described);
            assertEquals(SOURCE, primitive.sourceSkillType(), "sourceSkillType 应原样返回");
        }
        assertEquals(28, names.size(), "28 个变体名称应互不重复");
    }

    @Test
    void everyVariantRejectsNullSourceSkillType() {
        for (Supplier<EffectPrimitive> factory : nullSourceFactories()) {
            assertThrows(NullPointerException.class, factory::get, "null sourceSkillType 应抛 NullPointerException");
        }
        assertEquals(28, nullSourceFactories().size(), "28 个变体都应校验 sourceSkillType");
    }

    @Test
    void variantsWithSecondaryArgumentRejectNull() {
        for (Supplier<EffectPrimitive> factory : nullSecondaryFactories()) {
            assertThrows(NullPointerException.class, factory::get, "null 关键参数应抛 NullPointerException");
        }
        assertEquals(25, nullSecondaryFactories().size(), "除 3 个单参数变体外均应校验关键参数");
    }

    @Test
    void statParamModifierNormalizesScalingHint() {
        EffectPrimitive.StatParamModifier normalized =
                new EffectPrimitive.StatParamModifier(SOURCE, StatTarget.ALL, true, true, null);
        assertEquals("", normalized.scalingHint(), "null scalingHint 应规范化为空串");
        assertEquals(SOURCE, normalized.sourceSkillType());
        assertEquals(StatTarget.ALL, normalized.stat());
        assertTrue(normalized.increase());
        assertTrue(normalized.percentage());

        EffectPrimitive.StatParamModifier explicit =
                new EffectPrimitive.StatParamModifier(SOURCE, StatTarget.LUCK, false, false, "by_token");
        assertEquals("by_token", explicit.scalingHint(), "非 null scalingHint 应原样保留");
        assertEquals(StatTarget.LUCK, explicit.stat());
        assertEquals(false, explicit.increase());
        assertEquals(false, explicit.percentage());
    }

    @Test
    void everyVariantSatisfiesRecordValueContract() {
        for (Supplier<EffectPrimitive> factory : variantFactories()) {
            IrTestSupport.exerciseRecordContract(factory.get(), factory.get());
        }
    }

    @Test
    void jacksonRoundTripsEveryVariantWithKindDiscriminator() {
        for (Supplier<EffectPrimitive> factory : variantFactories()) {
            EffectPrimitive expected = factory.get();
            String json = MAPPER.writeValueAsString(expected);
            assertTrue(json.contains("\"kind\""), "序列化结果应包含 kind 鉴别器字段：" + json);
            assertTrue(
                    json.contains("\"kind\":\"" + expected.getClass().getSimpleName() + "\""),
                    "kind 应等于变体简单类名：" + json);

            EffectPrimitive actual = MAPPER.readValue(json, EffectPrimitive.class);
            assertEquals(expected, actual, "JSON 往返后应完全相等：" + json);
            assertEquals(expected.getClass(), actual.getClass(), "往返后应保持同一变体类型");
            assertEquals(SOURCE, actual.sourceSkillType());
        }
    }

    @Test
    void jacksonRoundTripsAllVariantsInPolymorphicList() {
        List<EffectPrimitive> expected = new ArrayList<>();
        for (Supplier<EffectPrimitive> factory : variantFactories()) {
            expected.add(factory.get());
        }
        var listType = MAPPER.getTypeFactory().constructCollectionType(List.class, EffectPrimitive.class);
        String json = MAPPER.writerFor(listType).writeValueAsString(expected);
        List<EffectPrimitive> actual = MAPPER.readValue(json, listType);
        assertEquals(expected, actual, "多态列表往返后应完全相等");
    }

    private static String describe(EffectPrimitive primitive) {
        return switch (primitive) {
            case EffectPrimitive.NormalAttack ignored -> "NormalAttack";
            case EffectPrimitive.SkillAttack ignored -> "SkillAttack";
            case EffectPrimitive.HealDp ignored -> "HealDp";
            case EffectPrimitive.ModifySp ignored -> "ModifySp";
            case EffectPrimitive.ModifyEp ignored -> "ModifyEp";
            case EffectPrimitive.ModifyOverDrive ignored -> "ModifyOverDrive";
            case EffectPrimitive.AttackModifier ignored -> "AttackModifier";
            case EffectPrimitive.DefenseModifier ignored -> "DefenseModifier";
            case EffectPrimitive.CriticalModifier ignored -> "CriticalModifier";
            case EffectPrimitive.MindEyeModifier ignored -> "MindEyeModifier";
            case EffectPrimitive.ChargeModifier ignored -> "ChargeModifier";
            case EffectPrimitive.FunnelEffect ignored -> "FunnelEffect";
            case EffectPrimitive.ZoneEffect ignored -> "ZoneEffect";
            case EffectPrimitive.WeaknessAndResistModifier ignored -> "WeaknessAndResistModifier";
            case EffectPrimitive.DestructionRateModifier ignored -> "DestructionRateModifier";
            case EffectPrimitive.AdditionalTurnEffect ignored -> "AdditionalTurnEffect";
            case EffectPrimitive.TokenEffect ignored -> "TokenEffect";
            case EffectPrimitive.ResourceGaugeBuff ignored -> "ResourceGaugeBuff";
            case EffectPrimitive.StatParamModifier ignored -> "StatParamModifier";
            case EffectPrimitive.BuffDebuffAmplifier ignored -> "BuffDebuffAmplifier";
            case EffectPrimitive.DefenseUtility ignored -> "DefenseUtility";
            case EffectPrimitive.StatusAilment ignored -> "StatusAilment";
            case EffectPrimitive.DispelEffect ignored -> "DispelEffect";
            case EffectPrimitive.SkillCountModifier ignored -> "SkillCountModifier";
            case EffectPrimitive.AdditionalHitTrigger ignored -> "AdditionalHitTrigger";
            case EffectPrimitive.SkillFormControl ignored -> "SkillFormControl";
            case EffectPrimitive.EnemyShieldAndSummon ignored -> "EnemyShieldAndSummon";
            case EffectPrimitive.ExplicitNoOp ignored -> "ExplicitNoOp";
        };
    }

    private static List<Supplier<EffectPrimitive>> variantFactories() {
        return List.of(
                () -> new EffectPrimitive.NormalAttack(SOURCE),
                () -> new EffectPrimitive.SkillAttack(SOURCE, AttackVariant.STANDARD),
                () -> new EffectPrimitive.HealDp(SOURCE, HealDpMode.FLAT, true),
                () -> new EffectPrimitive.ModifySp(SOURCE, SpModifyMode.HEAL, false),
                () -> new EffectPrimitive.ModifyEp(SOURCE, EpModifyMode.HEAL),
                () -> new EffectPrimitive.ModifyOverDrive(SOURCE, OdModifyMode.POINT_UP, true),
                () -> new EffectPrimitive.AttackModifier(SOURCE, AttackModMode.ATTACK_UP, false),
                () -> new EffectPrimitive.DefenseModifier(SOURCE, DefenseModMode.DEFENSE_UP, true),
                () -> new EffectPrimitive.CriticalModifier(SOURCE, CritModMode.RATE_UP, false),
                () -> new EffectPrimitive.MindEyeModifier(SOURCE),
                () -> new EffectPrimitive.ChargeModifier(SOURCE, ChargeModMode.CHARGE),
                () -> new EffectPrimitive.FunnelEffect(SOURCE, true),
                () -> new EffectPrimitive.ZoneEffect(SOURCE, ZoneModMode.SET_ZONE, false),
                () -> new EffectPrimitive.WeaknessAndResistModifier(SOURCE, ResistModMode.RESIST_UP, true),
                () -> new EffectPrimitive.DestructionRateModifier(SOURCE, DestructionModMode.RATE_UP, false),
                () -> new EffectPrimitive.AdditionalTurnEffect(SOURCE, ExtraTurnMode.ADDITIONAL_TURN, true),
                () -> new EffectPrimitive.TokenEffect(SOURCE, TokenModMode.SET),
                () -> new EffectPrimitive.ResourceGaugeBuff(SOURCE, "gauge_key"),
                () -> new EffectPrimitive.StatParamModifier(SOURCE, StatTarget.POWER, true, false, "hint"),
                () -> new EffectPrimitive.BuffDebuffAmplifier(SOURCE, AmplifierMode.GIVE_HEAL_UP),
                () -> new EffectPrimitive.DefenseUtility(SOURCE, DefenseUtilityMode.PROVOKE, false),
                () -> new EffectPrimitive.StatusAilment(SOURCE, "ailment_key", true),
                () -> new EffectPrimitive.DispelEffect(SOURCE, DispelMode.REMOVE_BUFF),
                () -> new EffectPrimitive.SkillCountModifier(SOURCE, SkillCountMode.LIMIT_COUNT_UP),
                () -> new EffectPrimitive.AdditionalHitTrigger(SOURCE, "trigger_event"),
                () -> new EffectPrimitive.SkillFormControl(SOURCE, SkillFormMode.SKILL_RANDOM),
                () -> new EffectPrimitive.EnemyShieldAndSummon(SOURCE, EnemyGimmickMode.SUMMON),
                () -> new EffectPrimitive.ExplicitNoOp(SOURCE, NoOpReason.EMPTY_MARKER));
    }

    private static List<Supplier<EffectPrimitive>> nullSourceFactories() {
        return List.of(
                () -> new EffectPrimitive.NormalAttack(null),
                () -> new EffectPrimitive.SkillAttack(null, AttackVariant.STANDARD),
                () -> new EffectPrimitive.HealDp(null, HealDpMode.FLAT, true),
                () -> new EffectPrimitive.ModifySp(null, SpModifyMode.HEAL, false),
                () -> new EffectPrimitive.ModifyEp(null, EpModifyMode.HEAL),
                () -> new EffectPrimitive.ModifyOverDrive(null, OdModifyMode.POINT_UP, true),
                () -> new EffectPrimitive.AttackModifier(null, AttackModMode.ATTACK_UP, false),
                () -> new EffectPrimitive.DefenseModifier(null, DefenseModMode.DEFENSE_UP, true),
                () -> new EffectPrimitive.CriticalModifier(null, CritModMode.RATE_UP, false),
                () -> new EffectPrimitive.MindEyeModifier(null),
                () -> new EffectPrimitive.ChargeModifier(null, ChargeModMode.CHARGE),
                () -> new EffectPrimitive.FunnelEffect(null, true),
                () -> new EffectPrimitive.ZoneEffect(null, ZoneModMode.SET_ZONE, false),
                () -> new EffectPrimitive.WeaknessAndResistModifier(null, ResistModMode.RESIST_UP, true),
                () -> new EffectPrimitive.DestructionRateModifier(null, DestructionModMode.RATE_UP, false),
                () -> new EffectPrimitive.AdditionalTurnEffect(null, ExtraTurnMode.ADDITIONAL_TURN, true),
                () -> new EffectPrimitive.TokenEffect(null, TokenModMode.SET),
                () -> new EffectPrimitive.ResourceGaugeBuff(null, "gauge_key"),
                () -> new EffectPrimitive.StatParamModifier(null, StatTarget.POWER, true, false, "hint"),
                () -> new EffectPrimitive.BuffDebuffAmplifier(null, AmplifierMode.GIVE_HEAL_UP),
                () -> new EffectPrimitive.DefenseUtility(null, DefenseUtilityMode.PROVOKE, false),
                () -> new EffectPrimitive.StatusAilment(null, "ailment_key", true),
                () -> new EffectPrimitive.DispelEffect(null, DispelMode.REMOVE_BUFF),
                () -> new EffectPrimitive.SkillCountModifier(null, SkillCountMode.LIMIT_COUNT_UP),
                () -> new EffectPrimitive.AdditionalHitTrigger(null, "trigger_event"),
                () -> new EffectPrimitive.SkillFormControl(null, SkillFormMode.SKILL_RANDOM),
                () -> new EffectPrimitive.EnemyShieldAndSummon(null, EnemyGimmickMode.SUMMON),
                () -> new EffectPrimitive.ExplicitNoOp(null, NoOpReason.EMPTY_MARKER));
    }

    private static List<Supplier<EffectPrimitive>> nullSecondaryFactories() {
        return List.of(
                () -> new EffectPrimitive.SkillAttack(SOURCE, null),
                () -> new EffectPrimitive.HealDp(SOURCE, null, true),
                () -> new EffectPrimitive.ModifySp(SOURCE, null, false),
                () -> new EffectPrimitive.ModifyEp(SOURCE, null),
                () -> new EffectPrimitive.ModifyOverDrive(SOURCE, null, true),
                () -> new EffectPrimitive.AttackModifier(SOURCE, null, false),
                () -> new EffectPrimitive.DefenseModifier(SOURCE, null, true),
                () -> new EffectPrimitive.CriticalModifier(SOURCE, null, false),
                () -> new EffectPrimitive.ChargeModifier(SOURCE, null),
                () -> new EffectPrimitive.ZoneEffect(SOURCE, null, false),
                () -> new EffectPrimitive.WeaknessAndResistModifier(SOURCE, null, true),
                () -> new EffectPrimitive.DestructionRateModifier(SOURCE, null, false),
                () -> new EffectPrimitive.AdditionalTurnEffect(SOURCE, null, true),
                () -> new EffectPrimitive.TokenEffect(SOURCE, null),
                () -> new EffectPrimitive.ResourceGaugeBuff(SOURCE, null),
                () -> new EffectPrimitive.StatParamModifier(SOURCE, null, true, false, "hint"),
                () -> new EffectPrimitive.BuffDebuffAmplifier(SOURCE, null),
                () -> new EffectPrimitive.DefenseUtility(SOURCE, null, false),
                () -> new EffectPrimitive.StatusAilment(SOURCE, null, true),
                () -> new EffectPrimitive.DispelEffect(SOURCE, null),
                () -> new EffectPrimitive.SkillCountModifier(SOURCE, null),
                () -> new EffectPrimitive.AdditionalHitTrigger(SOURCE, null),
                () -> new EffectPrimitive.SkillFormControl(SOURCE, null),
                () -> new EffectPrimitive.EnemyShieldAndSummon(SOURCE, null),
                () -> new EffectPrimitive.ExplicitNoOp(SOURCE, null));
    }
}
