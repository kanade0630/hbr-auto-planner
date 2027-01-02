package com.hbr.planner.model.ir;

import static com.hbr.planner.model.ir.IrTestSupport.assertEmptyImmutableList;
import static com.hbr.planner.model.ir.IrTestSupport.assertEmptyImmutableMap;
import static com.hbr.planner.model.ir.IrTestSupport.assertImmutableList;
import static com.hbr.planner.model.ir.IrTestSupport.assertImmutableMap;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;

/**
 * 34 个 IR Record 的规范化、防御性拷贝、不可变性与业务逻辑分支测试。
 */
class IrRecordsImmutabilityAndLogicTest {

    @Test
    void localizedTextPrefersZhCn() {
        assertEquals("简体", new LocalizedText("日本語", "简体", "繁體").displayZh());
        assertEquals("简体", new LocalizedText("", "简体", "").displayZh());
        assertEquals("简体", new LocalizedText(null, "简体", null).displayZh());
    }

    @Test
    void localizedTextFallsBackToZhTwWhenZhCnBlank() {
        assertEquals("繁體", new LocalizedText("日本語", "", "繁體").displayZh());
        assertEquals("繁體", new LocalizedText("日本語", "   ", "繁體").displayZh());
        assertEquals("繁體", new LocalizedText(null, null, "繁體").displayZh());
    }

    @Test
    void localizedTextFallsBackToJaWhenZhVariantsBlank() {
        assertEquals("日本語", new LocalizedText("日本語", "", "").displayZh());
        assertEquals("日本語", new LocalizedText("日本語", "  ", "\t").displayZh());
        assertEquals("日本語", new LocalizedText("日本語", null, null).displayZh());
    }

    @Test
    void localizedTextReturnsEmptyWhenAllBlank() {
        assertEquals("", new LocalizedText(null, null, null).displayZh());
        assertEquals("", new LocalizedText("", "", "").displayZh());
        assertEquals("", new LocalizedText("  ", "\t", "\n").displayZh());
    }

    @Test
    void localizedTextNormalizesNullStrings() {
        LocalizedText text = new LocalizedText(null, null, null);
        assertEquals("", text.ja());
        assertEquals("", text.zhCn());
        assertEquals("", text.zhTw());
        IrTestSupport.exerciseRecordContract(text, new LocalizedText(null, null, null));
    }

    @Test
    void enemyResistancesFromRawComputesBoundaries() {
        Map<String, Integer> raw = new LinkedHashMapOf()
                .put("minus150", -150)
                .put("minus50", -50)
                .put("zero", 0)
                .put("plus50", 50)
                .put("plus100", 100)
                .build();

        EnemyResistancesIr resistances = EnemyResistancesIr.fromRaw(raw, Map.of(), false, List.of());

        assertEquals(1.5, resistances.elementWeaknessBonus().get("minus150"));
        assertEquals(2.5, resistances.elementDamageMultiplier().get("minus150"));
        assertEquals(0.5, resistances.elementWeaknessBonus().get("minus50"));
        assertEquals(1.5, resistances.elementDamageMultiplier().get("minus50"));
        assertEquals(0.0, resistances.elementWeaknessBonus().get("zero"));
        assertEquals(1.0, resistances.elementDamageMultiplier().get("zero"));
        assertEquals(-0.5, resistances.elementWeaknessBonus().get("plus50"));
        assertEquals(0.5, resistances.elementDamageMultiplier().get("plus50"));
        assertEquals(-1.0, resistances.elementWeaknessBonus().get("plus100"));
        assertEquals(0.0, resistances.elementDamageMultiplier().get("plus100"));

        assertEquals(raw, resistances.rawElementResistances());
        assertFalse(resistances.ignorePenetration());
        assertEmptyImmutableList(resistances.absorbElements());
        assertEmptyImmutableMap(resistances.debuffResistances());
        assertImmutableMap(resistances.rawElementResistances());
        assertImmutableMap(resistances.elementWeaknessBonus());
        assertImmutableMap(resistances.elementDamageMultiplier());
    }

