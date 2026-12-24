package com.hbr.planner.core.od;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.BattleMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class OverdriveCalculatorTest {

    private static final double TOLERANCE = 1e-6;

    private static final double EXACT = 1e-12;

    @Nested
    @DisplayName("earringBonusPercent")
    class EarringBonusPercent {

        @Test
        void matchesDocumentedCurveForFullRankEarring() {
            double[] expected = {5.0, 6.111, 7.222, 8.333, 9.444, 10.556, 11.667, 12.778, 13.889, 15.0};
            for (int origHit = 1; origHit <= 10; origHit++) {
                assertEquals(expected[origHit - 1], OverdriveCalculator.earringBonusPercent(origHit, 15.0), 1e-3,
                        "origHit=" + origHit);
            }
        }

        @Test
        void interpolatesLinearlyBetweenOneAndNineHits() {
            for (int origHit = 1; origHit <= 9; origHit++) {
                double expected = (origHit - 1) / 9.0 * (15.0 - 5.0) + 5.0;
                assertEquals(expected, OverdriveCalculator.earringBonusPercent(origHit, 15.0), EXACT,
                        "origHit=" + origHit);
            }
        }

        @Test
        void coversEveryEarringOptionAndHitCount() {
            double[] earringOptions = {0.0, 10.0, 12.0, 15.0};
            int[] hitCounts = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 15};
            for (double earring : earringOptions) {
                for (int origHit : hitCounts) {
                    double expected;
                    if (origHit == 0 || earring == 0.0) {
                        expected = 0.0;
                    } else if (origHit > 9) {
                        expected = earring;
                    } else {
                        expected = (origHit - 1) / 9.0 * (earring - 5.0) + 5.0;
                    }
                    assertEquals(expected, OverdriveCalculator.earringBonusPercent(origHit, earring), EXACT,
                            "origHit=" + origHit + ", earring=" + earring);
                }
            }
        }

        @Test
        void returnsFullEarringBeyondTenHits() {
            assertEquals(12.0, OverdriveCalculator.earringBonusPercent(10, 12.0), EXACT);
            assertEquals(12.0, OverdriveCalculator.earringBonusPercent(11, 12.0), EXACT);
            assertEquals(10.0, OverdriveCalculator.earringBonusPercent(15, 10.0), EXACT);
        }

        @Test
        void returnsZeroWithoutHitsOrWithoutEarring() {
            assertEquals(0.0, OverdriveCalculator.earringBonusPercent(0, 15.0), EXACT);
            assertEquals(0.0, OverdriveCalculator.earringBonusPercent(4, 0.0), EXACT);
        }

        @Test
        void rejectsInvalidArguments() {
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveCalculator.earringBonusPercent(-1, 15.0));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveCalculator.earringBonusPercent(4, -1.0));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveCalculator.earringBonusPercent(4, Double.NaN));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveCalculator.earringBonusPercent(4, Double.POSITIVE_INFINITY));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveCalculator.earringBonusPercent(4, Double.NEGATIVE_INFINITY));
        }
    }

    @Nested
    @DisplayName("calculate")
    class SingleAction {

        @Test
        void matchesSectionSevenWorkedExample() {
            OverdriveActionResult result = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(4, 3, 20.0, 2, 15.0, 100.0, 12.0, false));

            assertEquals(8.333333333333334, result.earringBonusPercent(), TOLERANCE);
            assertEquals(1.2033333333333334, result.odRiseMultiplier(), TOLERANCE);
            assertEquals(24.07, result.fixedOdPartPercent(), TOLERANCE);
            assertEquals(3.00, result.j25(), TOLERANCE);
            assertEquals(3.00, result.singleHitOdPercent(), TOLERANCE);
            assertEquals(42.00, result.hitOdPartPercent(), TOLERANCE);
            assertEquals(66.07, result.totalOdPercent(), TOLERANCE);
            assertEquals(0.6607, result.odFraction(), TOLERANCE);
            assertEquals(26.428, result.equivalentHits(), TOLERANCE);
        }

        @Test
        void keepsFixedChargeWhenResisted() {
            OverdriveActionResult result = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(4, 3, 20.0, 2, 15.0, 100.0, 12.0, true));

            assertEquals(24.07, result.fixedOdPartPercent(), TOLERANCE);
            assertEquals(0.0, result.hitOdPartPercent(), TOLERANCE);
            assertEquals(24.07, result.totalOdPercent(), TOLERANCE);
            assertEquals(0.2407, result.odFraction(), TOLERANCE);
            assertEquals(9.628, result.equivalentHits(), TOLERANCE);
        }

        @Test
        void handlesAntiJitterBoundaryOnPerHitCharge() {
            OverdriveActionResult result = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(0, 1, 0.0, 1, 0.0, 100.0, 10.56, false));

            assertEquals(1.1056, result.odRiseMultiplier(), TOLERANCE);
            assertEquals(2.76, result.j25(), TOLERANCE);
            assertEquals(2.76, result.singleHitOdPercent(), TOLERANCE);
            assertEquals(2.76, result.hitOdPartPercent(), TOLERANCE);
        }

        @Test
        void keepsExactTwoDecimalBoundaryOfPerHitCharge() {
            OverdriveActionResult result = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(0, 1, 0.0, 1, 0.0, 100.0, 10.4, false));

            assertEquals(2.76, result.j25(), TOLERANCE);
            assertEquals(2.76, result.singleHitOdPercent(), TOLERANCE);
        }

        @Test
        void truncatesFractionalEnemyOdRate() {
            OverdriveActionResult half = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(1, 0, 0.0, 1, 0.0, 50.0, 0.0, false));
            assertEquals(2.5, half.j25(), TOLERANCE);
            assertEquals(1.25, half.singleHitOdPercent(), TOLERANCE);
            assertEquals(1.25, half.hitOdPartPercent(), TOLERANCE);

            OverdriveActionResult third = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(4, 0, 0.0, 1, 15.0, 33.33, 0.0, false));
            assertEquals(2.70, third.j25(), TOLERANCE);
            assertEquals(0.89, third.singleHitOdPercent(), TOLERANCE);
            assertEquals(3.56, third.hitOdPartPercent(), TOLERANCE);
        }

        @Test
        void appliesPerRowExtraOdRise() {
            OverdriveActionResult withoutExtra = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(4, 3, 20.0, 2, 15.0, 100.0, 12.0, false));
            OverdriveActionResult withExtra = OverdriveCalculator.calculate(
                    new OverdriveActionInput(4, 3, 20.0, 2, 15.0, 100.0, 12.0, 8.0, false));

            assertEquals(1.2033333333333334, withoutExtra.odRiseMultiplier(), TOLERANCE);
            assertEquals(1.2833333333333334, withExtra.odRiseMultiplier(), TOLERANCE);
            assertNotEquals(withoutExtra.totalOdPercent(), withExtra.totalOdPercent());
        }

        @Test
        void zeroInputProducesZeroOutput() {
            OverdriveActionResult result = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(0, 0, 0.0, 0, 0.0, 0.0, 0.0, false));

            assertEquals(0.0, result.earringBonusPercent(), EXACT);
            assertEquals(1.0, result.odRiseMultiplier(), EXACT);
            assertEquals(0.0, result.fixedOdPartPercent(), EXACT);
            assertEquals(2.5, result.j25(), EXACT);
            assertEquals(0.0, result.singleHitOdPercent(), EXACT);
            assertEquals(0.0, result.hitOdPartPercent(), EXACT);
            assertEquals(0.0, result.totalOdPercent(), EXACT);
            assertEquals(0.0, result.odFraction(), EXACT);
            assertEquals(0.0, result.equivalentHits(), EXACT);
        }

        @Test
        void rejectsNullInput() {
            assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.calculate(null));
        }
    }

    @Nested
    @DisplayName("calculateBatch")
    class Batch {

        @Test
        void sumsRowsSharingGlobalAttributes() {
            OverdriveSharedInput shared = new OverdriveSharedInput(2, 100.0, 12.0);
            List<OverdriveRowInput> rows = List.of(
                    OverdriveRowInput.withEarringToggle(4, 3, 20.0, true, 0.0, false),
                    OverdriveRowInput.withEarringToggle(1, 0, 0.0, false, 8.0, false),
                    OverdriveRowInput.withEarringToggle(4, 3, 20.0, true, 0.0, true));

            OverdriveBatchResult result = OverdriveCalculator.calculateBatch(shared, rows);

            assertEquals(3, result.rows().size());
            assertEquals(66.07, result.rows().get(0).totalOdPercent(), TOLERANCE);
            assertEquals(6.0, result.rows().get(1).totalOdPercent(), TOLERANCE);
            assertEquals(24.07, result.rows().get(2).totalOdPercent(), TOLERANCE);
            assertEquals(48.14, result.totalFixedOdPartPercent(), TOLERANCE);
            assertEquals(48.0, result.totalHitOdPartPercent(), TOLERANCE);
            assertEquals(96.14, result.totalOdPercent(), TOLERANCE);
            assertEquals(0.9614, result.totalOdFraction(), TOLERANCE);
            assertEquals(38.456, result.totalEquivalentHits(), TOLERANCE);
        }

        @Test
        void usesPanelEarringToggleValues() {
            OverdriveRowInput enabled = OverdriveRowInput.withEarringToggle(4, 0, 0.0, true, 0.0, false);
            OverdriveRowInput disabled = OverdriveRowInput.withEarringToggle(4, 0, 0.0, false, 0.0, false);

            assertEquals(15.0, enabled.earringPercent(), EXACT);
            assertEquals(0.0, disabled.earringPercent(), EXACT);
        }

        @Test
        void returnsZeroesForEmptyRowList() {
            OverdriveBatchResult result = OverdriveCalculator.calculateBatch(
                    new OverdriveSharedInput(1, 100.0, 0.0), List.of());

            assertTrue(result.rows().isEmpty());
            assertEquals(0.0, result.totalFixedOdPartPercent(), EXACT);
            assertEquals(0.0, result.totalHitOdPartPercent(), EXACT);
            assertEquals(0.0, result.totalOdPercent(), EXACT);
            assertEquals(0.0, result.totalOdFraction(), EXACT);
            assertEquals(0.0, result.totalEquivalentHits(), EXACT);
        }

        @Test
        void rejectsNullArgumentsAndRows() {
            OverdriveSharedInput shared = new OverdriveSharedInput(1, 100.0, 0.0);
            assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.calculateBatch(null, List.of()));
            assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.calculateBatch(shared, null));
            assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.calculateBatch(
                    shared, Arrays.asList((OverdriveRowInput) null)));
        }

        @Test
        void keepsRowsImmutable() {
            OverdriveBatchResult result = OverdriveCalculator.calculateBatch(
                    new OverdriveSharedInput(1, 100.0, 0.0),
                    List.of(OverdriveRowInput.withEarringToggle(1, 0, 0.0, false, 0.0, false)));

            assertThrows(UnsupportedOperationException.class,
                    () -> result.rows().add(result.rows().get(0)));
        }
    }

    @Nested
    @DisplayName("parseTurnLabel")
    class TurnLabel {

        @Test
        void returnsZeroLevelForBlankLabels() {
            assertEquals(new OdTurnLabel(0, false), OverdriveCalculator.parseTurnLabel(null, BattleMode.NORMAL));
            assertEquals(new OdTurnLabel(0, false), OverdriveCalculator.parseTurnLabel("", BattleMode.NORMAL));
            assertEquals(new OdTurnLabel(0, false), OverdriveCalculator.parseTurnLabel("   ", BattleMode.EX));
            assertEquals(new OdTurnLabel(0, false), OverdriveCalculator.parseTurnLabel("T3", BattleMode.NORMAL));
        }

        @Test
        void detectsInOdTurnMarker() {
            assertEquals(new OdTurnLabel(0, true),
                    OverdriveCalculator.parseTurnLabel("第3回合 OD内", BattleMode.NORMAL));
            assertEquals(new OdTurnLabel(2, true),
                    OverdriveCalculator.parseTurnLabel("OD2 OD内", BattleMode.NORMAL));
        }

        @Test
        void scansLevelsInDescendingPriority() {
            assertEquals(new OdTurnLabel(5, false),
                    OverdriveCalculator.parseTurnLabel("OD5 OD2", BattleMode.EX));
            assertEquals(new OdTurnLabel(4, false),
                    OverdriveCalculator.parseTurnLabel("OD4 OD1", BattleMode.EX));
            assertEquals(new OdTurnLabel(3, false),
                    OverdriveCalculator.parseTurnLabel("T2 OD3", BattleMode.NORMAL));
            assertEquals(new OdTurnLabel(1, false),
                    OverdriveCalculator.parseTurnLabel("OD1", BattleMode.NORMAL));
        }

        @Test
        void isCaseInsensitive() {
            assertEquals(new OdTurnLabel(2, false), OverdriveCalculator.parseTurnLabel("od2", BattleMode.NORMAL));
            assertEquals(new OdTurnLabel(3, false), OverdriveCalculator.parseTurnLabel("Od3", BattleMode.EX));
        }

        @Test
        void rejectsLevelsAboveTheModeLimit() {
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveCalculator.parseTurnLabel("OD5", BattleMode.NORMAL));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveCalculator.parseTurnLabel("OD4 OD2", BattleMode.NORMAL));
            assertEquals(new OdTurnLabel(5, false), OverdriveCalculator.parseTurnLabel("OD5", BattleMode.EX));
        }

        @Test
        void rejectsNullBattleMode() {
            assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.parseTurnLabel("OD1", null));
        }
    }

    @Nested
    @DisplayName("simulateTurnGauge")
    class TurnGauge {

        @Test
        void discardsOverflowBeforeDeductingActivationCost() {
            OdTurnPlanInput plan = new OdTurnPlanInput(
                    OdGaugeMode.NORMAL_PERCENT,
                    0.0,
                    List.of(
                            OdTurnInput.of(0, false, 350.0, 0.0, 0.0, 0.0),
                            OdTurnInput.of(2, false, 0.0, 0.0, 0.0, 0.0)));

            OdGaugeSimulationResult result = OverdriveCalculator.simulateTurnGauge(plan);

            assertEquals(2, result.turns().size());
            OdTurnSnapshot first = result.turns().get(0);
            assertEquals(0, first.turnIndex());
            assertEquals(0.0, first.odCost(), EXACT);
            assertEquals(350.0, first.turnGain(), EXACT);
            assertEquals(350.0, first.odAssist(), EXACT);
            assertEquals(300.0, first.odCapped(), EXACT);

            OdTurnSnapshot second = result.turns().get(1);
            assertEquals(1, second.turnIndex());
            assertEquals(2, second.activatedOdLevel());
            assertEquals(200.0, second.odCost(), EXACT);
            assertEquals(0.0, second.turnGain(), EXACT);
            assertEquals(100.0, second.odAssist(), EXACT);
            assertEquals(100.0, second.odCapped(), EXACT);

            assertEquals(100.0, result.finalOdAssist(), EXACT);
            assertEquals(100.0, result.finalOdCapped(), EXACT);
            assertSame(OdGaugeMode.NORMAL_PERCENT, result.mode());
        }

        @Test
        void suppressesDeductionAndOverflowDiscardInsideOdWindow() {
            OdTurnPlanInput plan = new OdTurnPlanInput(
                    OdGaugeMode.NORMAL_PERCENT,
                    0.0,
                    List.of(
                            OdTurnInput.of(0, false, 350.0, 0.0, 0.0, 0.0),
                            OdTurnInput.of(2, true, 10.0, 0.0, 0.0, 0.0)));

            OdGaugeSimulationResult result = OverdriveCalculator.simulateTurnGauge(plan);

            OdTurnSnapshot second = result.turns().get(1);
            assertEquals(0.0, second.odCost(), EXACT);
            assertEquals(360.0, second.odAssist(), EXACT);
            assertEquals(300.0, second.odCapped(), EXACT);
            assertEquals(360.0, result.finalOdAssist(), EXACT);
        }

        @Test
        void appliesDefaultPassiveOnlyOnFirstTurn() {
            OdTurnPlanInput plan = new OdTurnPlanInput(
                    OdGaugeMode.NORMAL_HITS,
                    50.0,
                    List.of(
                            OdTurnInput.of(0, false, 10.0, 1.0, 2.0, 3.0),
                            OdTurnInput.of(0, false, 10.0, 1.0, 2.0, 3.0)));

            OdGaugeSimulationResult result = OverdriveCalculator.simulateTurnGauge(plan);

            assertEquals(66.0, result.turns().get(0).turnGain(), EXACT);
            assertEquals(66.0, result.turns().get(0).odAssist(), EXACT);
            assertEquals(16.0, result.turns().get(1).turnGain(), EXACT);
            assertEquals(82.0, result.turns().get(1).odAssist(), EXACT);
            assertEquals(82.0, result.finalOdCapped(), EXACT);
        }

        @Test
        void sumsEveryActionGainOfATurn() {
            OdTurnPlanInput plan = new OdTurnPlanInput(
                    OdGaugeMode.NORMAL_PERCENT,
                    0.0,
                    List.of(new OdTurnInput(0, false, List.of(10.0, 20.0, 30.0), 1.0, 2.0, 3.0)));

            OdGaugeSimulationResult result = OverdriveCalculator.simulateTurnGauge(plan);

            assertEquals(66.0, result.turns().get(0).turnGain(), EXACT);
        }

        @Test
        void supportsExModeWithFiveLevels() {
            OdTurnPlanInput plan = new OdTurnPlanInput(
                    OdGaugeMode.EX_PERCENT,
                    0.0,
                    List.of(
                            OdTurnInput.of(0, false, 600.0, 0.0, 0.0, 0.0),
                            OdTurnInput.of(5, false, 0.0, 0.0, 0.0, 0.0)));

            OdGaugeSimulationResult result = OverdriveCalculator.simulateTurnGauge(plan);

            assertEquals(500.0, result.turns().get(0).odCapped(), EXACT);
            assertEquals(500.0, result.turns().get(1).odCost(), EXACT);
            assertEquals(0.0, result.turns().get(1).odAssist(), EXACT);
        }

        @Test
        void supportsHitGaugeCosts() {
            OdTurnPlanInput plan = new OdTurnPlanInput(
                    OdGaugeMode.EX_HITS,
                    0.0,
                    List.of(
                            OdTurnInput.of(0, false, 200.0, 0.0, 0.0, 0.0),
                            OdTurnInput.of(3, false, 0.0, 0.0, 0.0, 0.0)));

            OdGaugeSimulationResult result = OverdriveCalculator.simulateTurnGauge(plan);

            assertEquals(200.0, result.turns().get(0).odCapped(), EXACT);
            assertEquals(120.0, result.turns().get(1).odCost(), EXACT);
            assertEquals(80.0, result.turns().get(1).odAssist(), EXACT);
        }

        @Test
        void returnsZeroesForEmptyPlan() {
            OdGaugeSimulationResult result = OverdriveCalculator.simulateTurnGauge(
                    new OdTurnPlanInput(OdGaugeMode.NORMAL_PERCENT, 25.0, List.of()));

            assertTrue(result.turns().isEmpty());
            assertEquals(0.0, result.finalOdAssist(), EXACT);
            assertEquals(0.0, result.finalOdCapped(), EXACT);
        }

        @Test
        void rejectsLevelsAboveTheModeLimit() {
            OdTurnPlanInput plan = new OdTurnPlanInput(
                    OdGaugeMode.NORMAL_PERCENT,
                    0.0,
                    List.of(OdTurnInput.of(4, false, 0.0, 0.0, 0.0, 0.0)));

            IllegalArgumentException error =
                    assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.simulateTurnGauge(plan));
            assertTrue(error.getMessage().contains("turns[0]"));
        }

        @Test
        void rejectsNullPlan() {
            assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.simulateTurnGauge(null));
        }
    }

    @Nested
    @DisplayName("convertValue / convertMode")
    class Conversion {

        @Test
        void convertsPercentToHits() {
            assertEquals(120.0,
                    OverdriveCalculator.convertValue(300.0, OdGaugeMode.NORMAL_PERCENT, OdGaugeMode.NORMAL_HITS),
                    EXACT);
            assertEquals(200.0,
                    OverdriveCalculator.convertValue(500.0, OdGaugeMode.EX_PERCENT, OdGaugeMode.EX_HITS), EXACT);
            assertEquals(120.0,
                    OverdriveCalculator.convertValue(300.0, OdGaugeMode.NORMAL_PERCENT, OdGaugeMode.EX_HITS), EXACT);
            assertEquals(80.0,
                    OverdriveCalculator.convertValue(200.0, OdGaugeMode.EX_PERCENT, OdGaugeMode.NORMAL_HITS), EXACT);
        }

        @Test
        void convertsHitsToPercent() {
            assertEquals(300.0,
                    OverdriveCalculator.convertValue(120.0, OdGaugeMode.NORMAL_HITS, OdGaugeMode.NORMAL_PERCENT),
                    EXACT);
            assertEquals(500.0,
                    OverdriveCalculator.convertValue(200.0, OdGaugeMode.EX_HITS, OdGaugeMode.EX_PERCENT), EXACT);
            assertEquals(500.0,
                    OverdriveCalculator.convertValue(200.0, OdGaugeMode.NORMAL_HITS, OdGaugeMode.EX_PERCENT), EXACT);
        }

        @Test
        void keepsSameUnitValuesUnchanged() {
            assertEquals(300.0,
                    OverdriveCalculator.convertValue(300.0, OdGaugeMode.NORMAL_PERCENT, OdGaugeMode.EX_PERCENT),
                    EXACT);
            assertEquals(500.0,
                    OverdriveCalculator.convertValue(500.0, OdGaugeMode.EX_PERCENT, OdGaugeMode.NORMAL_PERCENT),
                    EXACT);
            assertEquals(120.0,
                    OverdriveCalculator.convertValue(120.0, OdGaugeMode.NORMAL_HITS, OdGaugeMode.EX_HITS), EXACT);
            assertEquals(200.0,
                    OverdriveCalculator.convertValue(200.0, OdGaugeMode.EX_HITS, OdGaugeMode.NORMAL_HITS), EXACT);
        }

        @Test
        void roundsToSixDecimals() {
            assertEquals(0.049383,
                    OverdriveCalculator.convertValue(0.1234567, OdGaugeMode.NORMAL_PERCENT, OdGaugeMode.NORMAL_HITS),
                    EXACT);
            assertEquals(0.049382,
                    OverdriveCalculator.convertValue(0.1234561, OdGaugeMode.NORMAL_PERCENT, OdGaugeMode.NORMAL_HITS),
                    EXACT);
            assertEquals(0.308642,
                    OverdriveCalculator.convertValue(0.1234567, OdGaugeMode.NORMAL_HITS, OdGaugeMode.NORMAL_PERCENT),
                    EXACT);
            assertEquals(0.308640,
                    OverdriveCalculator.convertValue(0.1234561, OdGaugeMode.NORMAL_HITS, OdGaugeMode.NORMAL_PERCENT),
                    EXACT);
            assertEquals(0.1234565,
                    OverdriveCalculator.convertValue(0.1234565, OdGaugeMode.NORMAL_HITS, OdGaugeMode.EX_HITS),
                    EXACT);
            assertEquals(0.0,
                    OverdriveCalculator.convertValue(0.0, OdGaugeMode.NORMAL_PERCENT, OdGaugeMode.NORMAL_HITS),
                    EXACT);
            assertEquals(-48.0,
                    OverdriveCalculator.convertValue(-120.0, OdGaugeMode.NORMAL_PERCENT, OdGaugeMode.NORMAL_HITS),
                    EXACT);
        }

        @Test
        void rejectsInvalidArguments() {
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveCalculator.convertValue(1.0, null, OdGaugeMode.NORMAL_HITS));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveCalculator.convertValue(1.0, OdGaugeMode.NORMAL_PERCENT, null));
            assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.convertValue(
                    Double.NaN, OdGaugeMode.NORMAL_PERCENT, OdGaugeMode.NORMAL_HITS));
            assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.convertValue(
                    Double.POSITIVE_INFINITY, OdGaugeMode.NORMAL_PERCENT, OdGaugeMode.NORMAL_HITS));
        }

        @Test
        void convertsEveryQuantityOfAPlan() {
            OdTurnPlanInput plan = new OdTurnPlanInput(
                    OdGaugeMode.NORMAL_PERCENT,
                    25.0,
                    List.of(new OdTurnInput(2, false, List.of(10.0, 20.0), 5.0, 6.0, 7.0)));

            OdTurnPlanInput converted = OverdriveCalculator.convertMode(plan, OdGaugeMode.NORMAL_HITS);

            assertSame(OdGaugeMode.NORMAL_HITS, converted.mode());
            assertEquals(10.0, converted.defaultPassiveOd(), EXACT);
            OdTurnInput turn = converted.turns().get(0);
            assertEquals(2, turn.activatedOdLevel());
            assertFalse(turn.inOdTurn());
            assertEquals(List.of(4.0, 8.0), turn.actionOdGains());
            assertEquals(2.0, turn.jailOd(), EXACT);
            assertEquals(2.4, turn.passiveOd(), EXACT);
            assertEquals(2.8, turn.pursuitOd(), EXACT);
        }

        @Test
        void keepsQuantitiesWhenOnlyTheBattleModeChanges() {
            OdTurnPlanInput plan = new OdTurnPlanInput(
                    OdGaugeMode.NORMAL_PERCENT,
                    25.0,
                    List.of(OdTurnInput.of(3, false, 10.0, 5.0, 6.0, 7.0)));

            OdTurnPlanInput converted = OverdriveCalculator.convertMode(plan, OdGaugeMode.EX_PERCENT);

            assertSame(OdGaugeMode.EX_PERCENT, converted.mode());
            assertEquals(25.0, converted.defaultPassiveOd(), EXACT);
            assertEquals(List.of(10.0), converted.turns().get(0).actionOdGains());
            assertEquals(5.0, converted.turns().get(0).jailOd(), EXACT);
            assertEquals(3, converted.turns().get(0).activatedOdLevel());
        }

        @Test
        void keepsActivationLevelsSoThatTheTargetModeValidatesThem() {
            OdTurnPlanInput exPlan = new OdTurnPlanInput(
                    OdGaugeMode.EX_PERCENT,
                    0.0,
                    List.of(OdTurnInput.of(5, false, 0.0, 0.0, 0.0, 0.0)));

            OdTurnPlanInput converted = OverdriveCalculator.convertMode(exPlan, OdGaugeMode.NORMAL_PERCENT);

            assertEquals(5, converted.turns().get(0).activatedOdLevel());
            assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.simulateTurnGauge(converted));
        }

        @Test
        void rejectsNullArguments() {
            OdTurnPlanInput plan = new OdTurnPlanInput(OdGaugeMode.NORMAL_PERCENT, 0.0, List.of());
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveCalculator.convertMode(null, OdGaugeMode.NORMAL_HITS));
            assertThrows(IllegalArgumentException.class, () -> OverdriveCalculator.convertMode(plan, null));
        }
    }

    @Nested
    @DisplayName("gauge modes and DTOs")
    class Records {

        @Test
        void gaugeModeExposesItsConfiguration() {
            assertSame(BattleMode.NORMAL, OdGaugeMode.NORMAL_PERCENT.battleMode());
            assertSame(OdDisplayUnit.PERCENT, OdGaugeMode.NORMAL_PERCENT.unit());
            assertEquals(300.0, OdGaugeMode.NORMAL_PERCENT.maxCap(), EXACT);
            assertEquals(3, OdGaugeMode.NORMAL_PERCENT.maxOdLevel());
            assertEquals(100.0, OdGaugeMode.NORMAL_PERCENT.costPerLevel(), EXACT);

            assertEquals(120.0, OdGaugeMode.NORMAL_HITS.maxCap(), EXACT);
            assertEquals(3, OdGaugeMode.NORMAL_HITS.maxOdLevel());
            assertEquals(40.0, OdGaugeMode.NORMAL_HITS.costPerLevel(), EXACT);

            assertEquals(500.0, OdGaugeMode.EX_PERCENT.maxCap(), EXACT);
            assertEquals(5, OdGaugeMode.EX_PERCENT.maxOdLevel());
            assertEquals(100.0, OdGaugeMode.EX_PERCENT.costPerLevel(), EXACT);

            assertEquals(200.0, OdGaugeMode.EX_HITS.maxCap(), EXACT);
            assertEquals(5, OdGaugeMode.EX_HITS.maxOdLevel());
            assertEquals(40.0, OdGaugeMode.EX_HITS.costPerLevel(), EXACT);

            assertEquals(4, OdGaugeMode.values().length);
            assertEquals(2, OdDisplayUnit.values().length);
        }

        @Test
        void gaugeModeResolvesEveryCombination() {
            assertSame(OdGaugeMode.NORMAL_PERCENT, OdGaugeMode.of(BattleMode.NORMAL, OdDisplayUnit.PERCENT));
            assertSame(OdGaugeMode.NORMAL_HITS, OdGaugeMode.of(BattleMode.NORMAL, OdDisplayUnit.HITS));
            assertSame(OdGaugeMode.EX_PERCENT, OdGaugeMode.of(BattleMode.EX, OdDisplayUnit.PERCENT));
            assertSame(OdGaugeMode.EX_HITS, OdGaugeMode.of(BattleMode.EX, OdDisplayUnit.HITS));
        }

        @Test
        void gaugeModeRejectsNullArguments() {
            assertThrows(IllegalArgumentException.class, () -> OdGaugeMode.of(null, OdDisplayUnit.PERCENT));
            assertThrows(IllegalArgumentException.class, () -> OdGaugeMode.of(BattleMode.NORMAL, null));
        }

        @Test
        void actionInputFactoryDefaultsExtraOdRise() {
            OverdriveActionInput input =
                    OverdriveActionInput.of(4, 3, 20.0, 2, 15.0, 100.0, 12.0, false);

            assertEquals(4, input.origHit());
            assertEquals(3, input.addHit());
            assertEquals(20.0, input.fixedOdPercent(), EXACT);
            assertEquals(2, input.targets());
            assertEquals(15.0, input.earringPercent(), EXACT);
            assertEquals(100.0, input.odRatePercent(), EXACT);
            assertEquals(12.0, input.odRisePercent(), EXACT);
            assertEquals(0.0, input.extraOdRisePercent(), EXACT);
            assertFalse(input.resist());
        }

        @Test
        void actionInputRejectsInvalidValues() {
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(-1, 0, 0.0, 1, 0.0, 100.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(0, -1, 0.0, 1, 0.0, 100.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(0, 0, -1.0, 1, 0.0, 100.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(0, 0, 0.0, -1, 0.0, 100.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(0, 0, 0.0, 1, -1.0, 100.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(0, 0, 0.0, 1, 0.0, -1.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(0, 0, Double.NaN, 1, 0.0, 100.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(0, 0, 0.0, 1, Double.NaN, 100.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(0, 0, 0.0, 1, 0.0, Double.NaN, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(0, 0, 0.0, 1, 0.0, 100.0, Double.NaN, false));
            assertThrows(IllegalArgumentException.class,
                    () -> OverdriveActionInput.of(0, 0, 0.0, 1, 0.0, 100.0, Double.POSITIVE_INFINITY, false));
            assertThrows(IllegalArgumentException.class,
                    () -> new OverdriveActionInput(0, 0, 0.0, 1, 0.0, 100.0, 0.0, Double.NaN, false));
        }

        @Test
        void sharedAndRowInputsRejectInvalidValues() {
            assertThrows(IllegalArgumentException.class, () -> new OverdriveSharedInput(-1, 100.0, 0.0));
            assertThrows(IllegalArgumentException.class, () -> new OverdriveSharedInput(1, -1.0, 0.0));
            assertThrows(IllegalArgumentException.class, () -> new OverdriveSharedInput(1, 100.0, Double.NaN));

            assertThrows(IllegalArgumentException.class, () -> new OverdriveRowInput(-1, 0, 0.0, 0.0, 0.0, false));
            assertThrows(IllegalArgumentException.class, () -> new OverdriveRowInput(0, -1, 0.0, 0.0, 0.0, false));
            assertThrows(IllegalArgumentException.class, () -> new OverdriveRowInput(0, 0, -1.0, 0.0, 0.0, false));
            assertThrows(IllegalArgumentException.class, () -> new OverdriveRowInput(0, 0, 0.0, -1.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> new OverdriveRowInput(0, 0, 0.0, 0.0, Double.NaN, false));
            assertThrows(IllegalArgumentException.class,
                    () -> new OverdriveRowInput(0, 0, Double.POSITIVE_INFINITY, 0.0, 0.0, false));
        }

        @Test
        void turnLabelRejectsNegativeLevel() {
            assertThrows(IllegalArgumentException.class, () -> new OdTurnLabel(-1, false));
            assertEquals(new OdTurnLabel(3, true), new OdTurnLabel(3, true));
            assertEquals(new OdTurnLabel(3, true).hashCode(), new OdTurnLabel(3, true).hashCode());
            assertTrue(new OdTurnLabel(3, true).toString().contains("odLevel=3"));
        }

        @Test
        void turnInputValidatesAndCopiesDefensively() {
            List<Double> gains = new ArrayList<>(List.of(10.0, 20.0));
            OdTurnInput input = new OdTurnInput(1, false, gains, 1.0, 2.0, 3.0);
            gains.add(30.0);

            assertEquals(List.of(10.0, 20.0), input.actionOdGains());
            assertThrows(UnsupportedOperationException.class, () -> input.actionOdGains().add(1.0));

            assertThrows(IllegalArgumentException.class,
                    () -> new OdTurnInput(-1, false, List.of(), 0.0, 0.0, 0.0));
            assertThrows(IllegalArgumentException.class,
                    () -> new OdTurnInput(0, false, null, 0.0, 0.0, 0.0));
            assertThrows(IllegalArgumentException.class,
                    () -> new OdTurnInput(0, false, Arrays.asList((Double) null), 0.0, 0.0, 0.0));
            assertThrows(IllegalArgumentException.class,
                    () -> new OdTurnInput(0, false, List.of(Double.NaN), 0.0, 0.0, 0.0));
            assertThrows(IllegalArgumentException.class,
                    () -> new OdTurnInput(0, false, List.of(), Double.NaN, 0.0, 0.0));
            assertThrows(IllegalArgumentException.class,
                    () -> new OdTurnInput(0, false, List.of(), 0.0, Double.POSITIVE_INFINITY, 0.0));
            assertThrows(IllegalArgumentException.class,
                    () -> new OdTurnInput(0, false, List.of(), 0.0, 0.0, Double.NEGATIVE_INFINITY));
        }

        @Test
        void turnInputFactoryWrapsSingleGain() {
            OdTurnInput input = OdTurnInput.of(2, true, 12.5, 1.0, 2.0, 3.0);

            assertEquals(2, input.activatedOdLevel());
            assertTrue(input.inOdTurn());
            assertEquals(List.of(12.5), input.actionOdGains());
            assertEquals(1.0, input.jailOd(), EXACT);
            assertEquals(2.0, input.passiveOd(), EXACT);
            assertEquals(3.0, input.pursuitOd(), EXACT);
        }

        @Test
        void turnInputFromLabelResolvesLevelAndMarker() {
            OdTurnInput activated = OdTurnInput.fromLabel("OD3", BattleMode.NORMAL, List.of(5.0), 0.0, 0.0, 0.0);
            assertEquals(3, activated.activatedOdLevel());
            assertFalse(activated.inOdTurn());

            OdTurnInput inside = OdTurnInput.fromLabel("OD内", BattleMode.NORMAL, List.of(5.0), 0.0, 0.0, 0.0);
            assertEquals(0, inside.activatedOdLevel());
            assertTrue(inside.inOdTurn());

            assertThrows(IllegalArgumentException.class,
                    () -> OdTurnInput.fromLabel("OD5", BattleMode.NORMAL, List.of(), 0.0, 0.0, 0.0));
        }

        @Test
        void planInputValidatesAndCopiesDefensively() {
            List<OdTurnInput> turns = new ArrayList<>();
            turns.add(OdTurnInput.of(0, false, 1.0, 0.0, 0.0, 0.0));
            OdTurnPlanInput plan = new OdTurnPlanInput(OdGaugeMode.NORMAL_PERCENT, 0.0, turns);
            turns.add(OdTurnInput.of(0, false, 2.0, 0.0, 0.0, 0.0));

            assertEquals(1, plan.turns().size());
            assertThrows(UnsupportedOperationException.class, () -> plan.turns().add(turns.get(0)));

            assertThrows(IllegalArgumentException.class, () -> new OdTurnPlanInput(null, 0.0, List.of()));
            assertThrows(IllegalArgumentException.class,
                    () -> new OdTurnPlanInput(OdGaugeMode.NORMAL_PERCENT, Double.NaN, List.of()));
            assertThrows(IllegalArgumentException.class,
                    () -> new OdTurnPlanInput(OdGaugeMode.NORMAL_PERCENT, 0.0, null));
            assertThrows(IllegalArgumentException.class, () -> new OdTurnPlanInput(
                    OdGaugeMode.NORMAL_PERCENT, 0.0, Arrays.asList((OdTurnInput) null)));
        }

        @Test
        void simulationResultValidatesAndCopiesDefensively() {
            List<OdTurnSnapshot> snapshots = new ArrayList<>();
            OdTurnSnapshot snapshot = new OdTurnSnapshot(0, 0, false, 0.0, 10.0, 10.0, 10.0);
            snapshots.add(snapshot);
            OdGaugeSimulationResult result =
                    new OdGaugeSimulationResult(OdGaugeMode.NORMAL_PERCENT, snapshots, 10.0, 10.0);
            snapshots.clear();

            assertEquals(1, result.turns().size());
            assertThrows(UnsupportedOperationException.class, () -> result.turns().add(snapshot));
            assertThrows(IllegalArgumentException.class,
                    () -> new OdGaugeSimulationResult(null, List.of(), 0.0, 0.0));
            assertThrows(IllegalArgumentException.class,
                    () -> new OdGaugeSimulationResult(OdGaugeMode.NORMAL_PERCENT, null, 0.0, 0.0));
            assertThrows(IllegalArgumentException.class, () -> new OdGaugeSimulationResult(
                    OdGaugeMode.NORMAL_PERCENT, Arrays.asList((OdTurnSnapshot) null), 0.0, 0.0));
        }

        @Test
        void batchResultRejectsNullRows() {
            assertThrows(IllegalArgumentException.class,
                    () -> new OverdriveBatchResult(null, 0.0, 0.0, 0.0, 0.0, 0.0));
            assertThrows(IllegalArgumentException.class, () -> new OverdriveBatchResult(
                    Arrays.asList((OverdriveActionResult) null), 0.0, 0.0, 0.0, 0.0, 0.0));
        }

        @Test
        void resultsExposeValueSemantics() {
            OverdriveActionResult left = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(4, 3, 20.0, 2, 15.0, 100.0, 12.0, false));
            OverdriveActionResult right = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(4, 3, 20.0, 2, 15.0, 100.0, 12.0, false));

            assertEquals(left, right);
            assertEquals(left.hashCode(), right.hashCode());
            assertTrue(left.toString().contains("totalOdPercent="));
            assertNotEquals(left, OverdriveCalculator.calculate(
                    OverdriveActionInput.of(4, 3, 20.0, 2, 15.0, 100.0, 12.0, true)));
        }
    }
}
