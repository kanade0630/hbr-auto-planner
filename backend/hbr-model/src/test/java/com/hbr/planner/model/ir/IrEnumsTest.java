package com.hbr.planner.model.ir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * 6 个核心协议枚举与全部 {@link EffectPrimitive} 模式枚举的完整性测试。
 */
class IrEnumsTest {

    @Test
    void effectTimingExposesAllConstantsAndRawRoundTrip() {
        assertProtocolEnum(
                EffectTiming.values(),
                EffectTiming::rawValue,
                EffectTiming::fromRaw,
                List.of(
                        "None",
                        "OnPlayerTurnStart",
                        "OnEveryTurn",
                        "OnFirstBattleStart",
                        "OnOverdriveStart",
                        "OnBattleStart",
                        "OnEnemyTurnStart",
                        "OnBattleWin",
                        "OnAdditionalTurnStart",
                        "OnEveryTurnIncludeSpecial"));
    }

    @Test
    void effectExitCondExposesAllConstantsAndRawRoundTrip() {
        assertProtocolEnum(
                EffectExitCond.values(),
                EffectExitCond::rawValue,
                EffectExitCond::fromRaw,
                List.of(
                        "None",
                        "EnemyTurnEnd",
                        "Eternal",
                        "PlayerTurnEnd",
                        "Count",
                        "OverDriveEnd",
                        "EnemyTurnStart",
                        "OneShot"));
    }

    @Test
    void effectLimitTypeExposesAllConstantsAndRawRoundTrip() {
        assertProtocolEnum(
                EffectLimitType.values(),
                EffectLimitType::rawValue,
                EffectLimitType::fromRaw,
                List.of("None", "Default", "Only", "Once", "Inf"));
    }

    @Test
    void targetTypeExposesAllConstantsAndRawRoundTrip() {
        assertProtocolEnum(
                TargetType.values(),
                TargetType::rawValue,
                TargetType::fromRaw,
                List.of(
                        "Self",
                        "All",
                        "Single",
                        "AllyAll",
                        "AllyFront",
                        "AllySingle",
                        "None",
                        "MinimumDp",
                        "MaximumDp",
                        "Field",
                        "AllyAllWithoutSelf",
                        "AllySub",
                        "AllySingleWithoutSelf",
                        "AllyFrontWithoutSelf",
                        "BothFrontAndSub"));
    }

    @Test
    void consumeTypeExposesAllConstantsAndRawRoundTrip() {
        assertProtocolEnum(
                ConsumeType.values(),
                ConsumeType::rawValue,
                ConsumeType::fromRaw,
                List.of("Sp", "Token", "Ep"));
    }

    @Test
    void hitPhaseExposesAllConstantsAndRawRoundTrip() {
        assertProtocolEnum(
                HitPhase.values(),
                HitPhase::rawValue,
                HitPhase::fromRaw,
                List.of("Before", "Main", "After"));
    }