    @Test
    void enemyResistancesFromRawNormalizesNegativeZeroAndNullMap() {
        EnemyResistancesIr resistances =
                EnemyResistancesIr.fromRaw(Map.of("zero", 0), null, true, null);
        double bonus = resistances.elementWeaknessBonus().get("zero");
        assertEquals(0.0, bonus);
        assertFalse(
                Double.doubleToRawLongBits(bonus) == Double.doubleToRawLongBits(-0.0),
                "弱点加成不应出现负零");
        assertTrue(resistances.ignorePenetration());
        assertEmptyImmutableMap(resistances.debuffResistances());
        assertEmptyImmutableList(resistances.absorbElements());

        EnemyResistancesIr empty = EnemyResistancesIr.fromRaw(null, null, false, null);
        assertEmptyImmutableMap(empty.rawElementResistances());
        assertEmptyImmutableMap(empty.elementWeaknessBonus());
        assertEmptyImmutableMap(empty.elementDamageMultiplier());
        assertEmptyImmutableMap(empty.debuffResistances());
        assertEmptyImmutableList(empty.absorbElements());
    }

    @Test
    void enemyResistancesCanonicalConstructorNormalizesNulls() {
        EnemyResistancesIr resistances = new EnemyResistancesIr(null, null, null, null, false, null);
        assertEmptyImmutableMap(resistances.rawElementResistances());
        assertEmptyImmutableMap(resistances.elementWeaknessBonus());
        assertEmptyImmutableMap(resistances.elementDamageMultiplier());
        assertEmptyImmutableMap(resistances.debuffResistances());
        assertEmptyImmutableList(resistances.absorbElements());
    }

    @Test
    void auditReportGatePassesWhenAllErrorListsEmpty() {
        AuditReportIr report = new AuditReportIr(
                337, 337, 100, List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of());
        assertTrue(report.gatePassed(), "全部错误列表为空时应通过门禁");
        assertEmptyImmutableList(report.statefulMechanics());
    }

    @Test
    void auditReportGateFailsForEachNonEmptyErrorList() {
        List<Supplier<AuditReportIr>> failingReports = List.of(
                () -> reportWith(List.of("st"), List.of(), List.of(), List.of(), List.of(), List.of(), List.of()),
                () -> reportWith(List.of(), List.of("sym"), List.of(), List.of(), List.of(), List.of(), List.of()),
                () -> reportWith(List.of(), List.of(), List.of("err"), List.of(), List.of(), List.of(), List.of()),
                () -> reportWith(List.of(), List.of(), List.of(), List.of("t"), List.of(), List.of(), List.of()),
                () -> reportWith(List.of(), List.of(), List.of(), List.of(), List.of("c"), List.of(), List.of()),
                () -> reportWith(List.of(), List.of(), List.of(), List.of(), List.of(), List.of("tt"), List.of()),
                () -> reportWith(List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of("ct")));
        assertEquals(7, failingReports.size(), "应覆盖 7 个错误列表");
        for (Supplier<AuditReportIr> supplier : failingReports) {
            AuditReportIr report = supplier.get();
            assertFalse(report.gatePassed(), "任一错误列表非空时门禁应失败");
        }
    }

    @Test
    void auditReportGateIgnoresStatefulMechanics() {
        AuditReportIr report = reportWith(
                List.of(), List.of(), List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(IrFixtures.statefulMechanic()));
        assertTrue(report.gatePassed(), "statefulMechanics 非空不应影响门禁");
        assertEquals(1, report.statefulMechanics().size());
        assertImmutableList(report.statefulMechanics());
    }

    @Test
    void auditReportNormalizesNullLists() {
        AuditReportIr report = new AuditReportIr(0, 0, 0, null, null, null, null, null, null, null, null);
        assertEmptyImmutableList(report.unmappedSkillTypes());
        assertEmptyImmutableList(report.unknownDslSymbols());
        assertEmptyImmutableList(report.dslParseErrors());
        assertEmptyImmutableList(report.unknownTimings());
        assertEmptyImmutableList(report.unknownExitConds());
        assertEmptyImmutableList(report.unknownTargetTypes());
        assertEmptyImmutableList(report.unknownConsumeTypes());
        assertEmptyImmutableList(report.statefulMechanics());
        assertTrue(report.gatePassed());
        IrTestSupport.exerciseRecordContract(report, new AuditReportIr(0, 0, 0, null, null, null, null, null, null, null, null));
    }

