package com.hbr.planner.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DslFunctionRegistryTest {

    private final DslFunctionRegistry registry = DslFunctionRegistry.defaultRegistry();

    @Test
    void registersExactlyFiftyNineFunctions() {
        assertEquals(59, registry.allFunctions().size());
        assertEquals(59, registry.allFunctionNames().size());
        assertEquals(59, DslFunctionRegistry.EXPECTED_FUNCTION_COUNT);
    }

    @Test
    void registersAllExpectedFunctionNames() {
        List<String> expected = List.of(
                "IsAttackNormal", "IsAttacker", "IsBlaster", "IsBreaker", "IsBroken", "IsBuffer",
                "IsCharging", "IsDead", "IsDebuffer", "IsDefender", "IsEnemyCharge", "IsFront",
                "IsHealer", "IsHighBoost", "IsHitWeak", "IsOverDrive", "IsPlayer", "IsReinforcedMode",
                "HasSkill", "IsCharacter", "IsNatureElement", "IsRole", "IsTargetWeakNatureElement",
                "IsTeam", "IsTerritory", "IsWeakElement", "IsZone",
                "BreakDownTurn", "BreakHitCount", "ConquestBikeLevel", "ConsumeSp", "DamageRate",
                "DarkMarkLevel", "DpRate", "ElementTranscendenceGauge", "EnemyChargeStep", "EnemyCount", "Ep", "FireMarkLevel", "HpIndex",
                "IceMarkLevel", "InfantilizedLevel", "LightMarkLevel", "MoraleLevel", "MotivationLevel", "OverDriveGauge",
                "Random", "RemoveDebuffCount", "Sp", "SynchroGauge", "TargetBreakDownTurn", "ThunderMarkLevel", "Token", "Turn",
                "AdditionalHitCount", "PlayedSkillCount",
                "SpecialStatusCountByType", "SpecialStatusIconCountByType",
                "CountBC");

        assertEquals(expected.size(), registry.allFunctionNames().size());
        assertTrue(registry.allFunctionNames().containsAll(expected));
    }

    @Test
    void categorizesFunctionSignatures() {
        assertSignature("IsFront", 0, List.of(), DslReturnType.BOOLEAN);
        assertSignature("IsCharacter", 1, List.of(DslParamType.IDENTIFIER), DslReturnType.BOOLEAN);
        assertSignature("Sp", 0, List.of(), DslReturnType.NUMBER);
        assertSignature("PlayedSkillCount", 1, List.of(DslParamType.IDENTIFIER), DslReturnType.NUMBER);
        assertSignature("SpecialStatusCountByType", 1, List.of(DslParamType.INT), DslReturnType.NUMBER);
        assertSignature("CountBC", 1, List.of(DslParamType.PREDICATE), DslReturnType.NUMBER);
    }

    @Test
    void detectsKnownAndUnknownFunctions() {
        assertTrue(registry.isKnown("IsFront"));
        assertFalse(registry.isKnown("Nope"));
        assertFalse(registry.isKnown(null));
        assertEquals(Optional.empty(), registry.find(null));
        assertEquals(Optional.empty(), registry.find("Nope"));
        assertTrue(registry.find("IsFront").isPresent());
    }

    @Test
    void detectsPredicateFunctions() {
        assertTrue(registry.isPredicateFunction("CountBC"));
        assertFalse(registry.isPredicateFunction("IsFront"));
        assertFalse(registry.isPredicateFunction("Nope"));
        assertFalse(registry.isPredicateFunction(null));
    }

    @Test
    void allFunctionsAndNamesAreImmutable() {
        assertThrows(UnsupportedOperationException.class, () -> registry.allFunctions().clear());
        assertThrows(UnsupportedOperationException.class, () -> registry.allFunctionNames().clear());
    }

    @Test
    void defaultRegistryIsSingleton() {
        assertTrue(DslFunctionRegistry.defaultRegistry() == DslFunctionRegistry.defaultRegistry());
    }

    @Test
    void customRegistryRejectsNullsAndDuplicates() {
        assertThrows(IllegalArgumentException.class, () -> DslFunctionRegistry.of(null));
        assertThrows(IllegalArgumentException.class, () -> DslFunctionRegistry.of(
                java.util.Arrays.asList((DslFunctionSpec) null)));
        DslFunctionSpec spec = new DslFunctionSpec("Probe", 0, 0, List.of(), DslReturnType.BOOLEAN);
        assertThrows(IllegalStateException.class, () -> DslFunctionRegistry.of(List.of(spec, spec)));

        DslFunctionRegistry custom = DslFunctionRegistry.of(List.of(spec));
        assertTrue(custom.isKnown("Probe"));
        assertFalse(custom.isKnown("IsFront"));
    }

    @Test
    void functionSpecValidatesArguments() {
        assertThrows(IllegalArgumentException.class,
                () -> new DslFunctionSpec(" ", 0, 0, List.of(), DslReturnType.BOOLEAN));
        assertThrows(IllegalArgumentException.class,
                () -> new DslFunctionSpec("Probe", -1, 0, List.of(), DslReturnType.BOOLEAN));
        assertThrows(IllegalArgumentException.class,
                () -> new DslFunctionSpec("Probe", 2, 1, List.of(), DslReturnType.BOOLEAN));
        assertThrows(IllegalArgumentException.class,
                () -> new DslFunctionSpec("Probe", 0, 0, null, DslReturnType.BOOLEAN));
        assertThrows(IllegalArgumentException.class,
                () -> new DslFunctionSpec("Probe", 0, 0, List.of(), null));
    }

    @Test
    void paramTypeMatchesScalarArguments() {
        assertTrue(DslParamType.INT.matchesScalar("146"));
        assertTrue(DslParamType.INT.matchesScalar("-3"));
        assertFalse(DslParamType.INT.matchesScalar("1.5"));
        assertFalse(DslParamType.INT.matchesScalar("Fire"));
        assertFalse(DslParamType.INT.matchesScalar(null));

        assertTrue(DslParamType.NUMBER.matchesScalar("1.5"));
        assertTrue(DslParamType.NUMBER.matchesScalar("-0.5"));
        assertFalse(DslParamType.NUMBER.matchesScalar("Fire"));
        assertFalse(DslParamType.NUMBER.matchesScalar("NaN"));
        assertFalse(DslParamType.NUMBER.matchesScalar("Infinity"));
        assertFalse(DslParamType.NUMBER.matchesScalar(null));

        assertTrue(DslParamType.IDENTIFIER.matchesScalar("31A"));
        assertTrue(DslParamType.IDENTIFIER.matchesScalar("Passive.SummersEndTerritory_AdditionalTurn01"));
        assertFalse(DslParamType.IDENTIFIER.matchesScalar("146"));
        assertFalse(DslParamType.IDENTIFIER.matchesScalar("\"Fire\""));
        assertFalse(DslParamType.IDENTIFIER.matchesScalar(null));

        assertTrue(DslParamType.STRING.matchesScalar("Fire"));
        assertFalse(DslParamType.STRING.matchesScalar(null));
        assertFalse(DslParamType.PREDICATE.matchesScalar("Fire"));
        assertFalse(DslParamType.PREDICATE.matchesScalar(null));
    }

    private void assertSignature(
            String name, int arity, List<DslParamType> paramTypes, DslReturnType returnType) {
        DslFunctionSpec spec = registry.find(name).orElseThrow();
        assertEquals(name, spec.name());
        assertEquals(arity, spec.minArgs());
        assertEquals(arity, spec.maxArgs());
        assertEquals(paramTypes, spec.paramTypes());
        assertEquals(returnType, spec.returnType());
        assertEquals(paramTypes.contains(DslParamType.PREDICATE), spec.acceptsPredicate());
    }
}
