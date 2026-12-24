package com.hbr.planner.dsl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class JpBattleConditionsCorpusTest {

    private static final String CORPUS_RESOURCE = "/jp-battle-conditions.txt";

    private final BattleDslEvaluator evaluator = new BattleDslEvaluator();

    private final DslAstInspector inspector = new DslAstInspector();

    @Test
    void parsesInspectsAndEvaluatesEveryCorpusExpression() throws IOException {
        List<String> expressions = loadExpressions();
        assertEquals(322, expressions.size());

        BattleDslState state = realisticState();
        for (String expression : expressions) {
            ConditionExpr parsed = ConditionParser.parse(expression);
            DslValidationReport report = inspector.inspect(parsed);
            assertTrue(report.isValid(), expression + " -> " + report.issues());
            assertTrue(report.unknownFunctions().isEmpty(), expression);
            assertFalse(report.hasUnknownFunction(), expression);
            evaluator.evaluate(parsed, state);
        }
    }

    @Test
    void treatsEmptyBlankAndNoneAsTrueLiteral() {
        assertEquals(new ConditionExpr.Literal(true), ConditionParser.parse(""));
        assertEquals(new ConditionExpr.Literal(true), ConditionParser.parse("   "));
        assertEquals(new ConditionExpr.Literal(true), ConditionParser.parse("None"));
    }

    @Test
    void rejectsBareCardAndCharacterExpressionsDuringInspection() {
        for (String expression : List.of("Card", "Character")) {
            DslValidationReport report = inspector.inspectSource(expression);
            assertFalse(report.isValid(), expression);
            assertTrue(report.issues().stream()
                    .anyMatch(issue -> issue.type() == DslValidationIssueType.UNSUPPORTED_EXPRESSION),
                    expression);
        }
    }

    @Test
    void rejectsJapaneseStoryCondition() {
        assertThrows(ConditionParseException.class,
                () -> ConditionParser.parse("メインストーリー 第一章をクリア"));
    }

    private static List<String> loadExpressions() throws IOException {
        try (InputStream stream = JpBattleConditionsCorpusTest.class.getResourceAsStream(CORPUS_RESOURCE)) {
            assertNotNull(stream, CORPUS_RESOURCE);
            String content = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return Arrays.stream(content.split("\\R"))
                    .filter(line -> !line.isBlank())
                    .toList();
        }
    }

    private static BattleDslState realisticState() {
        BattleUnitView player = BattleUnitView.builder()
                .characterId("CReaper")
                .teamId("31A")
                .role(BattleUnitView.ROLE_ATTACKER)
                .player(true)
                .front(true)
                .charging(true)
                .attackNormal(true)
                .consumeSp(6.0)
                .dpRate(0.4)
                .damageRate(150.0)
                .sp(45.0)
                .ep(3.0)
                .token(2.0)
                .breakDownTurn(1.0)
                .hpIndex(0.8)
                .fireMarkLevel(1.0)
                .iceMarkLevel(1.0)
                .natureElements(Set.of("Fire"))
                .weakElements(Set.of("Ice"))
                .skills(Set.of("S1", "S2"))
                .playedSkillCounts(java.util.Map.of("S1", 1))
                .additionalHitCounts(java.util.Map.of("Passive.SummersEndTerritory_AdditionalTurn01", 1))
                .specialStatusCounts(java.util.Map.of(172, 1))
                .specialStatusIconCounts(java.util.Map.of(172, 1))
                .build();
        BattleUnitView ally = player.toBuilder()
                .characterId("C2")
                .front(false)
                .role(BattleUnitView.ROLE_BUFFER)
                .build();
        BattleUnitView enemy = BattleUnitView.builder()
                .characterId("E1")
                .teamId("Enemy")
                .player(false)
                .front(true)
                .broken(true)
                .build();
        BattleUnitView deadEnemy = enemy.toBuilder()
                .characterId("E2")
                .dead(true)
                .build();

        return BattleDslState.builder()
                .subject(player)
                .allUnits(List.of(player, ally, enemy, deadEnemy))
                .turn(3.0)
                .overDriveGauge(120.0)
                .overDrive(true)
                .enemyCharge(true)
                .enemyChargeStep(1.0)
                .zone("Fire")
                .territory("Field")
                .hitWeak(true)
                .targetWeakNatureElements(Set.of("Fire", "Ice"))
                .targetBreakDownTurn(2.0)
                .breakHitCount(2.0)
                .removeDebuffCount(1.0)
                .conquestBikeLevel(80.0)
                .randomValue(0.25)
                .build();
    }
}
