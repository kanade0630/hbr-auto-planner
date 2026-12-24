package com.hbr.planner.core.damage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class DamageCalculatorCalculateAllTest {

    private static final double TOLERANCE = 1e-9;

    private static SkillInput section11Skill() {
        return new SkillInput(15_000.0, 10, 150.0, 550.0, 0.0, 400.0, true, 5, 1.0, 1.0, 1.0);
    }

    private static List<BuffSkillInput> section11Buffs() {
        return List.of(new BuffSkillInput("victory", 180.0, 143.0, 500.0, 0.0, 0, 1, 1.2, 2, false));
    }

    private static List<DebuffSkillInput> section11Debuffs() {
        return List.of(new DebuffSkillInput("fragile", 60.0, 42.0, 132.0, 550.0, 0.0, 0, 1, 1.0, 2));
    }

    private static DamageInput section11Input() {
        return new DamageInput(
                section11Skill(),
                section11Buffs(),
                50.0,
                new EquipmentConfig(true, true, true, 5),
                section11Debuffs(),
                0.0,
                List.of(),
                0.5,
                0.5,
                CritDamageConfig.DEFAULT,
                1.0,
                DamageInput.breakMulFromPercent(300.0),
                1.1,
                1.0,
                BattleMode.NORMAL,
                AttenuationConfig.DEFAULT,
                false,
                List.of());
    }

    @Test
    void breakMulFromPercentConvertsPercentToMultiplier() {
        assertEquals(1.0, DamageInput.breakMulFromPercent(100.0), TOLERANCE);
        assertEquals(3.0, DamageInput.breakMulFromPercent(300.0), TOLERANCE);
        assertEquals(0.5, DamageInput.breakMulFromPercent(50.0), TOLERANCE);
        assertThrows(IllegalArgumentException.class, () -> DamageInput.breakMulFromPercent(Double.NaN));
    }

    @Test
    void section11WorkedExampleMatchesDocument() {
        DamageResult result = DamageCalculator.calculateAll(section11Input());

        assertEquals(21_262.5, result.skillPower().multiplier(), TOLERANCE);
        assertEquals(30.555555555555557, result.equipAtk(), TOLERANCE);
        assertEquals(6.434003555555555, result.atkFactor(), 1e-9);
        assertEquals(2.2216, result.defFactor(), 1e-9);
        assertEquals(2.25, result.weaknessFactor(), TOLERANCE);
        assertEquals(1.5, result.critFactor(), TOLERANCE);
        assertEquals(3_384_926.22, result.preAttenuation(), 1e-4,
                "documented value is rounded to two decimals; exact value is 3384926.2200558423");
        assertEquals(3_384_926.2200558423, result.preAttenuation(), 1e-6);
        assertEquals(3_384_926.22, result.postAttenuation(), 1e-4);
        assertEquals(3_384_926.2200558423, result.postAttenuation(), 1e-6);
        assertEquals(3_384_926L, result.displayedDamage());
        assertFalse(result.attenuationApplied());
        assertTrue(result.bodyResults().isEmpty());
    }

    @Test
    void section11WithoutCritUsesBaseCritDamage() {
        DamageInput input = new DamageInput(
                new SkillInput(15_000.0, 10, 150.0, 550.0, 0.0, 400.0, false, 5, 1.0, 1.0, 1.0),
                section11Buffs(),
                50.0,
                new EquipmentConfig(true, true, true, 5),
                section11Debuffs(),
                0.0,
                List.of(),
                0.5,
                0.5,
                CritDamageConfig.DEFAULT,
                1.0,
                DamageInput.breakMulFromPercent(300.0),
                1.1,
                1.0,
                BattleMode.NORMAL,
                AttenuationConfig.DEFAULT,
                false,
                List.of());

        DamageResult result = DamageCalculator.calculateAll(input);

        assertEquals(1.0, result.critFactor(), TOLERANCE, "non-crit must drop the +50% crit damage");
        assertEquals(150.0, result.skillPower().delta0(), TOLERANCE, "non-crit must drop the +50 diff bonus");
        assertEquals(18_900.0, result.skillPower().skillPower(), TOLERANCE);
        assertEquals(2_005_882.204477536, result.preAttenuation(), 1e-6);
        assertEquals(2_005_882L, result.displayedDamage());
    }

    @Test
    void singleBodyAppliesNormalAttenuation() {
        DamageInput base = section11Input();
        DamageInput input = new DamageInput(
                base.skill(), base.buffs(), base.passiveAtk(), base.equipment(), base.debuffs(), base.passiveDef(),
                base.weaknesses(), base.weaponWeak(), base.elementWeak(), base.critDamage(), 1_000.0,
                base.breakMul(), base.odMul(), base.floatVal(), BattleMode.NORMAL, AttenuationConfig.DEFAULT, false,
                List.of());

        DamageResult result = DamageCalculator.calculateAll(input);

        assertEquals(3_384_926_220.0558424, result.preAttenuation(), 1e-3);
        assertEquals(1_811_649_059.97, result.postAttenuation(), 1e-6);
        assertEquals(1_811_649_059L, result.displayedDamage());
        assertTrue(result.attenuationApplied());
    }

    @Test
    void singleBodyAppliesExAttenuation() {
        DamageInput base = section11Input();
        DamageInput input = new DamageInput(
                base.skill(), base.buffs(), base.passiveAtk(), base.equipment(), base.debuffs(), base.passiveDef(),
                base.weaknesses(), base.weaponWeak(), base.elementWeak(), base.critDamage(), 1_000.0,
                base.breakMul(), base.odMul(), base.floatVal(), BattleMode.EX, AttenuationConfig.DEFAULT, false,
                List.of());

        DamageResult result = DamageCalculator.calculateAll(input);

        assertEquals(3_384_926_220.0558424, result.preAttenuation(), 1e-3);
        assertEquals(926_733_047.26, result.postAttenuation(), 1e-6);
        assertEquals(926_733_047L, result.displayedDamage());
        assertTrue(result.attenuationApplied());
    }

    @Test
    void floatValScalesPreAttenuation() {
        DamageInput base = section11Input();
        DamageInput input = new DamageInput(
                base.skill(), base.buffs(), base.passiveAtk(), base.equipment(), base.debuffs(), base.passiveDef(),
                base.weaknesses(), base.weaponWeak(), base.elementWeak(), base.critDamage(), base.chainMul(),
                base.breakMul(), base.odMul(), 1.05, BattleMode.NORMAL, AttenuationConfig.DEFAULT, false, List.of());

        DamageResult result = DamageCalculator.calculateAll(input);

        assertEquals(3_554_172.531058634, result.preAttenuation(), 1e-6);
        assertEquals(3_554_172L, result.displayedDamage());
    }

    @Test
    void multiBodyComputesPerBodyAttenuationAndAverages() {
        DamageInput base = section11Input();
        List<BodyInput> bodies = List.of(
                new BodyInput(section11Buffs(), section11Debuffs(), List.of()),
                new BodyInput(List.of(), List.of(), List.of()));
        DamageInput input = new DamageInput(
                base.skill(), List.of(), base.passiveAtk(), base.equipment(), List.of(), base.passiveDef(), List.of(),
                base.weaponWeak(), base.elementWeak(), base.critDamage(), base.chainMul(), base.breakMul(),
                base.odMul(), base.floatVal(), BattleMode.NORMAL, AttenuationConfig.DEFAULT, false, bodies);

        DamageResult result = DamageCalculator.calculateAll(input);

        assertEquals(2, result.bodyResults().size());
        BodyDamageResult first = result.bodyResults().get(0);
        BodyDamageResult second = result.bodyResults().get(1);
        assertEquals(6.434003555555555, first.atkFactor(), 1e-9);
        assertEquals(2.2216, first.defFactor(), 1e-9);
        assertEquals(2.25, first.weaknessFactor(), TOLERANCE);
        assertEquals(3_384_926.2200558423, first.preAttenuation(), 1e-6);
        assertEquals(3_384_926L, first.displayedDamage());
        assertEquals(1.8055555555555556, second.atkFactor(), 1e-9);
        assertEquals(1.0, second.defFactor(), TOLERANCE);
        assertEquals(2.25, second.weaknessFactor(), TOLERANCE);
        assertEquals(427_575.5859375, second.preAttenuation(), 1e-6);
        assertEquals(427_575L, second.displayedDamage());

        assertEquals(4.119779555555556, result.atkFactor(), 1e-9);
        assertEquals(1.6108, result.defFactor(), 1e-9);
        assertEquals(2.25, result.weaknessFactor(), TOLERANCE);
        assertEquals(1_906_250.9029966712, result.preAttenuation(), 1e-6);
        assertEquals(1_906_250.9029966712, result.postAttenuation(), 1e-6);
        assertEquals(1_906_250L, result.displayedDamage());
        assertFalse(result.attenuationApplied());
    }

    @Test
    void multiBodyAppliesIndependentAttenuationPerBody() {
        DamageInput base = section11Input();
        List<BodyInput> bodies = List.of(
                new BodyInput(section11Buffs(), section11Debuffs(), List.of()),
                new BodyInput(List.of(), List.of(), List.of()));
        DamageInput input = new DamageInput(
                base.skill(), List.of(), base.passiveAtk(), base.equipment(), List.of(), base.passiveDef(), List.of(),
                base.weaponWeak(), base.elementWeak(), base.critDamage(), 1_000.0, base.breakMul(), base.odMul(),
                base.floatVal(), BattleMode.NORMAL, AttenuationConfig.DEFAULT, false, bodies);

        DamageResult result = DamageCalculator.calculateAll(input);

        assertEquals(1_811_649_059.97, result.bodyResults().get(0).postAttenuation(), 1e-6);
        assertEquals(1_811_649_059L, result.bodyResults().get(0).displayedDamage());
        assertEquals(427_575_585.9375, result.bodyResults().get(1).postAttenuation(), 1e-6);
        assertEquals(427_575_585L, result.bodyResults().get(1).displayedDamage());
        assertEquals(1_906_250_902.9966712, result.preAttenuation(), 1e-3);
        assertEquals(1_119_612_322.9537501, result.postAttenuation(), 1e-3);
        assertEquals(1_119_612_322L, result.displayedDamage());
        assertTrue(result.attenuationApplied());
    }

    @Test
    void multiBodyUsesExAttenuationPerBody() {
        DamageInput base = section11Input();
        List<BodyInput> bodies = List.of(
                new BodyInput(section11Buffs(), section11Debuffs(), List.of()),
                new BodyInput(List.of(), List.of(), List.of()));
        DamageInput input = new DamageInput(
                base.skill(), List.of(), base.passiveAtk(), base.equipment(), List.of(), base.passiveDef(), List.of(),
                base.weaponWeak(), base.elementWeak(), base.critDamage(), 1_000.0, base.breakMul(), base.odMul(),
                base.floatVal(), BattleMode.EX, AttenuationConfig.DEFAULT, false, bodies);

        DamageResult result = DamageCalculator.calculateAll(input);

        assertEquals(926_733_047.26, result.bodyResults().get(0).postAttenuation(), 1e-6);
        assertEquals(926_733_047L, result.bodyResults().get(0).displayedDamage());
        assertEquals(283_816_984.89, result.bodyResults().get(1).postAttenuation(), 1e-6);
        assertEquals(283_816_984L, result.bodyResults().get(1).displayedDamage());
        assertEquals(605_275_016.075, result.postAttenuation(), 1e-3);
        assertEquals(605_275_016L, result.displayedDamage());
        assertTrue(result.attenuationApplied());
    }

    @Test
    void multiBodyWithThreeBodiesAveragesAllFactors() {
        DamageInput base = section11Input();
        List<BodyInput> bodies = List.of(
                new BodyInput(section11Buffs(), section11Debuffs(), List.of()),
                new BodyInput(List.of(), List.of(), List.of()),
                new BodyInput(
                        List.of(new BuffSkillInput("b", 200.0, 100.0, 100.0, 0.0, 0, 1, 1.0, 1, false)),
                        List.of(new DebuffSkillInput("d", 100.0, 50.0, 50.0, 100.0, 0.0, 0, 1, 1.0, 1)),
                        List.of(new DebuffSkillInput("w", 100.0, 50.0, 50.0, 100.0, 0.0, 0, 1, 1.0, 2))));
        DamageInput input = new DamageInput(
                base.skill(), List.of(), base.passiveAtk(), base.equipment(), List.of(), base.passiveDef(), List.of(),
                base.weaponWeak(), base.elementWeak(), base.critDamage(), base.chainMul(), base.breakMul(),
                base.odMul(), base.floatVal(), BattleMode.NORMAL, AttenuationConfig.DEFAULT, false, bodies);

        DamageResult result = DamageCalculator.calculateAll(input);

        assertEquals(3, result.bodyResults().size());
        assertEquals(3.8055555555555554, result.bodyResults().get(2).atkFactor(), 1e-9);
        assertEquals(1.5, result.bodyResults().get(2).defFactor(), 1e-9);
        assertEquals(3.75, result.bodyResults().get(2).weaknessFactor(), 1e-9);
        assertEquals(2_252_994.4335937505, result.bodyResults().get(2).preAttenuation(), 1e-6);
        assertEquals(4.0150382222222225, result.atkFactor(), 1e-9);
        assertEquals(1.5738666666666667, result.defFactor(), 1e-9);
        assertEquals(2.75, result.weaknessFactor(), 1e-9);
        assertEquals(2_021_832.0798623643, result.preAttenuation(), 1e-6);
        assertEquals(2_021_832L, result.displayedDamage());
    }

    @Test
    void multiBodyIgnoresTopLevelSkillLists() {
        DamageInput base = section11Input();
        List<BodyInput> bodies = List.of(new BodyInput(List.of(), List.of(), List.of()));
        DamageInput withTopLevel = new DamageInput(
                base.skill(), section11Buffs(), base.passiveAtk(), base.equipment(), section11Debuffs(),
                base.passiveDef(), List.of(), base.weaponWeak(), base.elementWeak(), base.critDamage(),
                base.chainMul(), base.breakMul(), base.odMul(), base.floatVal(), BattleMode.NORMAL,
                AttenuationConfig.DEFAULT, false, bodies);

        DamageResult result = DamageCalculator.calculateAll(withTopLevel);

        assertEquals(1, result.bodyResults().size());
        assertEquals(1.8055555555555556, result.bodyResults().get(0).atkFactor(), 1e-9);
        assertEquals(1.0, result.bodyResults().get(0).defFactor(), TOLERANCE);
        assertEquals(427_575.5859375, result.preAttenuation(), 1e-6);
    }

    @Test
    void hideWhiteBonusZeroesSingleBodyBonuses() {
        DamageInput input = new DamageInput(
                new SkillInput(1_000.0, 1, 100.0, 0.0, 200.0, 0.0, false, 0, 1.0, 1.0, 1.0),
                List.of(new BuffSkillInput("b", 100.0, 50.0, 0.0, 100.0, 0, 1, 1.0, 1, false)),
                0.0,
                new EquipmentConfig(true, true, true, 5),
                List.of(new DebuffSkillInput("d", 100.0, 50.0, 50.0, 0.0, 100.0, 0, 1, 1.0, 1)),
                0.0,
                List.of(new DebuffSkillInput("w", 100.0, 50.0, 50.0, 0.0, 100.0, 0, 1, 1.0, 1)),
                0.0,
                0.0,
                CritDamageConfig.DEFAULT,
                1.0,
                1.0,
                1.0,
                1.0,
                BattleMode.NORMAL,
                AttenuationConfig.DEFAULT,
                false,
                List.of());

        DamageResult visible = DamageCalculator.calculateAll(input);
        DamageResult hidden = DamageCalculator.calculateAll(new DamageInput(
                input.skill(), input.buffs(), input.passiveAtk(), input.equipment(), input.debuffs(),
                input.passiveDef(), input.weaknesses(), input.weaponWeak(), input.elementWeak(), input.critDamage(),
                input.chainMul(), input.breakMul(), input.odMul(), input.floatVal(), input.battleMode(),
                input.attenuationConfig(), true, input.bodies()));

        assertEquals(1_250.0, visible.skillPower().skillPower(), TOLERANCE);
        assertEquals(2.315555555555555, visible.atkFactor(), 1e-9);
        assertEquals(2.05, visible.defFactor(), 1e-9);
        assertEquals(2.05, visible.weaknessFactor(), 1e-9);
        assertEquals(12_163.902777777774, visible.preAttenuation(), 1e-6);

        assertEquals(500.0, hidden.skillPower().skillPower(), TOLERANCE);
        assertEquals(2.3055555555555554, hidden.atkFactor(), 1e-9);
        assertEquals(1.5, hidden.defFactor(), 1e-9);
        assertEquals(1.5, hidden.weaknessFactor(), 1e-9);
        assertEquals(2_593.75, hidden.preAttenuation(), 1e-9);
        assertEquals(2_593L, hidden.displayedDamage());
        assertEquals(200.0, input.skill().whiteBonus(), TOLERANCE, "input record must stay untouched");
    }

    @Test
    void hideWhiteBonusZeroesMultiBodyBonuses() {
        BodyInput body = new BodyInput(
                List.of(new BuffSkillInput("b", 100.0, 50.0, 0.0, 100.0, 0, 1, 1.0, 1, false)),
                List.of(new DebuffSkillInput("d", 100.0, 50.0, 50.0, 0.0, 100.0, 0, 1, 1.0, 1)),
                List.of(new DebuffSkillInput("w", 100.0, 50.0, 50.0, 0.0, 100.0, 0, 1, 1.0, 1)));
        DamageInput input = new DamageInput(
                new SkillInput(1_000.0, 1, 100.0, 0.0, 200.0, 0.0, false, 0, 1.0, 1.0, 1.0),
                List.of(), 0.0, new EquipmentConfig(true, true, true, 5), List.of(), 0.0, List.of(), 0.0, 0.0,
                CritDamageConfig.DEFAULT, 1.0, 1.0, 1.0, 1.0, BattleMode.NORMAL, AttenuationConfig.DEFAULT, true,
                List.of(body));

        DamageResult result = DamageCalculator.calculateAll(input);

        assertEquals(500.0, result.skillPower().skillPower(), TOLERANCE);
        assertEquals(2.3055555555555554, result.bodyResults().get(0).atkFactor(), 1e-9);
        assertEquals(1.5, result.bodyResults().get(0).defFactor(), 1e-9);
        assertEquals(1.5, result.bodyResults().get(0).weaknessFactor(), 1e-9);
        assertEquals(2_593.75, result.preAttenuation(), 1e-9);
    }

    @Test
    void bodyInputCopiesListsDefensively() {
        List<BuffSkillInput> buffs = new ArrayList<>();
        buffs.add(new BuffSkillInput("b", 100.0, 50.0, 100.0, 0.0, 0, 1, 1.0, 1, false));
        List<DebuffSkillInput> debuffs = new ArrayList<>();
        List<DebuffSkillInput> weaknesses = new ArrayList<>();

        BodyInput body = new BodyInput(buffs, debuffs, weaknesses);
        buffs.clear();
        debuffs.add(new DebuffSkillInput("d", 100.0, 50.0, 50.0, 100.0, 0.0, 0, 1, 1.0, 1));
        weaknesses.clear();

        assertEquals(1, body.buffs().size());
        assertTrue(body.debuffs().isEmpty());
        assertTrue(body.weaknesses().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> body.buffs().clear());
        assertThrows(UnsupportedOperationException.class, () -> body.debuffs().clear());
        assertThrows(UnsupportedOperationException.class, () -> body.weaknesses().clear());
    }

    @Test
    void bodyInputRejectsNullLists() {
        assertThrows(IllegalArgumentException.class, () -> new BodyInput(null, List.of(), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new BodyInput(List.of(), null, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new BodyInput(List.of(), List.of(), null));
    }

    @Test
    void damageInputCopiesListsDefensively() {
        List<BuffSkillInput> buffs = new ArrayList<>(section11Buffs());
        List<DebuffSkillInput> debuffs = new ArrayList<>(section11Debuffs());
        List<DebuffSkillInput> weaknesses = new ArrayList<>();
        List<BodyInput> bodies = new ArrayList<>();

        DamageInput input = new DamageInput(
                section11Skill(), buffs, 50.0, new EquipmentConfig(true, true, true, 5), debuffs, 0.0, weaknesses,
                0.5, 0.5, CritDamageConfig.DEFAULT, 1.0, 3.0, 1.1, 1.0, BattleMode.NORMAL,
                AttenuationConfig.DEFAULT, false, bodies);
        buffs.clear();
        debuffs.clear();
        weaknesses.clear();
        bodies.add(new BodyInput(List.of(), List.of(), List.of()));

        assertEquals(1, input.buffs().size());
        assertEquals(1, input.debuffs().size());
        assertTrue(input.weaknesses().isEmpty());
        assertTrue(input.bodies().isEmpty());
        assertThrows(UnsupportedOperationException.class, () -> input.buffs().clear());
        assertThrows(UnsupportedOperationException.class, () -> input.debuffs().clear());
        assertThrows(UnsupportedOperationException.class, () -> input.weaknesses().clear());
        assertThrows(UnsupportedOperationException.class, () -> input.bodies().clear());
    }

    @Test
    void damageInputRejectsNullComponents() {
        SkillInput skill = section11Skill();
        EquipmentConfig equipment = new EquipmentConfig(false, false, false, 0);
        CritDamageConfig crit = CritDamageConfig.DEFAULT;
        AttenuationConfig attenuation = AttenuationConfig.DEFAULT;

        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                null, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), 0.0, 0.0, crit, 1.0, 1.0, 1.0, 1.0,
                BattleMode.NORMAL, attenuation, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, null, 0.0, equipment, List.of(), 0.0, List.of(), 0.0, 0.0, crit, 1.0, 1.0, 1.0, 1.0,
                BattleMode.NORMAL, attenuation, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, null, List.of(), 0.0, List.of(), 0.0, 0.0, crit, 1.0, 1.0, 1.0, 1.0,
                BattleMode.NORMAL, attenuation, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, null, 0.0, List.of(), 0.0, 0.0, crit, 1.0, 1.0, 1.0, 1.0,
                BattleMode.NORMAL, attenuation, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, null, 0.0, 0.0, crit, 1.0, 1.0, 1.0, 1.0,
                BattleMode.NORMAL, attenuation, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), 0.0, 0.0, null, 1.0, 1.0, 1.0, 1.0,
                BattleMode.NORMAL, attenuation, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), 0.0, 0.0, crit, 1.0, 1.0, 1.0, 1.0,
                null, attenuation, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), 0.0, 0.0, crit, 1.0, 1.0, 1.0, 1.0,
                BattleMode.NORMAL, null, false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), 0.0, 0.0, crit, 1.0, 1.0, 1.0, 1.0,
                BattleMode.NORMAL, attenuation, false, null));
    }

    @Test
    void damageInputRejectsNonFiniteNumbers() {
        SkillInput skill = section11Skill();
        EquipmentConfig equipment = new EquipmentConfig(false, false, false, 0);

        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), Double.NaN, equipment, List.of(), 0.0, List.of(), 0.0, 0.0,
                CritDamageConfig.DEFAULT, 1.0, 1.0, 1.0, 1.0, BattleMode.NORMAL, AttenuationConfig.DEFAULT, false,
                List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), Double.NaN, List.of(), 0.0, 0.0,
                CritDamageConfig.DEFAULT, 1.0, 1.0, 1.0, 1.0, BattleMode.NORMAL, AttenuationConfig.DEFAULT, false,
                List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), Double.NaN, 0.0,
                CritDamageConfig.DEFAULT, 1.0, 1.0, 1.0, 1.0, BattleMode.NORMAL, AttenuationConfig.DEFAULT, false,
                List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), 0.0, Double.NaN,
                CritDamageConfig.DEFAULT, 1.0, 1.0, 1.0, 1.0, BattleMode.NORMAL, AttenuationConfig.DEFAULT, false,
                List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), 0.0, 0.0,
                CritDamageConfig.DEFAULT, Double.NaN, 1.0, 1.0, 1.0, BattleMode.NORMAL, AttenuationConfig.DEFAULT,
                false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), 0.0, 0.0,
                CritDamageConfig.DEFAULT, 1.0, Double.NaN, 1.0, 1.0, BattleMode.NORMAL, AttenuationConfig.DEFAULT,
                false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), 0.0, 0.0,
                CritDamageConfig.DEFAULT, 1.0, 1.0, Double.NaN, 1.0, BattleMode.NORMAL, AttenuationConfig.DEFAULT,
                false, List.of()));
        assertThrows(IllegalArgumentException.class, () -> new DamageInput(
                skill, List.of(), 0.0, equipment, List.of(), 0.0, List.of(), 0.0, 0.0,
                CritDamageConfig.DEFAULT, 1.0, 1.0, 1.0, Double.POSITIVE_INFINITY, BattleMode.NORMAL,
                AttenuationConfig.DEFAULT, false, List.of()));
    }

    @Test
    void calculateAllRejectsNullInput() {
        assertThrows(IllegalArgumentException.class, () -> DamageCalculator.calculateAll(null));
    }

    @Test
    void resultRecordsAreValueObjects() {
        BodyDamageResult body = new BodyDamageResult(1.0, 2.0, 3.0, 4.0, 5.0, 6L);
        DamageResult result = new DamageResult(
                DamageCalculator.calcSkillPower(section11Skill()), 10.0, 1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 7L, true,
                List.of(body));

        assertEquals(body, new BodyDamageResult(1.0, 2.0, 3.0, 4.0, 5.0, 6L));
        assertEquals(body.hashCode(), new BodyDamageResult(1.0, 2.0, 3.0, 4.0, 5.0, 6L).hashCode());
        assertEquals(1.0, body.atkFactor(), TOLERANCE);
        assertEquals(6L, body.displayedDamage());
        assertEquals(10.0, result.equipAtk(), TOLERANCE);
        assertEquals(7L, result.displayedDamage());
        assertTrue(result.attenuationApplied());
        assertEquals(1, result.bodyResults().size());
        assertThrows(UnsupportedOperationException.class, () -> result.bodyResults().clear());
    }
}
