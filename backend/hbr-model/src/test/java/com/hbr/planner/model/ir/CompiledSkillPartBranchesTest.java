package com.hbr.planner.model.ir;

import static com.hbr.planner.model.ir.IrTestSupport.assertEmptyImmutableList;
import static com.hbr.planner.model.ir.IrTestSupport.assertImmutableList;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link CompiledSkillPart#branches()} 向后兼容性、不可变性与 Jackson 往返测试。
 */
class CompiledSkillPartBranchesTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void legacyNineteenArgConstructorDefaultsBranchesToEmptyImmutableList() {
        CompiledSkillPart part = new CompiledSkillPart(
                "legacy",
                new EffectPrimitive.SkillFormControl("SkillSwitch", SkillFormMode.SKILL_SWITCH),
                TargetType.ALL,
                "Stab",
                List.of("Ice"),
                List.of(0.0),
                List.of(0.0),
                List.of(-1),
                0,
                0,
                null,
                null,
                List.of(),
                List.of(),
                "cond",
                "",
                "",
                List.of(),
                null);

        assertEmptyImmutableList(part.branches());
        assertEquals(List.of(-1), part.strval());
    }

    @Test
    void canonicalConstructorDefensivelyCopiesAndNormalizesBranches() {
        CompiledSkill branch = IrFixtures.skill();
        List<CompiledSkill> mutable = new ArrayList<>(List.of(branch));

        CompiledSkillPart part = new CompiledSkillPart(
                "switch",
                new EffectPrimitive.SkillFormControl("SkillSwitch", SkillFormMode.SKILL_SWITCH),
                TargetType.ALL,
                "Stab",
                List.of("Ice"),
                List.of(),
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
                null,
                mutable);
        mutable.clear();

        assertEquals(1, part.branches().size());
        assertEquals(branch, part.branches().getFirst());
        assertImmutableList(part.branches());

        CompiledSkillPart withNull = new CompiledSkillPart(
                "switch",
                new EffectPrimitive.SkillFormControl("SkillSwitch", SkillFormMode.SKILL_SWITCH),
                TargetType.ALL,
                "Stab",
                List.of(),
                List.of(),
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
                null,
                null);
        assertEmptyImmutableList(withNull.branches());
        IrTestSupport.exerciseRecordContract(part, part);
    }

    @Test
    void jacksonRoundTripsBranchesAndHandlesAbsentField() {
        CompiledSkill branch = IrFixtures.skill();
        CompiledSkillPart expected = new CompiledSkillPart(
                "switch",
                new EffectPrimitive.SkillFormControl("SkillSwitch", SkillFormMode.SKILL_SWITCH),
                TargetType.ALL,
                "Stab",
                List.of("Ice"),
                List.of(),
                List.of(),
                List.of(-1),
                0,
                0,
                null,
                null,
                List.of(),
                List.of(),
                "branchCond",
                "",
                "",
                List.of(),
                null,
                List.of(branch));

        String json = MAPPER.writeValueAsString(expected);
        assertTrue(json.contains("\"branches\""), "序列化结果应包含 branches 字段");
        CompiledSkillPart actual = MAPPER.readValue(json, CompiledSkillPart.class);
        assertEquals(expected, actual);
        assertEquals(1, actual.branches().size());
        assertEquals(branch.id(), actual.branches().getFirst().id());
        assertImmutableList(actual.branches());

        String legacyJson = """
                {
                  "label": "legacy_part",
                  "primitive": {"kind": "SkillAttack", "sourceSkillType": "AttackSkill", "variant": "STANDARD"},
                  "targetType": "SINGLE",
                  "weaponType": "Slash",
                  "elements": ["Fire"],
                  "power": [100.0],
                  "value": [],
                  "strval": [-1],
                  "dv": 0,
                  "diffForMax": 0,
                  "multipliers": null,
                  "statWeights": null,
                  "growth": [],
                  "hits": [],
                  "cond": "",
                  "hitCondition": "",
                  "targetCondition": "",
                  "specialStatusLabels": [],
                  "lifecycle": null
                }
                """;
        CompiledSkillPart deserializedLegacy = MAPPER.readValue(legacyJson, CompiledSkillPart.class);
        assertNotNull(deserializedLegacy.branches());
        assertEmptyImmutableList(deserializedLegacy.branches());
        assertEmptyImmutableList(deserializedLegacy.strvalTexts());
        assertEquals("", deserializedLegacy.summonEnemyLabel());
        assertEquals(List.of(-1), deserializedLegacy.strval());
    }

    @Test
    void jacksonRoundTripsStrvalTextsAndExtractsSummonEnemyLabel() {
        List<String> mutableTexts = new ArrayList<>(List.of("FlatHandChild_scoreattack106_EX"));
        CompiledSkillPart summonPart = new CompiledSkillPart(
                "FlatHand2nd_scoreattack106_Summon_EX",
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
                mutableTexts);
        mutableTexts.clear();

        assertEquals(List.of("FlatHandChild_scoreattack106_EX"), summonPart.strvalTexts());
        assertEquals("FlatHandChild_scoreattack106_EX", summonPart.summonEnemyLabel());
        assertImmutableList(summonPart.strvalTexts());

        String json = MAPPER.writeValueAsString(summonPart);
        assertTrue(json.contains("\"strvalTexts\""), "序列化结果应包含 strvalTexts 字段");
        CompiledSkillPart actual = MAPPER.readValue(json, CompiledSkillPart.class);
        assertEquals(summonPart, actual);
        assertEquals("FlatHandChild_scoreattack106_EX", actual.summonEnemyLabel());
    }
}