    @Test
    void modeEnumsExposeAllConstants() {
        assertModeEnum(AttackVariant.class, List.of(
                "STANDARD",
                "BY_SP",
                "BY_OWN_DP_RATE",
                "BY_TOKEN",
                "CONSUME_TOKEN",
                "CONSUME_STORM_TOKEN",
                "CHARGE_ATTACK",
                "DAMAGE_RATE_CHANGE",
                "PENETRATION_CRITICAL",
                "FIXED_HP_RATE_ATTACK",
                "FIXED_DAMAGE",
                "DOUBLE_ACTION_ATTACK",
                "INSCRIPTION_ATTACK",
                "IGNORE_RESIST",
                "RATE_OF_DP_HP",
                "RATE_OF_MAX_DP_HP",
                "RATE_OF_DP",
                "RATE_OF_MAX_DP",
                "VS_DP_RATE_CHANGE",
                "VS_HP_RATE_CHANGE",
                "SELF_DAMAGE",
                "CONFUSION_DAMAGE",
                "VENOM_DAMAGE"));
        assertModeEnum(HealDpMode.class, List.of(
                "FLAT",
                "RATE",
                "REVIVE_FLAT",
                "REVIVE_RATE",
                "BY_DAMAGE",
                "REGENERATION",
                "HEAL_AMOUNT_UP",
                "HEAL_AMOUNT_DOWN",
                "CORROSION",
                "HYDE_FEELER_HEAL"));
        assertModeEnum(SpModifyMode.class, List.of(
                "HEAL",
                "HEAL_ON_PRE_TURN",
                "HEAL_BY_TOKEN",
                "DAMAGE",
                "CONTINUOUS_DAMAGE",
                "SPECIFY",
                "SPECIFY_DAMAGE",
                "OVERWRITE",
                "REDUCE_COST",
                "LIMIT_OVERWRITE",
                "SUPPRESS"));
        assertModeEnum(EpModifyMode.class, List.of("HEAL", "LIMIT_OVERWRITE"));
        assertModeEnum(OdModifyMode.class, List.of(
                "POINT_UP",
                "POINT_DOWN",
                "POINT_UP_BY_HIT",
                "POINT_UP_BY_TOKEN",
                "RATE_UP",
                "RATE_DOWN",
                "REDUCE_CONSUME"));
        assertModeEnum(AttackModMode.class, List.of(
                "ATTACK_UP",
                "ATTACK_DOWN",
                "ATTACK_UP_INCLUDE_NORMAL",
                "ATTACK_UP_ONLY_NORMAL",
                "ATTACK_UP_PER_TOKEN",
                "ATTACK_UP_BY_TOKEN",
                "ATTACK_UP_RANGE_BY_HIT",
                "ATTACK_UP_RANGE_BY_OVERDRIVE",
                "ATTACK_UP_RANGE_BY_ALL_DAMAGE_RATE",
                "DAMAGE_UP_BY_OVERDRIVE",
                "ADDITIONAL_ELEMENT",
                "ADDITIONAL_ELEMENT_INCLUDE_NORMAL",
                "ADDITIONAL_ELEMENT_ONLY_NORMAL",
                "AEGIS_CHAIN_ATTACK_DOWN",
                "VS_DP_RATE_OVERWRITE",
                "VS_HP_RATE_OVERWRITE",
                "DAMAGE_LIMIT",
                "DAMAGE_DECAY"));
        assertModeEnum(DefenseModMode.class, List.of(
                "DEFENSE_UP",
                "DEFENSE_DOWN",
                "DEFENSE_UP_PER_TOKEN",
                "DEFENSE_UP_FROM_ENEMY_GROUP",
                "DEFENSE_UP_FROM_PROVOKE",
                "BORDER_REF_PARAM_DOWN",
                "REF_PARAM_UP_BY_RESONANCE"));
        assertModeEnum(CritModMode.class, List.of("RATE_UP", "RATE_DOWN", "DAMAGE_UP", "DAMAGE_DOWN"));
        assertModeEnum(ChargeModMode.class, List.of("CHARGE", "BUFF_CHARGE", "CHARGE_STEP"));
        assertModeEnum(ZoneModMode.class, List.of(
                "SET_ZONE",
                "ZONE_UP",
                "ZONE_UP_ETERNAL",
                "SAND_STORM_ZONE",
                "RICE_FIELD_ZONE",
                "REVIVE_TERRITORY",
                "SUMMERS_END_TERRITORY"));
        assertModeEnum(ResistModMode.class, List.of(
                "RESIST_UP",
                "RESIST_DOWN",
                "RESIST_DOWN_OVERWRITE",
                "RESIST_DOWN_GIMMICK",
                "FRAGILE",
                "BAD_STATUS_RESIST",
                "BAD_STATUS_RESIST_UP",
                "BAD_STATUS_RESIST_DOWN",
                "DEBUFF_RESIST_OVERWRITE_GIMMICK",
                "LEARNING_NATURE_ELEMENT_ENABLE",
                "LEARNING_NATURE_ELEMENT_DISABLE",
                "LEARNING_NATURE_ELEMENT_UP",
                "LEARNING_NATURE_ELEMENT_DOWN"));
        assertModeEnum(DestructionModMode.class, List.of(
                "RATE_UP",
                "RATE_UP_BY_HIT",
                "RATE_UP_PER_TOKEN",
                "VALUE_UP",
                "VALUE_DOWN",
                "LIMIT_UP",
                "RESIST_UP",
                "RESIST_DOWN",
                "SUPER_BREAK",
                "SUPER_BREAK_DOWN",
                "BREAK_DOWN_TURN_UP",
                "DP_BREAK",
                "FIXED_HP_DAMAGE_RATE"));
        assertModeEnum(ExtraTurnMode.class, List.of(
                "ADDITIONAL_TURN",
                "DOUBLE_ACTION_EXTRA_SKILL",
                "EXECUTE_SKILL_ON_PRE_TURN"));
        assertModeEnum(TokenModMode.class, List.of(
                "SET",
                "SET_BY_ATTACKED",
                "SET_BY_ATTACKING",
                "SET_BY_HEALED_DP",
                "DOWN",
                "CHANGE_TIMELINE"));
        assertModeEnum(StatTarget.class, List.of(
                "POWER", "DEXTERITY", "WISDOM", "TOUGHNESS", "SPIRIT", "LUCK", "ALL"));
        assertModeEnum(AmplifierMode.class, List.of(
                "GIVE_HEAL_UP",
                "GIVE_HEAL_UP_FRONT",
                "GIVE_ATTACK_BUFF_UP",
                "GIVE_ATTACK_BUFF_UP_FRONT",
                "GIVE_DEFENSE_DEBUFF_UP",
                "GIVE_CRITICAL_DAMAGE_BUFF_UP",
                "GIVE_DEBUFF_UP",
                "GIVE_DEBUFF_TURN_UP",
                "GIVE_BUFF_TURN_UP"));
        assertModeEnum(DefenseUtilityMode.class, List.of(
                "PROVOKE",
                "INVINCIBLE",
                "SUPER_ILLUSION",
                "SUPER_AVOIDANCE",
                "IMMORTALITY",
                "IMMORTALITY_DP",
                "COVER",
                "SUPER_COVER",
                "DEBUFF_GUARD",
                "TAKEN_DAMAGE_LIMIT",
                "BREAK_GUARD",
                "DODGE",
                "BARRIER",
                "FORCE_ONE_DAMAGE_BY_HIT",
                "EA_GUARD"));
        assertModeEnum(DispelMode.class, List.of("REMOVE_SPECIAL_STATUS", "REMOVE_BUFF", "REMOVE_DEBUFF"));
        assertModeEnum(SkillCountMode.class, List.of(
                "LIMIT_COUNT_UP",
                "HEAL_USED_COUNT",
                "CONSUME_USED_COUNT",
                "SPECIAL_COMMAND_COUNT_UP",
                "EXTRA_SKILL_USED_COUNT_UP"));
        assertModeEnum(SkillFormMode.class, List.of(
                "SKILL_RANDOM",
                "SKILL_CONDITION",
                "SKILL_SWITCH",
                "REPLACE_NORMAL_SKILL",
                "REPLACE_PURSUIT"));
        assertModeEnum(EnemyGimmickMode.class, List.of(
                "SUMMON",
                "REVIVE_ESHIELD",
                "IGNORE_ESHIELD_ELEMENT",
                "HEAL_ESHIELD",
                "COUNTDOWN_START"));
        assertModeEnum(NoOpReason.class, List.of(
                "EMPTY_MARKER", "VISUAL_ONLY", "STORY_OR_SCRIPTED_ONLY", "DUNGEON_OR_ESCAPE_ONLY"));
    }