    @Test
    void allRecordsSatisfyValueContract() {
        IrTestSupport.exerciseRecordContract(IrFixtures.versionInfo(), IrFixtures.versionInfo());
        IrTestSupport.exerciseRecordContract(IrFixtures.battleConfig(), IrFixtures.battleConfig());
        IrTestSupport.exerciseRecordContract(IrFixtures.specialStatus(), IrFixtures.specialStatus());
        IrTestSupport.exerciseRecordContract(IrFixtures.roleAbility(), IrFixtures.roleAbility());
        IrTestSupport.exerciseRecordContract(new StatWeights(1, 2, 3, 4, 5, 6), new StatWeights(1, 2, 3, 4, 5, 6));
        IrTestSupport.exerciseRecordContract(new PartMultipliers(1.0, 2.0, 3.0), new PartMultipliers(1.0, 2.0, 3.0));
        IrTestSupport.exerciseRecordContract(IrFixtures.lifecycle(), IrFixtures.lifecycle());
        IrTestSupport.exerciseRecordContract(IrFixtures.hit(), IrFixtures.hit());
        IrTestSupport.exerciseRecordContract(IrFixtures.part(), IrFixtures.part());
        IrTestSupport.exerciseRecordContract(IrFixtures.costModifier(), IrFixtures.costModifier());
        IrTestSupport.exerciseRecordContract(IrFixtures.skill(), IrFixtures.skill());
        IrTestSupport.exerciseRecordContract(IrFixtures.passive(), IrFixtures.passive());
        IrTestSupport.exerciseRecordContract(IrFixtures.latentAbility(), IrFixtures.latentAbility());
        IrTestSupport.exerciseRecordContract(IrFixtures.supportSkill(), IrFixtures.supportSkill());
        IrTestSupport.exerciseRecordContract(IrFixtures.accessory(), IrFixtures.accessory());
        IrTestSupport.exerciseRecordContract(
                IrFixtures.conditionalStatBonus(), IrFixtures.conditionalStatBonus());
        IrTestSupport.exerciseRecordContract(IrFixtures.booster(), IrFixtures.booster());
        IrTestSupport.exerciseRecordContract(IrFixtures.chip(), IrFixtures.chip());
        IrTestSupport.exerciseRecordContract(IrFixtures.character(), IrFixtures.character());
        IrTestSupport.exerciseRecordContract(IrFixtures.style(), IrFixtures.style());
        IrTestSupport.exerciseRecordContract(IrFixtures.enemyBar(), IrFixtures.enemyBar());
        IrTestSupport.exerciseRecordContract(IrFixtures.elementShield(), IrFixtures.elementShield());
        IrTestSupport.exerciseRecordContract(IrFixtures.resistances(), IrFixtures.resistances());
        IrTestSupport.exerciseRecordContract(IrFixtures.enemyBaseParam(), IrFixtures.enemyBaseParam());
        IrTestSupport.exerciseRecordContract(IrFixtures.patternEntry(), IrFixtures.patternEntry());
        IrTestSupport.exerciseRecordContract(IrFixtures.enemy(), IrFixtures.enemy());
        IrTestSupport.exerciseRecordContract(IrFixtures.scoreAttackRule(), IrFixtures.scoreAttackRule());
        IrTestSupport.exerciseRecordContract(IrFixtures.odOverride(), IrFixtures.odOverride());
        IrTestSupport.exerciseRecordContract(IrFixtures.scoreAttackBattle(), IrFixtures.scoreAttackBattle());
        IrTestSupport.exerciseRecordContract(IrFixtures.scoreAttackCalc(), IrFixtures.scoreAttackCalc());
        IrTestSupport.exerciseRecordContract(IrFixtures.scoreAttack(), IrFixtures.scoreAttack());
        IrTestSupport.exerciseRecordContract(IrFixtures.statefulMechanic(), IrFixtures.statefulMechanic());
        IrTestSupport.exerciseRecordContract(IrFixtures.auditReport(), IrFixtures.auditReport());
        IrTestSupport.exerciseRecordContract(IrFixtures.masterData(), IrFixtures.masterData());
    }

