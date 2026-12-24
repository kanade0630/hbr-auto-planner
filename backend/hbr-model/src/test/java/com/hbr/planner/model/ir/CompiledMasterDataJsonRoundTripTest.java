package com.hbr.planner.model.ir;

import static com.hbr.planner.model.ir.IrTestSupport.assertImmutableList;
import static com.hbr.planner.model.ir.IrTestSupport.assertImmutableMap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * {@link CompiledMasterData} 全量 JSON 往返测试，验证多态序列化与深层不可变性。
 */
class CompiledMasterDataJsonRoundTripTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    @Test
    void fullMasterDataRoundTripsThroughJackson() {
        CompiledMasterData expected = IrFixtures.masterData();
        String json = MAPPER.writeValueAsString(expected);

        assertTrue(json.contains("\"kind\":\"SkillAttack\""), "应包含多态鉴别器字段");
        assertTrue(json.contains("\"versionInfo\""), "应包含版本信息节点");
        assertTrue(json.contains("\"auditReport\""), "应包含审计报告节点");

        CompiledMasterData actual = MAPPER.readValue(json, CompiledMasterData.class);
        assertEquals(expected, actual, "完整往返后应与原对象完全相等");
        assertEquals(expected.hashCode(), actual.hashCode(), "往返后 hashCode 应一致");
    }

    @Test
    void roundTripPreservesEveryAggregateSection() {
        CompiledMasterData expected = IrFixtures.masterData();
        CompiledMasterData actual = MAPPER.readValue(MAPPER.writeValueAsString(expected), CompiledMasterData.class);

        assertEquals(expected.versionInfo(), actual.versionInfo());
        assertEquals(expected.battleConfig(), actual.battleConfig());
        assertEquals(expected.specialStatuses(), actual.specialStatuses());
        assertEquals(expected.roleAbilities(), actual.roleAbilities());
        assertEquals(expected.characters(), actual.characters());
        assertEquals(expected.styles(), actual.styles());
        assertEquals(expected.skills(), actual.skills());
        assertEquals(expected.passives(), actual.passives());
        assertEquals(expected.latentAbilities(), actual.latentAbilities());
        assertEquals(expected.supportSkills(), actual.supportSkills());
        assertEquals(expected.accessories(), actual.accessories());
        assertEquals(expected.boosters(), actual.boosters());
        assertEquals(expected.chips(), actual.chips());
        assertEquals(expected.enemies(), actual.enemies());
        assertEquals(expected.scoreAttacks(), actual.scoreAttacks());
        assertEquals(expected.auditReport(), actual.auditReport());
        assertTrue(actual.auditReport().gatePassed(), "往返后门禁判定应保持通过");
    }

    @Test
    void roundTripKeepsPolymorphicPrimitivesInSkillParts() {
        CompiledMasterData actual =
                MAPPER.readValue(MAPPER.writeValueAsString(IrFixtures.masterData()), CompiledMasterData.class);

        CompiledSkill skill = actual.skills().getFirst();
        assertEquals(1, skill.preEffects().size());
        assertEquals(1, skill.attackParts().size());
        assertEquals(1, skill.postEffects().size());
        assertEquals(new CostModifierIr(12, "cond"), skill.costModifier());

        CompiledSkillPart part = skill.preEffects().getFirst();
        assertEquals(IrFixtures.primitive(), part.primitive());
        assertEquals(EffectPrimitive.SkillAttack.class, part.primitive().getClass());
        assertEquals(EffectLifecycleIr.class, part.lifecycle().getClass());
        assertEquals(2, part.hits().size());
    }

    @Test
    void deserializedCollectionsRemainImmutable() {
        CompiledMasterData actual =
                MAPPER.readValue(MAPPER.writeValueAsString(IrFixtures.masterData()), CompiledMasterData.class);

        assertImmutableList(actual.specialStatuses());
        assertImmutableList(actual.roleAbilities());
        assertImmutableList(actual.characters());
        assertImmutableList(actual.styles());
        assertImmutableList(actual.skills());
        assertImmutableList(actual.passives());
        assertImmutableList(actual.latentAbilities());
        assertImmutableList(actual.supportSkills());
        assertImmutableList(actual.accessories());
        assertImmutableList(actual.boosters());
        assertImmutableList(actual.chips());
        assertImmutableList(actual.enemies());
        assertImmutableList(actual.scoreAttacks());

        assertImmutableList(actual.battleConfig().normalOdDamageMultipliers());
        assertImmutableList(actual.battleConfig().exOdDamageMultipliers());
        assertImmutableList(actual.battleConfig().normalOdSpRecovery());
        assertImmutableList(actual.battleConfig().exOdSpRecovery());
        assertImmutableList(actual.battleConfig().normalOdTurnCounts());
        assertImmutableList(actual.battleConfig().exOdTurnCounts());
        assertImmutableMap(actual.battleConfig().funnelHitMultipliers());

        CompiledSkill skill = actual.skills().getFirst();
        assertImmutableList(skill.useCountByRank());
        assertImmutableList(skill.skillHits());
        assertImmutableList(skill.preEffects());
        assertImmutableList(skill.attackParts());
        assertImmutableList(skill.postEffects());

        CompiledSkillPart part = skill.attackParts().getFirst();
        assertImmutableList(part.elements());
        assertImmutableList(part.power());
        assertImmutableList(part.value());
        assertImmutableList(part.strval());
        assertImmutableList(part.growth());
        assertImmutableList(part.hits());
        assertImmutableList(part.specialStatusLabels());
        assertImmutableList(part.lifecycle().exitVal());

        CompiledCharacter character = actual.characters().getFirst();
        assertImmutableMap(character.baseParamRanges());
        assertImmutableList(character.baseParamRanges().get("atk"));
        assertImmutableList(character.masterSkills());
        assertImmutableList(character.masterPassives());

        CompiledStyle style = actual.styles().getFirst();
        assertImmutableList(style.elements());
        assertImmutableMap(style.baseParams());
        assertImmutableList(style.skillIds());
        assertImmutableList(style.passiveIds());
        assertImmutableList(style.latentAbilityIds());
        assertImmutableMap(style.abilityTreeStatTotals());

        CompiledEnemy enemy = actual.enemies().getFirst();
        assertImmutableList(enemy.dpBars());
        assertImmutableList(enemy.hpBars());
        assertImmutableList(enemy.skills());
        assertImmutableList(enemy.pattern());
        assertImmutableList(enemy.elementShield().elements());
        assertImmutableMap(enemy.resistances().rawElementResistances());
        assertImmutableMap(enemy.resistances().elementWeaknessBonus());
        assertImmutableMap(enemy.resistances().elementDamageMultiplier());
        assertImmutableMap(enemy.resistances().debuffResistances());
        assertImmutableList(enemy.resistances().absorbElements());

        CompiledScoreAttack scoreAttack = actual.scoreAttacks().getFirst();
        assertImmutableList(scoreAttack.battles());
        assertImmutableList(scoreAttack.rules());
        assertNotNull(scoreAttack.exOdOverride());
        assertImmutableList(scoreAttack.exOdOverride().odDamageMultipliers());
        assertImmutableList(scoreAttack.exOdOverride().odSpRecovery());
        assertImmutableList(scoreAttack.exOdOverride().odTurnCounts());
        assertImmutableList(scoreAttack.rules().getFirst().timings());
        assertImmutableList(scoreAttack.rules().getFirst().parts());

        AuditReportIr auditReport = actual.auditReport();
        assertImmutableList(auditReport.unmappedSkillTypes());
        assertImmutableList(auditReport.unknownDslSymbols());
        assertImmutableList(auditReport.dslParseErrors());
        assertImmutableList(auditReport.unknownTimings());
        assertImmutableList(auditReport.unknownExitConds());
        assertImmutableList(auditReport.unknownTargetTypes());
        assertImmutableList(auditReport.unknownConsumeTypes());
        assertImmutableList(auditReport.statefulMechanics());
        assertImmutableList(auditReport.statefulMechanics().getFirst().sampleSkillLabels());
    }

    @Test
    void roundTripHandlesNullableCompositeFields() {
        CompiledSkill skillWithoutCostModifier = new CompiledSkill(
                1, "s", null, null, 0, null, null, 0, 0, 0, false, false,
                null, null, null, null, null, null, null, null, null);
        CompiledEnemy enemyWithoutShield = new CompiledEnemy(
                2, "e", null, null, null, null, null, 0, null, null, null);
        CompiledScoreAttack scoreAttackWithoutOverride = new CompiledScoreAttack(
                3, "sa", null, null, null, null, 0, null, null);
        CompiledMasterData expected = new CompiledMasterData(
                null, null, null, null, null, null, List.of(skillWithoutCostModifier), null, null, null,
                null, null, null, List.of(enemyWithoutShield), List.of(scoreAttackWithoutOverride), null);

        String json = MAPPER.writeValueAsString(expected);
        CompiledMasterData actual = MAPPER.readValue(json, CompiledMasterData.class);

        assertEquals(expected, actual, "可空复合对象为 null 时也应精确往返");
        assertNull(actual.versionInfo());
        assertNull(actual.battleConfig());
        assertNull(actual.auditReport());
        assertNull(actual.skills().getFirst().costModifier());
        assertNull(actual.enemies().getFirst().elementShield());
        assertNull(actual.scoreAttacks().getFirst().exOdOverride());
        assertNull(actual.skills().getFirst().name());
        assertEquals(TargetType.NONE, actual.skills().getFirst().targetType());
        assertEquals(ConsumeType.SP, actual.skills().getFirst().consumeType());
    }
}