    @Test
    void attackVariantAndNoOpReasonExposeExactCounts() {
        assertEquals(23, AttackVariant.values().length);
        assertEquals(4, NoOpReason.values().length);
    }

    @Test
    void irCollectionsNormalizesNullsAndCopiesCollections() {
        IrTestSupport.assertEmptyImmutableList(IrCollections.copyList(null));
        IrTestSupport.assertEmptyImmutableMap(IrCollections.copyMap(null));
        IrTestSupport.assertEmptyImmutableMap(IrCollections.copyNestedIntListMap(null));

        List<String> source = IrTestSupport.mutableList("a", "b");
        List<String> copied = IrCollections.copyList(source);
        source.clear();
        assertEquals(List.of("a", "b"), copied);
        IrTestSupport.assertImmutableList(copied);

        Map<String, Integer> sourceMap = IrTestSupport.mutableMap("k", 1);
        Map<String, Integer> copiedMap = IrCollections.copyMap(sourceMap);
        sourceMap.clear();
        assertEquals(Map.of("k", 1), copiedMap);
        IrTestSupport.assertImmutableMap(copiedMap);

        Map<String, List<Integer>> nestedSource = new java.util.HashMap<>();
        nestedSource.put("atk", IrTestSupport.mutableList(1, 2));
        nestedSource.put("hp", null);
        Map<String, List<Integer>> nestedCopied = IrCollections.copyNestedIntListMap(nestedSource);
        nestedSource.clear();
        assertEquals(List.of(1, 2), nestedCopied.get("atk"));
        assertEquals(List.of(), nestedCopied.get("hp"));
        IrTestSupport.assertImmutableMap(nestedCopied);
        IrTestSupport.assertImmutableList(nestedCopied.get("atk"));
        IrTestSupport.assertImmutableList(nestedCopied.get("hp"));

        assertEquals("", IrCollections.emptyIfNull(null));
        assertEquals("value", IrCollections.emptyIfNull("value"));

        assertEquals("value", IrCollections.requireNonNull("value", "message"));
        NullPointerException exception =
                assertThrows(NullPointerException.class, () -> IrCollections.requireNonNull(null, "必须非空"));
        assertEquals("必须非空", exception.getMessage());

        assertEquals(0.0, IrCollections.normalizeZero(-0.0));
        assertEquals(0.0, IrCollections.normalizeZero(0.0));
        assertEquals(1.5, IrCollections.normalizeZero(1.5));
        assertEquals(-1.5, IrCollections.normalizeZero(-1.5));
        assertFalse(Double.doubleToRawLongBits(IrCollections.normalizeZero(-0.0))
                == Double.doubleToRawLongBits(-0.0));
    }

