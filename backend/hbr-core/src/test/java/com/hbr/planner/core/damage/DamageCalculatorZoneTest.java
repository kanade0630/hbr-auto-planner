package com.hbr.planner.core.damage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DamageCalculatorZoneTest {

    private static final double TOLERANCE = 1e-9;

    private static final String COMMAND_NAME = "\u6307\u6325(\u522b\u6539)";

    private static BuffSkillInput buff(String name, double maxPower, double border, double currentAttr,
            double moraleFighting, int orb, int skillLevel, double passive, int layers, boolean isCommand) {
        return new BuffSkillInput(name, maxPower, border, currentAttr, moraleFighting, orb, skillLevel, passive, layers,
                isCommand);
    }

    private static DebuffSkillInput debuff(String name, double maxPower, double minPower, double border,
            double currentAttr, double moraleDebuffs, int orb, int skillLevel, double passive, int layers) {
        return new DebuffSkillInput(name, maxPower, minPower, border, currentAttr, moraleDebuffs, orb, skillLevel,
                passive, layers);
    }

    @Test
    void section11BuffMatchesDocumentedValue() {
        BuffPowerDetail detail =
                DamageCalculator.calcBuffPowerDetail(buff("victory", 180.0, 143.0, 500.0, 0.0, 0, 1, 1.2, 2, false));

        assertEquals(180.0, detail.basePower(), TOLERANCE);
        assertEquals(0.0, detail.orbPower(), TOLERANCE);
        assertEquals(12.852, detail.overDiffPower(), TOLERANCE);
        assertEquals(2.4, detail.multiplierFactor(), TOLERANCE);
        assertEquals(462.8448, detail.finalPower(), 1e-6);
    }

    @Test
    void buffBasePowerIsFullWhenAttributeIsNotPositive() {
        BuffPowerDetail detail =
                DamageCalculator.calcBuffPowerDetail(buff("x", 180.0, 143.0, -50.0, 0.0, 3, 1, 1.0, 1, false));

        assertEquals(180.0, detail.basePower(), TOLERANCE);
        assertEquals(21.6, detail.orbPower(), 1e-9);
        assertEquals(0.0, detail.overDiffPower(), TOLERANCE);
        assertEquals(201.6, detail.finalPower(), 1e-9);
    }

    @Test
    void buffBasePowerIsFullWhenBorderIsZero() {
        BuffPowerDetail detail =
                DamageCalculator.calcBuffPowerDetail(buff("x", 180.0, 0.0, 100.0, 0.0, 2, 1, 1.0, 1, false));

        assertEquals(180.0, detail.basePower(), TOLERANCE);
        assertEquals(4.8, detail.orbPower(), 1e-9);
        assertEquals(3.6, detail.overDiffPower(), 1e-9);
        assertEquals(188.4, detail.finalPower(), 1e-9);
    }

    @Test
    void buffBasePowerScalesInsideBorder() {
        BuffPowerDetail detail =
                DamageCalculator.calcBuffPowerDetail(buff("x", 180.0, 143.0, 100.0, 0.0, 2, 1, 1.0, 1, false));

        assertEquals(125.87412587412587, detail.basePower(), TOLERANCE);
        assertEquals(3.2505643340857793, detail.orbPower(), TOLERANCE);
        assertEquals(0.0, detail.overDiffPower(), TOLERANCE);
        assertEquals(129.12469020821163, detail.finalPower(), TOLERANCE);
    }

    @Test
    void buffOrbPowerIsSaturatedForCommandFlag() {
        BuffPowerDetail detail =
                DamageCalculator.calcBuffPowerDetail(buff("x", 180.0, 143.0, 500.0, 0.0, 3, 1, 1.0, 1, true));

        assertEquals(180.0, detail.basePower(), TOLERANCE);
        assertEquals(21.6, detail.orbPower(), 1e-9);
        assertEquals(0.0, detail.overDiffPower(), TOLERANCE, "command buffs never get over-diff power");
        assertEquals(201.6, detail.finalPower(), 1e-9);
    }

    @Test
    void buffCommandIsDetectedByName() {
        BuffPowerDetail byName = DamageCalculator
                .calcBuffPowerDetail(buff(COMMAND_NAME, 180.0, 143.0, 500.0, 0.0, 3, 1, 1.0, 1, false));
        BuffPowerDetail byFlag =
                DamageCalculator.calcBuffPowerDetail(buff("x", 180.0, 143.0, 500.0, 0.0, 3, 1, 1.0, 1, true));

        assertEquals(byFlag.finalPower(), byName.finalPower(), TOLERANCE);
        assertEquals(21.6, byName.orbPower(), 1e-9);
        assertEquals(0.0, byName.overDiffPower(), TOLERANCE);
    }

    @Test
    void buffOrbPowerSaturatesWhenAttributeExceedsBorderPlusOffset() {
        BuffPowerDetail detail =
                DamageCalculator.calcBuffPowerDetail(buff("x", 180.0, 143.0, 600.0, 0.0, 3, 1, 1.0, 1, false));

        assertEquals(21.6, detail.orbPower(), 1e-9);
        assertEquals(16.452, detail.overDiffPower(), 1e-9);
        assertEquals(218.052, detail.finalPower(), 1e-9);
    }

    @Test
    void buffNullNameIsTreatedAsRegularBuff() {
        BuffPowerDetail detail =
                DamageCalculator.calcBuffPowerDetail(buff(null, 180.0, 143.0, 500.0, 0.0, 3, 1, 1.0, 1, false));

        assertEquals(21.6, detail.orbPower(), 1e-9);
        assertEquals(12.852, detail.overDiffPower(), 1e-9);
        assertEquals(214.452, detail.finalPower(), 1e-9);
    }

    @Test
    void buffLayersZeroAnnihilatesRow() {
        BuffPowerDetail detail =
                DamageCalculator.calcBuffPowerDetail(buff("x", 180.0, 143.0, 500.0, 0.0, 0, 1, 1.2, 0, false));

        assertEquals(0.0, detail.multiplierFactor(), TOLERANCE);
        assertEquals(0.0, detail.finalPower(), TOLERANCE);
    }

    @Test
    void buffPassiveZeroFallsBackToOne() {
        BuffPowerDetail detail =
                DamageCalculator.calcBuffPowerDetail(buff("x", 180.0, 143.0, 500.0, 0.0, 0, 1, 0.0, 2, false));

        assertEquals(2.0, detail.multiplierFactor(), TOLERANCE);
        assertEquals(385.704, detail.finalPower(), 1e-9);
    }

    @Test
    void buffMoraleFightingIsAddedToAttribute() {
        BuffPowerDetail detail =
                DamageCalculator.calcBuffPowerDetail(buff("x", 180.0, 143.0, 100.0, 43.0, 2, 2, 1.5, 3, false));

        assertEquals(183.6, detail.basePower(), TOLERANCE);
        assertEquals(4.648306997742664, detail.orbPower(), TOLERANCE);
        assertEquals(0.0, detail.overDiffPower(), TOLERANCE);
        assertEquals(4.5, detail.multiplierFactor(), TOLERANCE);
        assertEquals(847.1173814898419, detail.finalPower(), TOLERANCE);
    }

    @Test
    void buffTotalSumsRows() {
        List<BuffSkillInput> buffs = List.of(
                buff("a", 180.0, 143.0, 500.0, 0.0, 0, 1, 1.2, 2, false),
                buff("b", 180.0, 143.0, 500.0, 0.0, 3, 1, 1.0, 1, true));

        double expected = DamageCalculator.calcBuffPowerDetail(buffs.get(0)).finalPower()
                + DamageCalculator.calcBuffPowerDetail(buffs.get(1)).finalPower();

        assertEquals(expected, DamageCalculator.calcBuffTotal(buffs), TOLERANCE);
        assertEquals(0.0, DamageCalculator.calcBuffTotal(List.of()), TOLERANCE);
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calcBuffTotal(null));
    }

    @Test
    void buffTotalRejectsNullRow() {
        List<BuffSkillInput> buffs = new ArrayList<>();
        buffs.add(null);

        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calcBuffTotal(buffs));
    }

    @Test
    void withMoraleFightingReturnsCopy() {
        BuffSkillInput original = buff("x", 180.0, 143.0, 500.0, 10.0, 0, 1, 1.0, 1, false);
        BuffSkillInput updated = original.withMoraleFighting(0.0);

        assertEquals(10.0, original.moraleFighting(), TOLERANCE);
        assertEquals(0.0, updated.moraleFighting(), TOLERANCE);
        assertEquals(500.0, updated.currentAttr(), TOLERANCE);
        assertThrows(IllegalArgumentException.class, () -> original.withMoraleFighting(Double.NaN));
    }

    @Test
    void buffInputRejectsInvalidValues() {
        assertThrows(IllegalArgumentException.class,
                () -> buff("x", -1.0, 143.0, 0.0, 0.0, 0, 1, 1.0, 1, false));
        assertThrows(IllegalArgumentException.class,
                () -> buff("x", 1.0, -143.0, 0.0, 0.0, 0, 1, 1.0, 1, false));
        assertThrows(IllegalArgumentException.class,
                () -> buff("x", 1.0, 143.0, 0.0, 0.0, -1, 1, 1.0, 1, false));
        assertThrows(IllegalArgumentException.class,
                () -> buff("x", 1.0, 143.0, 0.0, 0.0, 0, -1, 1.0, 1, false));
        assertThrows(IllegalArgumentException.class,
                () -> buff("x", 1.0, 143.0, 0.0, 0.0, 0, 1, 1.0, -1, false));
        assertThrows(IllegalArgumentException.class,
                () -> buff("x", Double.NaN, 143.0, 0.0, 0.0, 0, 1, 1.0, 1, false));
        assertThrows(IllegalArgumentException.class,
                () -> buff("x", 1.0, Double.NaN, 0.0, 0.0, 0, 1, 1.0, 1, false));
        assertThrows(IllegalArgumentException.class,
                () -> buff("x", 1.0, 143.0, Double.NaN, 0.0, 0, 1, 1.0, 1, false));
        assertThrows(IllegalArgumentException.class,
                () -> buff("x", 1.0, 143.0, 0.0, Double.NaN, 0, 1, 1.0, 1, false));
        assertThrows(IllegalArgumentException.class,
                () -> buff("x", 1.0, 143.0, 0.0, 0.0, 0, 1, Double.NaN, 1, false));
    }

    @Test
    void calcBuffPowerDetailRejectsNullInput() {
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calcBuffPowerDetail(null));
    }

    @Test
    void section11DebuffMatchesDocumentedValue() {
        DebuffPowerDetail detail = DamageCalculator.calcDebuffPowerDetail(
                debuff("fragile", 60.0, 42.0, 132.0, 550.0, 0.0, 0, 1, 1.0, 2), 400.0);

        assertEquals(60.0, detail.basePower(), TOLERANCE);
        assertEquals(0.0, detail.orbPower(), TOLERANCE);
        assertEquals(1.08, detail.overDiffPower(), TOLERANCE);
        assertEquals(2.0, detail.multiplierFactor(), TOLERANCE);
        assertEquals(122.16, detail.finalPower(), 1e-9);
    }

    @Test
    void debuffUsesMinimumPowerWhenDeltaIsNotPositive() {
        DebuffPowerDetail detail = DamageCalculator.calcDebuffPowerDetail(
                debuff("x", 60.0, 42.0, 132.0, 300.0, 0.0, 3, 1, 1.0, 1), 400.0);

        assertEquals(42.0, detail.basePower(), TOLERANCE);
        assertEquals(2.52, detail.orbPower(), TOLERANCE);
        assertEquals(0.0, detail.overDiffPower(), TOLERANCE);
        assertEquals(44.52, detail.finalPower(), 1e-9);
    }

    @Test
    void debuffInterpolatesInsideBorder() {
        DebuffPowerDetail detail = DamageCalculator.calcDebuffPowerDetail(
                debuff("x", 60.0, 42.0, 132.0, 470.0, 0.0, 3, 1, 1.0, 1), 400.0);

        assertEquals(51.54545454545455, detail.basePower(), TOLERANCE);
        assertEquals(2.845862068965517, detail.orbPower(), TOLERANCE);
        assertEquals(0.0, detail.overDiffPower(), TOLERANCE);
        assertEquals(54.39131661442006, detail.finalPower(), TOLERANCE);
    }

    @Test
    void debuffSaturatesAboveBorderPlusOrbOffset() {
        DebuffPowerDetail detail = DamageCalculator.calcDebuffPowerDetail(
                debuff("x", 60.0, 42.0, 132.0, 700.0, 0.0, 3, 1, 1.0, 1), 400.0);

        assertEquals(60.0, detail.basePower(), TOLERANCE);
        assertEquals(3.6, detail.orbPower(), 1e-9);
        assertEquals(10.08, detail.overDiffPower(), 1e-9);
        assertEquals(73.68, detail.finalPower(), 1e-9);
    }

    @Test
    void debuffWithZeroBorderSkipsInterpolation() {
        DebuffPowerDetail detail = DamageCalculator.calcDebuffPowerDetail(
                debuff("x", 60.0, 42.0, 0.0, 450.0, 0.0, 3, 1, 1.0, 1), 400.0);

        assertEquals(60.0, detail.basePower(), TOLERANCE);
        assertEquals(3.06, detail.orbPower(), 1e-9);
        assertEquals(3.0, detail.overDiffPower(), 1e-9);
        assertEquals(66.06, detail.finalPower(), 1e-9);
    }

    @Test
    void debuffLayersZeroAnnihilatesRow() {
        DebuffPowerDetail detail = DamageCalculator.calcDebuffPowerDetail(
                debuff("x", 60.0, 42.0, 132.0, 550.0, 0.0, 0, 1, 1.0, 0), 400.0);

        assertEquals(0.0, detail.multiplierFactor(), TOLERANCE);
        assertEquals(0.0, detail.finalPower(), TOLERANCE);
    }

    @Test
    void debuffPassiveZeroFallsBackToOne() {
        DebuffPowerDetail detail = DamageCalculator.calcDebuffPowerDetail(
                debuff("x", 60.0, 42.0, 132.0, 550.0, 0.0, 0, 1, 0.0, 2), 400.0);

        assertEquals(2.0, detail.multiplierFactor(), TOLERANCE);
        assertEquals(122.16, detail.finalPower(), 1e-9);
    }

    @Test
    void debuffMoraleIsAddedToAttribute() {
        DebuffPowerDetail detail = DamageCalculator.calcDebuffPowerDetail(
                debuff("x", 60.0, 42.0, 132.0, 500.0, 50.0, 2, 2, 1.5, 3), 400.0);

        assertEquals(61.2, detail.basePower(), TOLERANCE);
        assertEquals(2.1455172413793107, detail.orbPower(), TOLERANCE);
        assertEquals(1.1016, detail.overDiffPower(), 1e-9);
        assertEquals(4.5, detail.multiplierFactor(), TOLERANCE);
        assertEquals(290.01202758620695, detail.finalPower(), TOLERANCE);
    }

    @Test
    void debuffTotalSumsRows() {
        List<DebuffSkillInput> debuffs = List.of(
                debuff("a", 60.0, 42.0, 132.0, 550.0, 0.0, 0, 1, 1.0, 2),
                debuff("b", 60.0, 42.0, 132.0, 300.0, 0.0, 3, 1, 1.0, 1));

        double expected = DamageCalculator.calcDebuffPowerDetail(debuffs.get(0), 400.0).finalPower()
                + DamageCalculator.calcDebuffPowerDetail(debuffs.get(1), 400.0).finalPower();

        assertEquals(expected, DamageCalculator.calcDebuffTotal(debuffs, 400.0), TOLERANCE);
        assertEquals(0.0, DamageCalculator.calcDebuffTotal(List.of(), 400.0), TOLERANCE);
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calcDebuffTotal(null, 400.0));
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.calcDebuffTotal(debuffs, Double.NaN));
    }

    @Test
    void debuffTotalRejectsNullRow() {
        List<DebuffSkillInput> debuffs = new ArrayList<>();
        debuffs.add(null);

        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calcDebuffTotal(debuffs, 400.0));
    }

    @Test
    void weaknessTotalDelegatesToDebuffTotal() {
        List<DebuffSkillInput> weaknesses = List.of(debuff("w", 60.0, 42.0, 132.0, 550.0, 0.0, 0, 1, 1.0, 2));

        assertEquals(DamageCalculator.calcDebuffTotal(weaknesses, 400.0),
                DamageCalculator.calcWeaknessTotal(weaknesses, 400.0), TOLERANCE);
        assertEquals(0.0, DamageCalculator.calcWeaknessTotal(List.of(), 0.0), TOLERANCE);
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calcWeaknessTotal(null, 0.0));
    }

    @Test
    void weaknessFactorCombinesWeaponElementAndSkills() {
        assertEquals(2.25, DamageCalculator.calcWeaknessFactor(0.5, 0.5, 0.0), TOLERANCE);
        assertEquals(1.0, DamageCalculator.calcWeaknessFactor(0.0, 0.0, 0.0), TOLERANCE);
        assertEquals(3.75, DamageCalculator.calcWeaknessFactor(0.5, 0.5, 100.0), TOLERANCE);
        assertEquals(0.75, DamageCalculator.calcWeaknessFactor(-0.5, 0.5, 0.0), TOLERANCE);
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.calcWeaknessFactor(Double.NaN, 0.0, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.calcWeaknessFactor(0.0, Double.NaN, 0.0));
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.calcWeaknessFactor(0.0, 0.0, Double.NaN));
    }

    @Test
    void withMoraleDebuffsReturnsCopy() {
        DebuffSkillInput original = debuff("x", 60.0, 42.0, 132.0, 550.0, 25.0, 0, 1, 1.0, 2);
        DebuffSkillInput updated = original.withMoraleDebuffs(0.0);

        assertEquals(25.0, original.moraleDebuffs(), TOLERANCE);
        assertEquals(0.0, updated.moraleDebuffs(), TOLERANCE);
        assertEquals(550.0, updated.currentAttr(), TOLERANCE);
        assertThrows(IllegalArgumentException.class, () -> original.withMoraleDebuffs(Double.NaN));
    }

    @Test
    void debuffInputRejectsInvalidValues() {
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", -1.0, 42.0, 132.0, 0.0, 0.0, 0, 1, 1.0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", 60.0, -42.0, 132.0, 0.0, 0.0, 0, 1, 1.0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", 60.0, 42.0, -132.0, 0.0, 0.0, 0, 1, 1.0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", 60.0, 42.0, 132.0, 0.0, 0.0, -1, 1, 1.0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", 60.0, 42.0, 132.0, 0.0, 0.0, 0, -1, 1.0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", 60.0, 42.0, 132.0, 0.0, 0.0, 0, 1, 1.0, -1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", Double.NaN, 42.0, 132.0, 0.0, 0.0, 0, 1, 1.0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", 60.0, Double.NaN, 132.0, 0.0, 0.0, 0, 1, 1.0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", 60.0, 42.0, Double.NaN, 0.0, 0.0, 0, 1, 1.0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", 60.0, 42.0, 132.0, Double.NaN, 0.0, 0, 1, 1.0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", 60.0, 42.0, 132.0, 0.0, Double.NaN, 0, 1, 1.0, 1));
        assertThrows(IllegalArgumentException.class,
                () -> debuff("x", 60.0, 42.0, 132.0, 0.0, 0.0, 0, 1, Double.NaN, 1));
    }

    @Test
    void calcDebuffPowerDetailRejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.calcDebuffPowerDetail(null, 400.0));
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calcDebuffPowerDetail(
                debuff("x", 60.0, 42.0, 132.0, 550.0, 0.0, 0, 1, 1.0, 2), Double.NaN));
    }

    @Test
    void equipmentBonusHonoursCorrectedEarringFloor() {
        assertEquals(0.0, DamageCalculator.calcEquipmentBonus(new EquipmentConfig(false, false, false, 5)), TOLERANCE);
        assertEquals(10.0, DamageCalculator.calcEquipmentBonus(new EquipmentConfig(true, false, false, 5)), TOLERANCE);
        assertEquals(10.0,
                DamageCalculator.calcEquipmentBonus(new EquipmentConfig(false, true, false, 5)), TOLERANCE);
        assertEquals(15.0, DamageCalculator.calcEquipmentBonus(new EquipmentConfig(false, false, true, 1)), TOLERANCE);
        assertEquals(10.555555555555555,
                DamageCalculator.calcEquipmentBonus(new EquipmentConfig(false, false, true, 5)), TOLERANCE);
        assertEquals(5.0, DamageCalculator.calcEquipmentBonus(new EquipmentConfig(false, false, true, 10)), TOLERANCE);
        assertEquals(5.0, DamageCalculator.calcEquipmentBonus(new EquipmentConfig(false, false, true, 11)), TOLERANCE);
        assertEquals(5.0, DamageCalculator.calcEquipmentBonus(new EquipmentConfig(false, false, true, 99)), TOLERANCE);
        assertEquals(30.555555555555557,
                DamageCalculator.calcEquipmentBonus(new EquipmentConfig(true, true, true, 5)), TOLERANCE);
        assertEquals(35.0, DamageCalculator.calcEquipmentBonus(new EquipmentConfig(true, true, true, 1)), TOLERANCE);
        assertEquals(25.0, DamageCalculator.calcEquipmentBonus(new EquipmentConfig(true, true, true, 11)), TOLERANCE);
    }

    @Test
    void equipmentConfigRejectsInvalidHitCount() {
        assertThrows(IllegalArgumentException.class, () -> new EquipmentConfig(false, false, false, -1));
        assertThrows(IllegalArgumentException.class, () -> new EquipmentConfig(false, false, true, 0));
        assertThrows(IllegalArgumentException.class, () -> new EquipmentConfig(true, true, true, -5));
        assertThrows(IllegalArgumentException.class,
                () -> DamageCalculator.calcEquipmentBonus(null));
    }

    @Test
    void critDamageIsStructured() {
        assertEquals(100.0, CritDamageConfig.DEFAULT.critDmgBase(), TOLERANCE);
        assertEquals(50.0, CritDamageConfig.DEFAULT.critDmgBonus(), TOLERANCE);
        assertEquals(0.0, CritDamageConfig.DEFAULT.extraCritDmg(), TOLERANCE);

        assertEquals(150.0, DamageCalculator.calcCritDamage(true, CritDamageConfig.DEFAULT), TOLERANCE);
        assertEquals(100.0, DamageCalculator.calcCritDamage(false, CritDamageConfig.DEFAULT), TOLERANCE);
        assertEquals(1.5, DamageCalculator.calcCritFactor(true, CritDamageConfig.DEFAULT), TOLERANCE);
        assertEquals(1.0, DamageCalculator.calcCritFactor(false, CritDamageConfig.DEFAULT), TOLERANCE);
    }

    @Test
    void critToggleRemovesBothDiffBonusAndCritDamage() {
        SkillInput critSkill = new SkillInput(15_000.0, 10, 150.0, 550.0, 0.0, 400.0, true, 5, 1.0, 1.0, 1.0);
        SkillInput plainSkill = new SkillInput(15_000.0, 10, 150.0, 550.0, 0.0, 400.0, false, 5, 1.0, 1.0, 1.0);

        assertEquals(200.0, DamageCalculator.calcSkillPower(critSkill).delta0(), TOLERANCE);
        assertEquals(150.0, DamageCalculator.calcSkillPower(plainSkill).delta0(), TOLERANCE);
        assertEquals(1.5, DamageCalculator.calcCritFactor(true, CritDamageConfig.DEFAULT), TOLERANCE);
        assertEquals(1.0, DamageCalculator.calcCritFactor(false, CritDamageConfig.DEFAULT), TOLERANCE);
    }

    @Test
    void critDamageStandardFactoryAndExtraEntries() {
        CritDamageConfig config = CritDamageConfig.standard(25.0);

        assertEquals(100.0, config.critDmgBase(), TOLERANCE);
        assertEquals(50.0, config.critDmgBonus(), TOLERANCE);
        assertEquals(25.0, config.extraCritDmg(), TOLERANCE);
        assertEquals(175.0, DamageCalculator.calcCritDamage(true, config), TOLERANCE);
        assertEquals(125.0, DamageCalculator.calcCritDamage(false, config), TOLERANCE);
        assertEquals(1.75, DamageCalculator.calcCritFactor(true, config), TOLERANCE);
        assertEquals(1.25, DamageCalculator.calcCritFactor(false, config), TOLERANCE);
    }

    @Test
    void critDamageRejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> new CritDamageConfig(Double.NaN, 50.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new CritDamageConfig(100.0, Double.NaN, 0.0));
        assertThrows(IllegalArgumentException.class, () -> new CritDamageConfig(100.0, 50.0, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> new CritDamageConfig(Double.POSITIVE_INFINITY, 50.0, 0.0));
        assertThrows(IllegalArgumentException.class, () -> CritDamageConfig.standard(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calcCritDamage(true, null));
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calcCritFactor(true, null));
    }

    @Test
    void powerDetailsAreValueObjects() {
        BuffPowerDetail buffDetail = new BuffPowerDetail(1.0, 2.0, 3.0, 4.0, 5.0);
        DebuffPowerDetail debuffDetail = new DebuffPowerDetail(1.0, 2.0, 3.0, 4.0, 5.0);

        assertEquals(buffDetail, new BuffPowerDetail(1.0, 2.0, 3.0, 4.0, 5.0));
        assertEquals(buffDetail.hashCode(), new BuffPowerDetail(1.0, 2.0, 3.0, 4.0, 5.0).hashCode());
        assertEquals(debuffDetail, new DebuffPowerDetail(1.0, 2.0, 3.0, 4.0, 5.0));
        assertEquals(debuffDetail.hashCode(), new DebuffPowerDetail(1.0, 2.0, 3.0, 4.0, 5.0).hashCode());
        assertTrue(buffDetail.toString().contains("basePower=1.0"));
        assertTrue(debuffDetail.toString().contains("finalPower=5.0"));
    }
}