    @Test
    void allRecordsNormalizeNullStringsAndCollections() {
        MasterVersionInfo version = new MasterVersionInfo(null, null, null, null);
        assertEquals("", version.version());
        assertEquals("", version.date());
        assertEquals("", version.sha256());
        assertEquals("", version.assetLayout());

        BattleConfigIr battle = new BattleConfigIr(
                1, 2, 3, 4, 5, 2.5, null, null, null, null, null, null, null,
                0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9);
        assertEmptyImmutableList(battle.normalOdDamageMultipliers());
        assertEmptyImmutableList(battle.exOdDamageMultipliers());
        assertEmptyImmutableList(battle.normalOdSpRecovery());
        assertEmptyImmutableList(battle.exOdSpRecovery());
        assertEmptyImmutableList(battle.normalOdTurnCounts());
        assertEmptyImmutableList(battle.exOdTurnCounts());
        assertEmptyImmutableMap(battle.funnelHitMultipliers());
        assertEquals(2.5, battle.baseHitOdPercent());

        SpecialStatusIr status = new SpecialStatusIr(
                1, 2, null, null, null, null, null, false, false, false, false, false, false);
        assertEquals("", status.label());
        assertEquals("", status.type());
        assertEquals("", status.positiveType());
        assertEquals("", status.category());
        assertEquals("", status.limitCategory());

        RoleAbilityIr roleAbility = new RoleAbilityIr(null, null, null, null, null);
        assertEquals("", roleAbility.label());
        assertEquals("", roleAbility.icon());
        assertNull(roleAbility.name());
        assertNull(roleAbility.description());
        assertNull(roleAbility.subText());

        EffectLifecycleIr lifecycle = new EffectLifecycleIr(false, null, null, null, null);
        assertEquals("", lifecycle.category());
        assertEquals(EffectLimitType.NONE, lifecycle.limitType());
        assertEquals(EffectExitCond.NONE, lifecycle.exitCond());
        assertEmptyImmutableList(lifecycle.exitVal());

        CompiledHit hit = new CompiledHit(1, null, 1.0);
        assertEquals(HitPhase.MAIN, hit.phase());

        CompiledSkillPart part = new CompiledSkillPart(
                null, IrFixtures.primitive(), null, null, null, null, null, null, 0, 0,
                null, null, null, null, null, null, null, null, null);
        assertEquals("", part.label());
        assertEquals(TargetType.NONE, part.targetType());
        assertEquals("", part.weaponType());
        assertEmptyImmutableList(part.elements());
        assertEmptyImmutableList(part.power());
        assertEmptyImmutableList(part.value());
        assertEmptyImmutableList(part.strval());
        assertEmptyImmutableList(part.growth());
        assertEmptyImmutableList(part.hits());
        assertEquals("", part.cond());
        assertEquals("", part.hitCondition());
        assertEquals("", part.targetCondition());
        assertEmptyImmutableList(part.specialStatusLabels());
        assertNull(part.multipliers());
        assertNull(part.statWeights());
        assertNull(part.lifecycle());
        assertThrows(
                NullPointerException.class,
                () -> new CompiledSkillPart(
                        null, null, null, null, null, null, null, null, 0, 0,
                        null, null, null, null, null, null, null, null, null),
                "primitive 为 null 时应抛 NullPointerException");

        CostModifierIr costModifier = new CostModifierIr(0, null);
        assertEquals("", costModifier.overwriteCond());

        CompiledSkill skill = new CompiledSkill(
                1, null, null, null, 0, null, null, 0, 0, 0, false, false,
                null, null, null, null, null, null, null, null, null);
        assertEquals("", skill.label());
        assertEquals(TargetType.NONE, skill.targetType());
        assertEquals(ConsumeType.SP, skill.consumeType());
        assertEmptyImmutableList(skill.useCountByRank());
        assertNull(skill.costModifier());
        assertEquals("", skill.cond());
        assertEquals("", skill.iucCond());
        assertEquals("", skill.cardForm());
        assertEmptyImmutableList(skill.skillHits());
        assertEmptyImmutableList(skill.preEffects());
        assertEmptyImmutableList(skill.attackParts());
        assertEmptyImmutableList(skill.postEffects());

        CompiledPassive passive = new CompiledPassive(
                1, null, null, null, null, null, 0, 0, 0, null, null);
        assertEquals("", passive.label());
        assertEquals(EffectTiming.NONE, passive.timing());
        assertEquals("", passive.condition());
        assertEquals("", passive.cardForm());
        assertEmptyImmutableList(passive.parts());

        CompiledLatentAbility latent = new CompiledLatentAbility(
                1, null, null, null, null, null, null, 0, null);
        assertEquals("", latent.label());
        assertEquals("", latent.styleLabel());
        assertEquals(EffectTiming.NONE, latent.timing());
        assertEquals("", latent.condition());
        assertEmptyImmutableList(latent.parts());

        CompiledSupportSkill support = new CompiledSupportSkill(1, null, null, null, null, null, null);
        assertEquals("", support.label());
        assertEquals(EffectTiming.NONE, support.timing());
        assertEquals("", support.condition());
        assertEmptyImmutableList(support.parts());

        CompiledAccessory accessory = new CompiledAccessory(
                1, null, null, null, 0, 0, null, null, null, null);
        assertEquals("", accessory.label());
        assertEquals("", accessory.category());
        assertEmptyImmutableMap(accessory.statBonuses());
        assertEmptyImmutableList(accessory.randomPassives());
        assertEmptyImmutableList(accessory.orbSkills());
        assertEmptyImmutableList(accessory.fixedPassives());
        assertEmptyImmutableList(accessory.conditionalStatBonuses());

        CompiledAccessory fullAccessory = new CompiledAccessory(
                1, null, null, null, 0, 0, null, null, null, null, null, null);
        assertEmptyImmutableList(fullAccessory.fixedPassives());
        assertEmptyImmutableList(fullAccessory.conditionalStatBonuses());

        ConditionalStatBonus conditionalStatBonus = new ConditionalStatBonus(null, 0.0, null);
        assertEquals("", conditionalStatBonus.type());
        assertEquals("", conditionalStatBonus.condition());

        CompiledBooster booster = new CompiledBooster(1, null, null, 0, null);
        assertEquals("", booster.label());
        assertEmptyImmutableMap(booster.statBonuses());

        CompiledChip chip = new CompiledChip(1, null, null, 0, null);
        assertEquals("", chip.label());
        assertEmptyImmutableMap(chip.statBonuses());

        CompiledCharacter character = new CompiledCharacter(
                1, null, null, null, 0, 0, null, 0, null, null);
        assertEquals("", character.label());
        assertEquals("", character.team());
        assertEmptyImmutableMap(character.baseParamRanges());
        assertEmptyImmutableList(character.masterSkills());
        assertEmptyImmutableList(character.masterPassives());

        CompiledStyle style = new CompiledStyle(
                1, null, null, null, null, null, null, null, null, null, false, null, null,
                null, 0, null, null, null, null);
        assertEquals("", style.label());
        assertEquals("", style.characterLabel());
        assertEquals("", style.team());
        assertEquals("", style.role());
        assertEquals("", style.tier());
        assertEquals("", style.weaponType());
        assertEmptyImmutableList(style.elements());
        assertEquals("", style.resonanceLabel());
        assertEquals("", style.roleAbilityLabel());
        assertEmptyImmutableMap(style.baseParams());
        assertEmptyImmutableList(style.skillIds());
        assertEmptyImmutableList(style.passiveIds());
        assertEmptyImmutableList(style.latentAbilityIds());
        assertEmptyImmutableMap(style.abilityTreeStatTotals());

        EnemyBarIr bar = new EnemyBarIr(null, 0L, null, false);
        assertEquals("", bar.kind());
        assertEquals("", bar.groupLabel());

        ElementShieldIr shield = new ElementShieldIr(0.0, 0L, null);
        assertEmptyImmutableList(shield.elements());

        EnemyPatternEntryIr pattern = new EnemyPatternEntryIr(1, null, 0, false, false, 0, null, null);
        assertEquals("", pattern.phaseGroup());
        assertEquals("", pattern.condition());
        assertEmptyImmutableList(pattern.skillIds());

        CompiledEnemy enemy = new CompiledEnemy(
                1, null, null, null, null, null, null, 0, null, null, null);
        assertEquals("", enemy.label());
        assertEmptyImmutableList(enemy.dpBars());
        assertEmptyImmutableList(enemy.hpBars());
        assertNull(enemy.elementShield());
        assertEmptyImmutableList(enemy.skills());
        assertEmptyImmutableList(enemy.pattern());

        ScoreAttackRuleIr rule = new ScoreAttackRuleIr(
                1, null, null, null, null, null, 0, 0, 0, 0, 0, null, null);
        assertEquals("", rule.label());
        assertEquals("", rule.ruleType());
        assertEquals("", rule.target());
        assertEmptyImmutableList(rule.timings());
        assertEmptyImmutableList(rule.parts());

        ScoreAttackOdOverrideIr override = new ScoreAttackOdOverrideIr(false, null, null, null, 0);
        assertEmptyImmutableList(override.odDamageMultipliers());
        assertEmptyImmutableList(override.odSpRecovery());
        assertEmptyImmutableList(override.odTurnCounts());
        assertEmptyImmutableList(override.perHitBps());
        assertEmptyImmutableList(override.perStatusBps());
        assertEmptyImmutableList(override.perHitTakenBps());
        assertEquals(2.5, override.perHitPercentForGauge(0.0, 2.5));
        assertEquals(0.0, override.perStatusPercentForGauge(0.0));
        assertEquals(0.0, override.perHitTakenPercentForGauge(0.0));

        ScoreAttackOdOverrideIr bpsOverride = new ScoreAttackOdOverrideIr(
                true, List.of(1.5), List.of(5), List.of(1), 5,
                List.of(100, 25), List.of(1200, 800), List.of(2000, 1500));
        assertEquals(1.0, bpsOverride.perHitPercentForGauge(0.0, 2.5));
        assertEquals(0.25, bpsOverride.perHitPercentForGauge(250.0, 2.5));
        assertEquals(12.0, bpsOverride.perStatusPercentForGauge(99.9));
        assertEquals(8.0, bpsOverride.perStatusPercentForGauge(100.0));
        assertEquals(20.0, bpsOverride.perHitTakenPercentForGauge(-10.0));
        assertEquals(15.0, bpsOverride.perHitTakenPercentForGauge(500.0));

        ScoreAttackBattleIr battleIr = new ScoreAttackBattleIr(
                1, null, 0, null, 0, 0, null, null, null, null, null, 0);
        assertEquals("", battleIr.label());
        assertEmptyImmutableList(battleIr.enemyLabels());
        assertEmptyImmutableList(battleIr.borderList());
        assertEmptyImmutableList(battleIr.dpList());
        assertEmptyImmutableList(battleIr.hpList());
        assertEmptyImmutableList(battleIr.atkRateList());

        CompiledScoreAttack scoreAttack = new CompiledScoreAttack(
                1, null, null, null, null, null, 0, null, null);
        assertEquals("", scoreAttack.label());
        assertNull(scoreAttack.exOdOverride());
        assertEmptyImmutableList(scoreAttack.battles());
        assertEmptyImmutableList(scoreAttack.rules());

        StatefulMechanicEntry mechanic = new StatefulMechanicEntry(null, null, null, null);
        assertEquals("", mechanic.skillType());
        assertEquals("", mechanic.category());
        assertEquals("", mechanic.description());
        assertEmptyImmutableList(mechanic.sampleSkillLabels());

        CompiledMasterData masterData = new CompiledMasterData(
                null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        assertNull(masterData.versionInfo());
        assertNull(masterData.battleConfig());
        assertEmptyImmutableList(masterData.specialStatuses());
        assertEmptyImmutableList(masterData.roleAbilities());
        assertEmptyImmutableList(masterData.characters());
        assertEmptyImmutableList(masterData.styles());
        assertEmptyImmutableList(masterData.skills());
        assertEmptyImmutableList(masterData.passives());
        assertEmptyImmutableList(masterData.latentAbilities());
        assertEmptyImmutableList(masterData.supportSkills());
        assertEmptyImmutableList(masterData.accessories());
        assertEmptyImmutableList(masterData.boosters());
        assertEmptyImmutableList(masterData.chips());
        assertEmptyImmutableList(masterData.enemies());
        assertEmptyImmutableList(masterData.scoreAttacks());
        assertNull(masterData.auditReport());
    }

    @Test
    void recordsCopyProvidedCollectionsDefensively() {
        List<Double> multipliers = new ArrayList<>(List.of(1.0));
        Map<String, Double> funnel = new HashMap<>(Map.of("f", 0.5));
        BattleConfigIr battle = new BattleConfigIr(
                1, 2, 3, 4, 5, 2.5, multipliers, multipliers, null, null, null, null, funnel,
                0.1, 0.2, 0.3, 0.4, 0.5, 0.6, 0.7, 0.8, 0.9);
        multipliers.add(2.0);
        funnel.put("g", 0.75);
        assertEquals(1, battle.normalOdDamageMultipliers().size(), "列表应已防御性拷贝");
        assertEquals(1, battle.exOdDamageMultipliers().size(), "列表应已防御性拷贝");
        assertEquals(1, battle.funnelHitMultipliers().size(), "映射应已防御性拷贝");
        assertImmutableList(battle.normalOdDamageMultipliers());
        assertImmutableMap(battle.funnelHitMultipliers());

        List<Integer> exitVal = new ArrayList<>(List.of(1));
        EffectLifecycleIr lifecycle =
                new EffectLifecycleIr(false, "c", EffectLimitType.ONCE, EffectExitCond.COUNT, exitVal);
        exitVal.add(2);
        assertEquals(1, lifecycle.exitVal().size());
        assertImmutableList(lifecycle.exitVal());

        List<CompiledHit> hits = new ArrayList<>(List.of(IrFixtures.hit()));
        List<String> elements = new ArrayList<>(List.of("fire"));
        List<CompiledSkillPart> parts = new ArrayList<>(List.of(IrFixtures.part()));
        CompiledSkillPart part = new CompiledSkillPart(
                "l", IrFixtures.primitive(), TargetType.SELF, "slash", elements, null, null, null,
                0, 0, null, null, null, hits, null, null, null, null, null);
        hits.clear();
        elements.clear();
        assertEquals(1, part.hits().size());
        assertEquals(1, part.elements().size());
        assertImmutableList(part.hits());
        assertImmutableList(part.elements());

        List<Integer> useCount = new ArrayList<>(List.of(1));
        List<CompiledSkillPart> preEffects = new ArrayList<>(parts);
        CompiledSkill skill = new CompiledSkill(
                1, "s", null, null, 1, TargetType.SELF, ConsumeType.SP, 0, 0, 0, false, false,
                useCount, null, null, null, null, null, preEffects, null, null);
        useCount.add(2);
        preEffects.clear();
        assertEquals(1, skill.useCountByRank().size());
        assertEquals(1, skill.preEffects().size());
        assertImmutableList(skill.useCountByRank());
        assertImmutableList(skill.preEffects());

        Map<String, Double> statBonuses = new HashMap<>(Map.of("atk", 1.0));
        List<CompiledPassive> randomPassives = new ArrayList<>(List.of(IrFixtures.passive()));
        List<CompiledPassive> fixedPassives = new ArrayList<>(List.of(IrFixtures.passive()));
        List<ConditionalStatBonus> conditionalStatBonuses =
                new ArrayList<>(List.of(IrFixtures.conditionalStatBonus()));
        CompiledAccessory accessory = new CompiledAccessory(
                1, "a", null, null, 0, 0, "c", statBonuses, randomPassives, null,
                fixedPassives, conditionalStatBonuses);
        statBonuses.put("hp", 2.0);
        randomPassives.clear();
        fixedPassives.clear();
        conditionalStatBonuses.clear();
        assertEquals(1, accessory.statBonuses().size());
        assertEquals(1, accessory.randomPassives().size());
        assertEquals(1, accessory.fixedPassives().size());
        assertEquals(1, accessory.conditionalStatBonuses().size());
        assertImmutableList(accessory.fixedPassives());
        assertImmutableList(accessory.conditionalStatBonuses());

        Map<String, Double> boosterBonuses = new HashMap<>(Map.of("hp", 1.0));
        CompiledBooster booster = new CompiledBooster(1, "b", null, 1, boosterBonuses);
        boosterBonuses.clear();
        assertEquals(1, booster.statBonuses().size());

        Map<String, Double> chipBonuses = new HashMap<>(Map.of("def", 1.0));
        CompiledChip chip = new CompiledChip(1, "c", null, 1, chipBonuses);
        chipBonuses.clear();
        assertEquals(1, chip.statBonuses().size());

        Map<String, Integer> baseParams = new HashMap<>(Map.of("atk", 1));
        List<Integer> skillIds = new ArrayList<>(List.of(1));
        CompiledStyle style = new CompiledStyle(
                1, "s", "c", null, null, "t", "r", "tier", "w", null, false, null, null,
                baseParams, 0, skillIds, null, null, null);
        baseParams.clear();
        skillIds.clear();
        assertEquals(1, style.baseParams().size());
        assertEquals(1, style.skillIds().size());

        List<EnemyBarIr> dpBars = new ArrayList<>(List.of(IrFixtures.enemyBar()));
        CompiledEnemy enemy = new CompiledEnemy(
                1, "e", null, null, null, dpBars, null, 0, null, null, null);
        dpBars.clear();
        assertEquals(1, enemy.dpBars().size());

        List<EffectTiming> timings = new ArrayList<>(List.of(EffectTiming.NONE));
        ScoreAttackRuleIr rule = new ScoreAttackRuleIr(
                1, "r", null, null, "rt", "t", 0, 0, 0, 0, 0, timings, null);
        timings.clear();
        assertEquals(1, rule.timings().size());

        List<Double> odMultipliers = new ArrayList<>(List.of(1.0));
        List<Integer> perHitBps = new ArrayList<>(List.of(100));
        List<Integer> perStatusBps = new ArrayList<>(List.of(1200));
        List<Integer> perHitTakenBps = new ArrayList<>(List.of(2000));
        ScoreAttackOdOverrideIr override = new ScoreAttackOdOverrideIr(
                false, odMultipliers, null, null, 0, perHitBps, perStatusBps, perHitTakenBps);
        odMultipliers.clear();
        perHitBps.clear();
        perStatusBps.clear();
        perHitTakenBps.clear();
        assertEquals(1, override.odDamageMultipliers().size());
        assertEquals(1, override.perHitBps().size());
        assertEquals(1, override.perStatusBps().size());
        assertEquals(1, override.perHitTakenBps().size());

        List<String> enemyLabels = new ArrayList<>(List.of("e1"));
        ScoreAttackBattleIr scoreBattle = new ScoreAttackBattleIr(
                1, "b", 0, null, 0, 0, enemyLabels, null, null, null, null, 0);
        enemyLabels.clear();
        assertEquals(1, scoreBattle.enemyLabels().size());

        List<ScoreAttackBattleIr> battles = new ArrayList<>(List.of(IrFixtures.scoreAttackBattle()));
        CompiledScoreAttack scoreAttack = new CompiledScoreAttack(
                1, "sa", null, null, null, null, 0, battles, null);
        battles.clear();
        assertEquals(1, scoreAttack.battles().size());

        List<String> sampleLabels = new ArrayList<>(List.of("s1"));
        StatefulMechanicEntry mechanic = new StatefulMechanicEntry("st", "c", "d", sampleLabels);
        sampleLabels.clear();
        assertEquals(1, mechanic.sampleSkillLabels().size());

        List<String> unmapped = new ArrayList<>(List.of("x"));
        AuditReportIr report = new AuditReportIr(
                1, 1, 1, unmapped, null, null, null, null, null, null, null);
        unmapped.clear();
        assertEquals(1, report.unmappedSkillTypes().size());
        assertFalse(report.gatePassed());

        List<CompiledCharacter> characters = new ArrayList<>(List.of(IrFixtures.character()));
        CompiledMasterData masterData = new CompiledMasterData(
                null, null, null, null, characters, null, null, null, null, null, null, null, null, null, null, null);
        characters.clear();
        assertEquals(1, masterData.characters().size());
    }

    @Test
    void compiledCharacterCopiesNestedListsDefensively() {
        List<Integer> inner = new ArrayList<>(List.of(1, 2));
        Map<String, List<Integer>> ranges = new HashMap<>();
        ranges.put("atk", inner);
        CompiledCharacter character = new CompiledCharacter(
                1, "c", null, "t", 0, 0, ranges, 0, null, null);

        inner.add(3);
        ranges.put("hp", List.of(9));

        assertEquals(List.of(1, 2), character.baseParamRanges().get("atk"), "内层列表应已深拷贝");
        assertEquals(1, character.baseParamRanges().size(), "外层映射应已防御性拷贝");
        assertImmutableMap(character.baseParamRanges());
        assertImmutableList(character.baseParamRanges().get("atk"));
        assertThrows(
                UnsupportedOperationException.class,
                () -> character.baseParamRanges().get("atk").add(99),
                "内层列表应为不可变实现");
    }

    private static AuditReportIr reportWith(
            List<String> unmappedSkillTypes,
            List<String> unknownDslSymbols,
            List<String> dslParseErrors,
            List<String> unknownTimings,
            List<String> unknownExitConds,
            List<String> unknownTargetTypes,
            List<String> unknownConsumeTypes) {
        return reportWith(
                unmappedSkillTypes,
                unknownDslSymbols,
                dslParseErrors,
                unknownTimings,
                unknownExitConds,
                unknownTargetTypes,
                unknownConsumeTypes,
                List.of());
    }

    private static AuditReportIr reportWith(
            List<String> unmappedSkillTypes,
            List<String> unknownDslSymbols,
            List<String> dslParseErrors,
            List<String> unknownTimings,
            List<String> unknownExitConds,
            List<String> unknownTargetTypes,
            List<String> unknownConsumeTypes,
            List<StatefulMechanicEntry> statefulMechanics) {
        return new AuditReportIr(
                337,
                336,
                100,
                unmappedSkillTypes,
                unknownDslSymbols,
                dslParseErrors,
                unknownTimings,
                unknownExitConds,
                unknownTargetTypes,
                unknownConsumeTypes,
                statefulMechanics);
    }

    /**
     * 保持插入顺序的映射构建器。
     */
    private static final class LinkedHashMapOf {

        private final Map<String, Integer> map = new java.util.LinkedHashMap<>();

        LinkedHashMapOf put(String key, int value) {
            map.put(key, value);
            return this;
        }

        Map<String, Integer> build() {
            return map;
        }
    }
}
