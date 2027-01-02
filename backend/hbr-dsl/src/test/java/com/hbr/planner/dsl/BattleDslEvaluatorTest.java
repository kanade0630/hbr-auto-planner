package com.hbr.planner.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class BattleDslEvaluatorTest {

    private final BattleDslEvaluator evaluator = new BattleDslEvaluator();

    @Test
    void evaluatesAllRoleFunctionsCaseInsensitively() {
        List<String> functions = List.of(
                "IsAttacker", "IsBlaster", "IsBreaker", "IsBuffer",
                "IsDebuffer", "IsDefender", "IsHealer");
        List<String> roles = List.of(
                BattleUnitView.ROLE_ATTACKER,
                BattleUnitView.ROLE_BLASTER,
                BattleUnitView.ROLE_BREAKER,
                BattleUnitView.ROLE_BUFFER,
                BattleUnitView.ROLE_DEBUFFER,
                BattleUnitView.ROLE_DEFENDER,
                BattleUnitView.ROLE_HEALER);

        for (int index = 0; index < functions.size(); index++) {
            String function = functions.get(index);
            BattleUnitView matching = BattleUnitView.builder()
                    .role(roles.get(index).toLowerCase())
                    .build();
            BattleUnitView different = BattleUnitView.builder()
                    .role("Other")
                    .build();

            String expression = function + "()";
            assertTrue(evaluate(expression, BattleDslState.builder().subject(matching).build()), function);
            assertFalse(evaluate(expression, BattleDslState.builder().subject(different).build()), function);
            assertFalse(evaluate(expression, BattleDslState.empty()), function);
        }
    }

    @Test
    void evaluatesOtherZeroArgumentBooleanFunctions() {
        BattleDslState trueState = richState();

        assertTrue(evaluate("IsAttackNormal()", trueState));
        assertTrue(evaluate("IsBroken()", trueState));
        assertTrue(evaluate("IsCharging()", trueState));
        assertTrue(evaluate("IsEnemyCharge()", trueState));
        assertTrue(evaluate("IsFront()", trueState));
        assertTrue(evaluate("IsHitWeak()", trueState));
        assertTrue(evaluate("IsOverDrive()", trueState));
        assertTrue(evaluate("IsPlayer()", trueState));
        assertTrue(evaluate("IsReinforcedMode()", trueState));
        assertFalse(evaluate("IsDead()", trueState));

        BattleDslState falseState = BattleDslState.empty();
        assertFalse(evaluate("IsAttackNormal()", falseState));
        assertFalse(evaluate("IsBroken()", falseState));
        assertFalse(evaluate("IsCharging()", falseState));
        assertFalse(evaluate("IsEnemyCharge()", falseState));
        assertFalse(evaluate("IsFront()", falseState));
        assertFalse(evaluate("IsHitWeak()", falseState));
        assertFalse(evaluate("IsOverDrive()", falseState));
        assertFalse(evaluate("IsPlayer()", falseState));
        assertFalse(evaluate("IsReinforcedMode()", falseState));
        assertFalse(evaluate("IsDead()", falseState));
        assertTrue(evaluate("IsDead()", BattleDslState.builder()
                .subject(BattleUnitView.builder().dead(true).build())
                .build()));
    }

    @Test
    void evaluatesIdentifierBooleanFunctions() {
        BattleDslState state = richState();

        assertTrue(evaluate("HasSkill(S1)", state));
        assertFalse(evaluate("HasSkill(S2)", state));
        assertTrue(evaluate("IsCharacter(C1)", state));
        assertFalse(evaluate("IsCharacter(C2)", state));
        assertTrue(evaluate("IsNatureElement(Fire)", state));
        assertFalse(evaluate("IsNatureElement(Water)", state));
        assertTrue(evaluate("IsRole(attacker)", state));
        assertFalse(evaluate("IsRole(Defender)", state));
        assertTrue(evaluate("IsTargetWeakNatureElement(Fire)", state));
        assertFalse(evaluate("IsTargetWeakNatureElement(Water)", state));
        assertTrue(evaluate("IsTeam(T1)", state));
        assertFalse(evaluate("IsTeam(T2)", state));
        assertTrue(evaluate("IsTerritory(Field)", state));
        assertFalse(evaluate("IsTerritory(Other)", state));
        assertTrue(evaluate("IsWeakElement(Ice)", state));
        assertFalse(evaluate("IsWeakElement(Fire)", state));
        assertTrue(evaluate("IsZone(Fire)", state));
        assertFalse(evaluate("IsZone(Water)", state));
    }

    @Test
    void evaluatesAllZeroArgumentNumericFunctions() {
        BattleDslState state = richState();

        assertNumber(2.5, "BreakDownTurn()", state);
        assertNumber(4.5, "BreakHitCount()", state);
        assertNumber(80.5, "ConquestBikeLevel()", state);
        assertNumber(5.5, "ConsumeSp()", state);
        assertNumber(123.5, "DamageRate()", state);
        assertNumber(0.5, "DpRate()", state);
        assertNumber(2.5, "EnemyChargeStep()", state);
        assertNumber(9.0, "EnemyCount()", state);
        assertNumber(9.5, "Ep()", state);
        assertNumber(1.5, "FireMarkLevel()", state);
        assertNumber(0.75, "HpIndex()", state);
        assertNumber(2.5, "IceMarkLevel()", state);
        assertNumber(3.5, "InfantilizedLevel()", state);
        assertNumber(4.5, "LightMarkLevel()", state);
        assertNumber(4.5, "MoraleLevel()", state);
        assertNumber(5.5, "MotivationLevel()", state);
        assertNumber(88.5, "OverDriveGauge()", state);
        assertNumber(0.25, "Random()", state);
        assertNumber(1.5, "RemoveDebuffCount()", state);
        assertNumber(42.5, "Sp()", state);
        assertNumber(3.5, "TargetBreakDownTurn()", state);
        assertNumber(6.5, "ThunderMarkLevel()", state);
        assertNumber(7.5, "DarkMarkLevel()", state);
        assertNumber(3.5, "Token()", state);
        assertNumber(7.5, "Turn()", state);
    }

    @Test
    void evaluatesIdentifierAndIntegerNumericFunctions() {
        BattleDslState state = richState();

        assertNumber(3.0, "AdditionalHitCount(A1)", state);
        assertNumber(0.0, "AdditionalHitCount(A2)", state);
        assertNumber(2.0, "PlayedSkillCount(S1)", state);
        assertNumber(0.0, "PlayedSkillCount(S2)", state);
        assertNumber(2.0, "SpecialStatusCountByType(146)", state);
        assertNumber(0.0, "SpecialStatusCountByType(147)", state);
        assertNumber(1.0, "SpecialStatusIconCountByType(146)", state);
        assertNumber(0.0, "SpecialStatusIconCountByType(147)", state);
    }

    @Test
    void countsUnitsWithComplexAndNestedPredicates() {
        BattleDslState state = countState();

        assertTrue(evaluate("CountBC(IsPlayer() && IsFront()) == 1", state));
        assertTrue(evaluate(
                "CountBC((IsPlayer() && IsFront()) || (IsDead() && IsBroken())) == 2",
                state));
        assertTrue(evaluate(
                "CountBC(IsPlayer() && CountBC(IsDead()) == 1) == 2",
                state));
        assertEquals(2.0, evaluator.evaluateNumber(
                ConditionParser.parse("CountBC(IsPlayer())"), state));
    }

    @Test
    void countBcHandlesEmptyUnitsAndOuterShortCircuit() {
        assertTrue(evaluate("CountBC(IsFront()) == 0", BattleDslState.empty()));

        BattleDslState state = countState();
        assertFalse(evaluate("CountBC(IsFront()) > 10 && Unknown()", state));
        assertTrue(evaluate("CountBC(IsFront()) >= 0 || Unknown()", state));
    }

    @Test
    void unitEmptyAndToBuilderPreserveValues() {
        BattleUnitView empty = BattleUnitView.empty();
        assertNullValues(empty);

        BattleUnitView unit = richUnit();
        assertUnitValues(unit);

        BattleUnitView copy = unit.toBuilder().characterId("C2").build();
        assertEquals("C2", copy.characterId());
        assertEquals("T1", copy.teamId());
        assertEquals("S1", copy.skills().iterator().next());
        assertEquals("C1", unit.characterId());
    }

    @Test
    void unitCollectionsAreDefensivelyCopiedAndUnmodifiable() {
        Set<String> elements = new LinkedHashSet<>(Set.of("Fire"));
        Set<String> weakElements = new LinkedHashSet<>(Set.of("Ice"));
        Set<String> skills = new LinkedHashSet<>(Set.of("S1"));
        Map<String, Integer> played = new LinkedHashMap<>(Map.of("S1", 2));
        Map<String, Integer> hits = new LinkedHashMap<>(Map.of("A1", 3));
        Map<Integer, Integer> statuses = new LinkedHashMap<>(Map.of(146, 2));
        Map<Integer, Integer> icons = new LinkedHashMap<>(Map.of(146, 1));

        BattleUnitView unit = BattleUnitView.builder()
                .natureElements(elements)
                .weakElements(weakElements)
                .skills(skills)
                .playedSkillCounts(played)
                .additionalHitCounts(hits)
                .specialStatusCounts(statuses)
                .specialStatusIconCounts(icons)
                .build();
        elements.add("Water");
        weakElements.add("Fire");
        skills.add("S2");
        played.put("S1", 9);
        hits.put("A1", 9);
        statuses.put(146, 9);
        icons.put(146, 9);

        assertEquals(Set.of("Fire"), unit.natureElements());
        assertEquals(Set.of("Ice"), unit.weakElements());
        assertEquals(Set.of("S1"), unit.skills());
        assertEquals(2, unit.playedSkillCount("S1"));
        assertEquals(3, unit.additionalHitCount("A1"));
        assertEquals(2, unit.specialStatusCount(146));
        assertEquals(1, unit.specialStatusIconCount(146));
        assertThrows(UnsupportedOperationException.class, () -> unit.natureElements().add("X"));
        assertThrows(UnsupportedOperationException.class, () -> unit.weakElements().add("X"));
        assertThrows(UnsupportedOperationException.class, () -> unit.skills().add("X"));
        assertThrows(UnsupportedOperationException.class, () -> unit.playedSkillCounts().put("X", 1));
        assertThrows(UnsupportedOperationException.class, () -> unit.additionalHitCounts().put("X", 1));
        assertThrows(UnsupportedOperationException.class, () -> unit.specialStatusCounts().put(1, 1));
        assertThrows(UnsupportedOperationException.class, () -> unit.specialStatusIconCounts().put(1, 1));

        BattleUnitView nullCollections = BattleUnitView.builder()
                .natureElements(null)
                .weakElements(null)
                .skills(null)
                .playedSkillCounts(null)
                .additionalHitCounts(null)
                .specialStatusCounts(null)
                .specialStatusIconCounts(null)
                .build();
        assertTrue(nullCollections.natureElements().isEmpty());
        assertTrue(nullCollections.weakElements().isEmpty());
        assertTrue(nullCollections.skills().isEmpty());
        assertTrue(nullCollections.playedSkillCounts().isEmpty());
        assertTrue(nullCollections.additionalHitCounts().isEmpty());
        assertTrue(nullCollections.specialStatusCounts().isEmpty());
        assertTrue(nullCollections.specialStatusIconCounts().isEmpty());
    }

    @Test
    void unitLookupHelpersHandleNullAndMissingValues() {
        BattleUnitView empty = BattleUnitView.empty();

        assertFalse(empty.hasRole(null));
        assertFalse(empty.hasSkill(null));
        assertFalse(empty.hasNatureElement(null));
        assertFalse(empty.hasWeakElement(null));
        assertEquals(0, empty.playedSkillCount("Missing"));
        assertEquals(0, empty.additionalHitCount("Missing"));
        assertEquals(0, empty.specialStatusCount(1));
        assertEquals(0, empty.specialStatusIconCount(1));
    }

    @Test
    void stateEmptyToBuilderAndWithSubjectAreImmutable() {
        BattleDslState empty = BattleDslState.empty();
        assertNullValues(empty);
        assertEquals(BattleDslState.NO_ZONE, empty.zone());
        assertEquals(0, empty.enemyCount());

        BattleDslState state = richState();
        assertStateValues(state);

        BattleDslState copy = state.toBuilder().turn(8.5).build();
        assertEquals(8.5, copy.turn());
        assertEquals(7.5, state.turn());
        assertEquals("C1", copy.subject().characterId());

        BattleUnitView replacement = BattleUnitView.builder().characterId("C9").build();
        BattleDslState replaced = state.withSubject(replacement);
        assertEquals("C9", replaced.subject().characterId());
        assertEquals("C1", state.subject().characterId());
        assertEquals(7.5, replaced.turn());
        assertEquals(null, replaced.withSubject(null).subject().characterId());
    }

    @Test
    void stateDerivesEnemyCountAndNormalizesZone() {
        BattleDslState state = BattleDslState.builder()
                .allUnits(List.of(
                        BattleUnitView.builder().player(true).build(),
                        BattleUnitView.builder().player(false).dead(false).build(),
                        BattleUnitView.builder().player(false).dead(true).build(),
                        BattleUnitView.builder().player(false).dead(false).build()))
                .build();
        assertEquals(2, state.enemyCount());

        BattleDslState overridden = state.toBuilder().enemyCount(0).build();
        assertEquals(0, overridden.enemyCount());
        assertEquals(2, state.enemyCount());

        assertEquals(BattleDslState.NO_ZONE, BattleDslState.builder().zone(null).build().zone());
        assertEquals(BattleDslState.NO_ZONE, BattleDslState.builder().zone("   ").build().zone());
        assertEquals("Fire", BattleDslState.builder().zone("Fire").build().zone());
    }

    @Test
    void stateCollectionsAreDefensivelyCopiedAndUnmodifiable() {
        BattleUnitView unit = BattleUnitView.empty();
        List<BattleUnitView> units = new ArrayList<>(List.of(unit));
        Set<String> targetElements = new LinkedHashSet<>(Set.of("Fire"));
        BattleDslState state = BattleDslState.builder()
                .allUnits(units)
                .targetWeakNatureElements(targetElements)
                .build();
        units.add(BattleUnitView.builder().characterId("C2").build());
        targetElements.add("Ice");

        assertEquals(1, state.allUnits().size());
        assertEquals(Set.of("Fire"), state.targetWeakNatureElements());
        assertThrows(UnsupportedOperationException.class, () -> state.allUnits().add(unit));
        assertThrows(UnsupportedOperationException.class, () -> state.targetWeakNatureElements().add("Water"));

        BattleDslState nullCollections = BattleDslState.builder()
                .subject(null)
                .allUnits(null)
                .targetWeakNatureElements(null)
                .build();
        assertNotNullSubject(nullCollections);
        assertTrue(nullCollections.allUnits().isEmpty());
        assertTrue(nullCollections.targetWeakNatureElements().isEmpty());
    }

    @Test
    void stateRejectsInvalidRandomValuesAndNegativeEnemyCount() {
        assertEquals(0.0, BattleDslState.builder().randomValue(0.0).build().randomValue());
        assertEquals(0.999, BattleDslState.builder().randomValue(0.999).build().randomValue());

        assertThrows(IllegalArgumentException.class,
                () -> BattleDslState.builder().randomValue(-0.01));
        assertThrows(IllegalArgumentException.class,
                () -> BattleDslState.builder().randomValue(1.0));
        assertThrows(IllegalArgumentException.class,
                () -> BattleDslState.builder().randomValue(Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> BattleDslState.builder().randomValue(Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class,
                () -> BattleDslState.builder().enemyCount(-1));
    }

    @Test
    void evaluatorRejectsNullInputs() {
        ConditionExpr expr = new ConditionExpr.Literal(true);
        BattleDslState state = BattleDslState.empty();

        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluate(expr, null));
        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluate((ConditionExpr) null, state));
        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluateNumber(expr, null));
        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluateNumber(null, state));
        assertThrows(IllegalArgumentException.class, () -> evaluator.evaluate("IsFront()", null));
        assertThrows(ConditionParseException.class, () -> evaluator.evaluate((String) null, state));
    }

    @Test
    void evaluatorRejectsUnknownAndMalformedFunctions() {
        BattleDslState state = countState();

        assertThrows(IllegalArgumentException.class, () -> evaluate("Unknown()", state));
        assertThrows(IllegalArgumentException.class, () -> evaluate("IsFront(1)", state));
        assertThrows(IllegalArgumentException.class, () -> evaluate("HasSkill()", state));
        assertThrows(IllegalArgumentException.class, () -> evaluate("HasSkill(A, B)", state));
        assertThrows(IllegalArgumentException.class, () -> evaluate(
                new ConditionExpr.FunctionCall("HasSkill", List.of(" ")), state));
        assertThrows(IllegalArgumentException.class, () -> evaluate(
                new ConditionExpr.FunctionCall("HasSkill", null), state));
        assertThrows(IllegalArgumentException.class, () -> evaluate("SpecialStatusCountByType(abc)", state));
        assertThrows(IllegalArgumentException.class, () -> evaluate(
                new ConditionExpr.PredicateFunctionCall(
                        "UnknownPredicate", List.of(new ConditionExpr.Literal(true))), state));
        assertThrows(IllegalArgumentException.class, () -> evaluate("Unknown(IsFront())", state));
        assertThrows(IllegalArgumentException.class, () -> evaluate("CountBC()", state));
        assertThrows(IllegalArgumentException.class, () -> evaluate("CountBC(IsFront(), IsDead())", state));
        assertThrows(IllegalArgumentException.class, () -> evaluate(
                new ConditionExpr.FunctionCall("CountBC", List.of()), state));
    }

    private boolean evaluate(String expression, BattleDslState state) {
        return evaluator.evaluate(expression, state);
    }

    private boolean evaluate(ConditionExpr expression, BattleDslState state) {
        return evaluator.evaluate(expression, state);
    }

    private void assertNumber(double expected, String expression, BattleDslState state) {
        assertEquals(expected, evaluator.evaluateNumber(ConditionParser.parse(expression), state), expression);
        assertTrue(evaluate(expression + " == " + expected, state), expression);
    }

    private static BattleUnitView richUnit() {
        return BattleUnitView.builder()
                .characterId("C1")
                .teamId("T1")
                .role(BattleUnitView.ROLE_ATTACKER)
                .player(true)
                .front(true)
                .dead(false)
                .broken(true)
                .charging(true)
                .reinforcedMode(true)
                .attackNormal(true)
                .consumeSp(5.5)
                .dpRate(0.5)
                .damageRate(123.5)
                .sp(42.5)
                .ep(9.5)
                .token(3.5)
                .breakDownTurn(2.5)
                .hpIndex(0.75)
                .fireMarkLevel(1.5)
                .iceMarkLevel(2.5)
                .lightMarkLevel(4.5)
                .thunderMarkLevel(6.5)
                .darkMarkLevel(7.5)
                .infantilizedLevel(3.5)
                .moraleLevel(4.5)
                .motivationLevel(5.5)
                .natureElements(Set.of("Fire"))
                .weakElements(Set.of("Ice"))
                .skills(Set.of("S1"))
                .playedSkillCounts(Map.of("S1", 2))
                .additionalHitCounts(Map.of("A1", 3))
                .specialStatusCounts(Map.of(146, 2))
                .specialStatusIconCounts(Map.of(146, 1))
                .build();
    }

    private static BattleDslState richState() {
        return BattleDslState.builder()
                .subject(richUnit())
                .allUnits(List.of(
                        richUnit(),
                        BattleUnitView.builder().player(true).front(false).build(),
                        BattleUnitView.builder().player(false).dead(false).broken(true).build(),
                        BattleUnitView.builder().player(false).dead(true).broken(true).build()))
                .turn(7.5)
                .overDriveGauge(88.5)
                .overDrive(true)
                .enemyCount(9)
                .enemyCharge(true)
                .enemyChargeStep(2.5)
                .zone("Fire")
                .territory("Field")
                .hitWeak(true)
                .targetWeakNatureElements(Set.of("Fire", "Ice"))
                .targetBreakDownTurn(3.5)
                .breakHitCount(4.5)
                .removeDebuffCount(1.5)
                .conquestBikeLevel(80.5)
                .randomValue(0.25)
                .build();
    }

    private static BattleDslState countState() {
        return BattleDslState.builder()
                .allUnits(List.of(
                        BattleUnitView.builder().player(true).front(true).characterId("C1").build(),
                        BattleUnitView.builder().player(true).broken(true).characterId("C2").build(),
                        BattleUnitView.builder().player(false).dead(false).build(),
                        BattleUnitView.builder().player(false).dead(true).broken(true).build()))
                .build();
    }

    private static void assertNullValues(BattleUnitView unit) {
        assertEquals(null, unit.characterId());
        assertEquals(null, unit.teamId());
        assertEquals(null, unit.role());
        assertFalse(unit.player());
        assertFalse(unit.front());
        assertFalse(unit.dead());
        assertFalse(unit.broken());
        assertFalse(unit.charging());
        assertFalse(unit.reinforcedMode());
        assertFalse(unit.attackNormal());
        assertEquals(0.0, unit.consumeSp());
        assertEquals(0.0, unit.dpRate());
        assertEquals(0.0, unit.damageRate());
        assertEquals(0.0, unit.sp());
        assertEquals(0.0, unit.ep());
        assertEquals(0.0, unit.token());
        assertEquals(0.0, unit.breakDownTurn());
        assertEquals(0.0, unit.hpIndex());
        assertEquals(0.0, unit.fireMarkLevel());
        assertEquals(0.0, unit.iceMarkLevel());
        assertEquals(0.0, unit.lightMarkLevel());
        assertEquals(0.0, unit.thunderMarkLevel());
        assertEquals(0.0, unit.darkMarkLevel());
        assertEquals(0.0, unit.infantilizedLevel());
        assertEquals(0.0, unit.moraleLevel());
        assertEquals(0.0, unit.motivationLevel());
        assertTrue(unit.natureElements().isEmpty());
        assertTrue(unit.weakElements().isEmpty());
        assertTrue(unit.skills().isEmpty());
        assertTrue(unit.playedSkillCounts().isEmpty());
        assertTrue(unit.additionalHitCounts().isEmpty());
        assertTrue(unit.specialStatusCounts().isEmpty());
        assertTrue(unit.specialStatusIconCounts().isEmpty());
    }

    private static void assertUnitValues(BattleUnitView unit) {
        assertEquals("C1", unit.characterId());
        assertEquals("T1", unit.teamId());
        assertEquals(BattleUnitView.ROLE_ATTACKER, unit.role());
        assertTrue(unit.player());
        assertTrue(unit.front());
        assertFalse(unit.dead());
        assertTrue(unit.broken());
        assertTrue(unit.charging());
        assertTrue(unit.reinforcedMode());
        assertTrue(unit.attackNormal());
        assertEquals(5.5, unit.consumeSp());
        assertEquals(0.5, unit.dpRate());
        assertEquals(123.5, unit.damageRate());
        assertEquals(42.5, unit.sp());
        assertEquals(9.5, unit.ep());
        assertEquals(3.5, unit.token());
        assertEquals(2.5, unit.breakDownTurn());
        assertEquals(0.75, unit.hpIndex());
        assertEquals(1.5, unit.fireMarkLevel());
        assertEquals(2.5, unit.iceMarkLevel());
        assertEquals(4.5, unit.lightMarkLevel());
        assertEquals(6.5, unit.thunderMarkLevel());
        assertEquals(7.5, unit.darkMarkLevel());
        assertEquals(3.5, unit.infantilizedLevel());
        assertEquals(4.5, unit.moraleLevel());
        assertEquals(5.5, unit.motivationLevel());
        assertEquals(Set.of("Fire"), unit.natureElements());
        assertEquals(Set.of("Ice"), unit.weakElements());
        assertEquals(Set.of("S1"), unit.skills());
        assertEquals(Map.of("S1", 2), unit.playedSkillCounts());
        assertEquals(Map.of("A1", 3), unit.additionalHitCounts());
        assertEquals(Map.of(146, 2), unit.specialStatusCounts());
        assertEquals(Map.of(146, 1), unit.specialStatusIconCounts());
    }

    private static void assertNullValues(BattleDslState state) {
        assertEquals(null, state.subject().characterId());
        assertTrue(state.allUnits().isEmpty());
        assertEquals(0.0, state.turn());
        assertEquals(0.0, state.overDriveGauge());
        assertFalse(state.overDrive());
        assertFalse(state.enemyCharge());
        assertEquals(0.0, state.enemyChargeStep());
        assertEquals(null, state.territory());
        assertFalse(state.hitWeak());
        assertTrue(state.targetWeakNatureElements().isEmpty());
        assertEquals(0.0, state.targetBreakDownTurn());
        assertEquals(0.0, state.breakHitCount());
        assertEquals(0.0, state.removeDebuffCount());
        assertEquals(0.0, state.conquestBikeLevel());
        assertEquals(0.0, state.randomValue());
    }

    private static void assertStateValues(BattleDslState state) {
        assertEquals("C1", state.subject().characterId());
        assertEquals(4, state.allUnits().size());
        assertEquals(7.5, state.turn());
        assertEquals(88.5, state.overDriveGauge());
        assertTrue(state.overDrive());
        assertEquals(9, state.enemyCount());
        assertTrue(state.enemyCharge());
        assertEquals(2.5, state.enemyChargeStep());
        assertEquals("Fire", state.zone());
        assertEquals("Field", state.territory());
        assertTrue(state.hitWeak());
        assertEquals(Set.of("Fire", "Ice"), state.targetWeakNatureElements());
        assertEquals(3.5, state.targetBreakDownTurn());
        assertEquals(4.5, state.breakHitCount());
        assertEquals(1.5, state.removeDebuffCount());
        assertEquals(80.5, state.conquestBikeLevel());
        assertEquals(0.25, state.randomValue());
    }

    @Test
    void evaluatesSynchroElementTranscendenceAndHighBoostPredicates() {
        BattleDslState off = BattleDslState.builder().build();
        assertFalse(evaluate("IsHighBoost()", off));
        assertFalse(evaluate("SynchroGauge() >= 1000", off));
        assertFalse(evaluate("ElementTranscendenceGauge() >= 100", off));

        BattleDslState on = BattleDslState.builder()
                .highBoost(true)
                .synchroGauge(1000.0)
                .elementTranscendenceGauge(100.0)
                .build();
        assertTrue(evaluate("IsHighBoost()", on));
        assertTrue(evaluate("SynchroGauge() >= 1000", on));
        assertTrue(evaluate("ElementTranscendenceGauge() >= 100", on));
        assertTrue(on.withSubject(BattleUnitView.empty()).highBoost());
        assertEquals(1000.0, on.toBuilder().build().synchroGauge(), 1e-9);
        assertEquals(100.0, on.toBuilder().build().elementTranscendenceGauge(), 1e-9);
    }

    private static void assertNotNullSubject(BattleDslState state) {
        assertEquals(null, state.subject().characterId());
    }
}