    @Test
    void irCollectionsIndexAndLookupBehaveAsExpected() {
        Map<String, HitPhase> index = IrCollections.indexByRaw(HitPhase.values(), HitPhase::rawValue);
        assertEquals(3, index.size());
        assertSame(HitPhase.MAIN, index.get("Main"));
        IrTestSupport.assertImmutableMap(index);

        assertEquals(Optional.of(HitPhase.BEFORE), IrCollections.findByRaw(index, "Before"));
        assertEquals(Optional.empty(), IrCollections.findByRaw(index, null));
        assertEquals(Optional.empty(), IrCollections.findByRaw(index, "before"));
        assertEquals(Optional.empty(), IrCollections.findByRaw(index, ""));
    }

    private static <E extends Enum<E>> void assertProtocolEnum(
            E[] values,
            Function<E, String> rawValueAccessor,
            Function<String, Optional<E>> parser,
            List<String> expectedRawValues) {
        assertEquals(expectedRawValues.size(), values.length, "枚举常量数量应与协议一致");
        assertEquals(
                expectedRawValues,
                Arrays.stream(values).map(rawValueAccessor).toList(),
                "原始协议值顺序应与协议一致");

        for (E value : values) {
            String raw = rawValueAccessor.apply(value);
            assertNotNull(raw, "原始协议值不应为 null");
            assertFalse(raw.isBlank(), "原始协议值不应为空白");
            Optional<E> parsed = parser.apply(raw);
            assertTrue(parsed.isPresent(), "fromRaw 应能解析：" + raw);
            assertSame(value, parsed.orElseThrow(), "fromRaw 应返回同一常量：" + raw);
        }

        assertEquals(Optional.empty(), parser.apply(null));
        assertEquals(Optional.empty(), parser.apply(""));
        assertEquals(Optional.empty(), parser.apply("   "));
        assertEquals(Optional.empty(), parser.apply("__unknown__"));
        assertEquals(Optional.empty(), parser.apply(expectedRawValues.getFirst().toLowerCase(java.util.Locale.ROOT)));
        assertEquals(Optional.empty(), parser.apply(expectedRawValues.getFirst().toUpperCase(java.util.Locale.ROOT)));
    }

    private static <E extends Enum<E>> void assertModeEnum(Class<E> type, List<String> expectedNames) {
        E[] values = type.getEnumConstants();
        assertNotNull(values, "枚举常量不应为 null");
        assertEquals(expectedNames.size(), values.length, type.getSimpleName() + " 常量数量应与协议一致");
        assertEquals(
                expectedNames,
                Arrays.stream(values).map(Enum::name).toList(),
                type.getSimpleName() + " 常量名称应与协议一致");
        for (String name : expectedNames) {
            assertSame(
                    type.getEnumConstants()[expectedNames.indexOf(name)],
                    Enum.valueOf(type, name),
                    type.getSimpleName() + " 应支持 valueOf：" + name);
        }
    }
}
