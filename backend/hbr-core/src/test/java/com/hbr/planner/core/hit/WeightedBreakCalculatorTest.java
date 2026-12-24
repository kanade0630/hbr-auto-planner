package com.hbr.planner.core.hit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class WeightedBreakCalculatorTest {

    private static final double TOLERANCE = 1e-6;

    private static final double EXACT = 1e-12;

    private static WeightedBreakInput sectionFiveInput() {
        return new WeightedBreakInput(25.0, 3.0, 1.0, 4.0, 2, 1, 0, 0, 0, 0.0, false, true,
                new double[] {0.4, 0.6});
    }

    @Nested
    @DisplayName("earring curve")
    class EarringCurve {

        @Test
        void followsDocumentedCurve() {
            double[] expected = {0.05, 0.0611111111, 0.0722222222, 0.0833333333, 0.0944444444, 0.1055555556,
                    0.1166666667, 0.1277777778, 0.1388888889, 0.15};
            for (int origHits = 1; origHits <= 10; origHits++) {
                assertEquals(expected[origHits - 1], WeightedBreakCalculator.earringBonus(origHits, true), TOLERANCE,
                        "origHits=" + origHits);
            }
            assertEquals(0.15, WeightedBreakCalculator.earringBonus(15, true), EXACT);
        }

        @Test
        void isZeroWhenDisabledOrWithoutBodyHits() {
            for (int origHits = -3; origHits <= 15; origHits++) {
                assertEquals(0.0, WeightedBreakCalculator.earringBonus(origHits, false), EXACT,
                        "origHits=" + origHits);
            }
            assertEquals(0.0, WeightedBreakCalculator.earringBonus(0, true), EXACT);
            assertEquals(0.0, WeightedBreakCalculator.earringBonus(-2, true), EXACT);
        }

        @Test
        void roundedVariantKeepsThreeDecimals() {
            double[] expected = {0.05, 0.061, 0.072, 0.083, 0.094, 0.106, 0.117, 0.128, 0.139, 0.15};
            for (int origHits = 1; origHits <= 10; origHits++) {
                assertEquals(expected[origHits - 1],
                        WeightedBreakCalculator.earringBonusRounded(origHits, true), EXACT, "origHits=" + origHits);
            }
            assertEquals(0.0, WeightedBreakCalculator.earringBonusRounded(5, false), EXACT);
            assertEquals(0.0, WeightedBreakCalculator.earringBonusRounded(0, true), EXACT);
        }

        @Test
        void roundedVariantDivergesFromUnroundedBetweenTwoAndNineHits() {
            for (int origHits = 2; origHits <= 9; origHits++) {
                assertNotEquals(WeightedBreakCalculator.earringBonus(origHits, true),
                        WeightedBreakCalculator.earringBonusRounded(origHits, true), "origHits=" + origHits);
            }
            assertEquals(WeightedBreakCalculator.earringBonus(1, true),
                    WeightedBreakCalculator.earringBonusRounded(1, true), EXACT);
            assertEquals(WeightedBreakCalculator.earringBonus(10, true),
                    WeightedBreakCalculator.earringBonusRounded(10, true), EXACT);
        }
    }

    @Nested
    @DisplayName("calculate")
    class Calculate {

        @Test
        void matchesSectionFiveWorkedExample() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(sectionFiveInput());

            assertEquals(0.0, result.earringBonus(), TOLERANCE);
            assertEquals(0.0, result.earringBonusRounded(), TOLERANCE);
            assertEquals(1.1, result.drMultiplierSummary(), TOLERANCE);
            assertEquals(1.1, result.drMultiplierPerHit(), TOLERANCE);
            assertEquals(0.5, result.totalChainMult(), TOLERANCE);
            assertEquals(6.6000, result.theoreticalDrInc(), TOLERANCE);
            assertEquals(1.65, result.theoreticalBreakInc(), TOLERANCE);
            assertEquals(2.65, result.actualFinalDr(), TOLERANCE);
            assertEquals(2.38, result.weightedBreak(), TOLERANCE);
            assertEquals(1.5866666667, result.averageDr(), TOLERANCE);
        }

        @Test
        void producesSectionFivePerHitDetails() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(sectionFiveInput());
            List<BreakHitDetail> details = result.hitDetails();

            assertEquals(3, details.size());

            BreakHitDetail first = details.get(0);
            assertEquals(1, first.hitIndex());
            assertSame(BreakHitType.BODY, first.hitType());
            assertEquals(0.400, first.multiplier(), TOLERANCE);
            assertEquals(0.5500, first.drInc(), TOLERANCE);
            assertEquals(0.4000, first.weightedDamage(), TOLERANCE);
            assertEquals(1.0000, first.cumDrBefore(), TOLERANCE);
            assertEquals(1.5500, first.cumDrAfter(), TOLERANCE);

            BreakHitDetail second = details.get(1);
            assertEquals(2, second.hitIndex());
            assertSame(BreakHitType.BODY, second.hitType());
            assertEquals(0.600, second.multiplier(), TOLERANCE);
            assertEquals(0.5500, second.drInc(), TOLERANCE);
            assertEquals(0.9300, second.weightedDamage(), TOLERANCE);
            assertEquals(1.5500, second.cumDrBefore(), TOLERANCE);
            assertEquals(2.1000, second.cumDrAfter(), TOLERANCE);

            BreakHitDetail third = details.get(2);
            assertEquals(3, third.hitIndex());
            assertSame(BreakHitType.SUPER_CHAIN, third.hitType());
            assertEquals(0.500, third.multiplier(), TOLERANCE);
            assertEquals(0.5500, third.drInc(), TOLERANCE);
            assertEquals(1.0500, third.weightedDamage(), TOLERANCE);
            assertEquals(2.1000, third.cumDrBefore(), TOLERANCE);
            assertEquals(2.6500, third.cumDrAfter(), TOLERANCE);
        }

        @Test
        void convenienceAccessorReturnsWeightedBreak() {
            assertEquals(2.38, WeightedBreakCalculator.calculateWeightedBreak(sectionFiveInput()), TOLERANCE);
        }

        @Test
        void returnsEmptyResultWithoutBodyHits() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(
                    new WeightedBreakInput(25.0, 3.0, 1.25, 4.0, 0, 3, 2, 1, 4, 0.2, true, true, null));

            assertEquals(0.0, result.earringBonus(), EXACT);
            assertEquals(0.0, result.earringBonusRounded(), EXACT);
            assertEquals(0.0, result.drMultiplierSummary(), EXACT);
            assertEquals(0.0, result.drMultiplierPerHit(), EXACT);
            assertEquals(0.0, result.totalChainMult(), EXACT);
            assertTrue(result.hitDetails().isEmpty());
            assertEquals(0.0, result.theoreticalDrInc(), EXACT);
            assertEquals(0.0, result.theoreticalBreakInc(), EXACT);
            assertEquals(1.25, result.actualFinalDr(), EXACT);
            assertEquals(0.0, result.weightedBreak(), EXACT);
            assertEquals(0.0, result.averageDr(), EXACT);
        }

        @Test
        void returnsEmptyResultForNegativeBodyHits() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(
                    new WeightedBreakInput(25.0, null, 0.5, 4.0, -2, 0, 0, 0, 0, 0.0, false, false, null));

            assertTrue(result.hitDetails().isEmpty());
            assertEquals(0.5, result.actualFinalDr(), EXACT);
        }

        @Test
        void resolvesEveryChainTierInStrictOrder() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 1, 1, 1, 1, 0.0, false, false, new double[] {0.5, 0.5}));

            assertEquals(1.0, result.drMultiplierPerHit(), TOLERANCE);
            assertEquals(0.93, result.totalChainMult(), TOLERANCE);
            assertEquals(6, result.hitDetails().size());

            List<BreakHitType> types = result.hitDetails().stream().map(BreakHitDetail::hitType).toList();
            assertEquals(List.of(BreakHitType.BODY, BreakHitType.BODY, BreakHitType.SUPER_CHAIN,
                    BreakHitType.BIG_CHAIN, BreakHitType.MID_CHAIN, BreakHitType.SMALL_CHAIN), types);

            for (int index = 0; index < types.size(); index++) {
                assertEquals(index + 1, result.hitDetails().get(index).hitIndex());
            }
            assertEquals(0.5, result.hitDetails().get(2).multiplier(), TOLERANCE);
            assertEquals(0.25, result.hitDetails().get(3).multiplier(), TOLERANCE);
            assertEquals(0.12, result.hitDetails().get(4).multiplier(), TOLERANCE);
            assertEquals(0.06, result.hitDetails().get(5).multiplier(), TOLERANCE);

            assertEquals(4.0 * 0.5 * 0.25, result.hitDetails().get(2).drInc(), TOLERANCE);
            assertEquals(4.0 * 0.25 * 0.25, result.hitDetails().get(3).drInc(), TOLERANCE);
            assertEquals(4.0 * 0.12 * 0.25, result.hitDetails().get(4).drInc(), TOLERANCE);
            assertEquals(4.0 * 0.06 * 0.25, result.hitDetails().get(5).drInc(), TOLERANCE);
        }

        @Test
        void fallsBackToDefaultShareWhenDistributionIsMissingOrShort() {
            WeightedBreakResult nullDists = WeightedBreakCalculator.calculate(new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 3, 0, 0, 0, 0, 0.0, false, false, null));
            assertEquals(3, nullDists.hitDetails().size());
            for (BreakHitDetail detail : nullDists.hitDetails()) {
                assertEquals(0.05, detail.multiplier(), EXACT);
            }

            WeightedBreakResult shortDists = WeightedBreakCalculator.calculate(new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 3, 0, 0, 0, 0, 0.0, false, false, new double[] {0.4}));
            assertEquals(0.4, shortDists.hitDetails().get(0).multiplier(), EXACT);
            assertEquals(0.05, shortDists.hitDetails().get(1).multiplier(), EXACT);
            assertEquals(0.05, shortDists.hitDetails().get(2).multiplier(), EXACT);
        }

        @Test
        void ignoresSurplusDistributionEntries() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 1, 0, 0, 0, 0, 0.0, false, false, new double[] {0.4, 0.6}));

            assertEquals(1, result.hitDetails().size());
            assertEquals(0.4, result.hitDetails().get(0).multiplier(), EXACT);
        }

        @Test
        void clampsCumulativeBreakRateAtMaxDr() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(new WeightedBreakInput(
                    25.0, 1.6, 1.0, 4.0, 2, 1, 0, 0, 0, 0.0, false, true, new double[] {0.4, 0.6}));

            assertEquals(1.5500, result.hitDetails().get(0).cumDrAfter(), TOLERANCE);
            assertEquals(1.6000, result.hitDetails().get(1).cumDrAfter(), TOLERANCE);
            assertEquals(1.6000, result.hitDetails().get(2).cumDrAfter(), TOLERANCE);
            assertEquals(1.6000, result.actualFinalDr(), TOLERANCE);
            assertEquals(0.4 + 1.55 * 0.6 + 1.6 * 0.5, result.weightedBreak(), TOLERANCE);
        }

        @Test
        void keepsGrowingWithoutCap() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 1, 0, 0, 0, 0.0, false, true, new double[] {0.4, 0.6}));

            assertEquals(2.6500, result.hitDetails().get(2).cumDrAfter(), TOLERANCE);
            assertEquals(2.6500, result.actualFinalDr(), TOLERANCE);
        }

        @Test
        void summaryUsesUnroundedEarringWhileDetailsUseRoundedEarring() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, true, false, new double[] {0.5, 0.5}));

            double unrounded = 0.05 + 1 * (0.10 / 9.0);
            assertEquals(unrounded, result.earringBonus(), TOLERANCE);
            assertEquals(0.061, result.earringBonusRounded(), TOLERANCE);
            assertEquals(1.0 + unrounded, result.drMultiplierSummary(), TOLERANCE);
            assertEquals(1.061, result.drMultiplierPerHit(), TOLERANCE);

            assertEquals(4.0 * (1.0 + unrounded), result.theoreticalDrInc(), TOLERANCE);
            assertEquals(4.0 * (1.0 + unrounded) * 0.25, result.theoreticalBreakInc(), TOLERANCE);
            assertEquals(1.0 + 4.0 * (1.0 + unrounded) * 0.25, result.actualFinalDr(), TOLERANCE);

            double expectedPerHitDrInc = 2.0 * 0.25 * 1.061;
            assertEquals(expectedPerHitDrInc, result.hitDetails().get(0).drInc(), TOLERANCE);
            assertNotEquals(result.actualFinalDr(), result.hitDetails().get(1).cumDrAfter());
        }

        @Test
        void appliesNecklaceAndOtherDrBonuses() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 1, 0, 0, 0, 0, 0.2, false, true, new double[] {1.0}));

            assertEquals(1.3, result.drMultiplierSummary(), TOLERANCE);
            assertEquals(1.3, result.drMultiplierPerHit(), TOLERANCE);
            assertEquals(4.0 * 1.3, result.theoreticalDrInc(), TOLERANCE);
        }

        @Test
        void handlesZeroSkillDr() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(new WeightedBreakInput(
                    25.0, null, 1.0, 0.0, 2, 1, 0, 0, 0, 0.0, false, false, new double[] {0.4, 0.6}));

            assertEquals(0.0, result.theoreticalDrInc(), EXACT);
            assertEquals(0.0, result.theoreticalBreakInc(), EXACT);
            assertEquals(1.0, result.actualFinalDr(), EXACT);
            assertEquals(1.5, result.weightedBreak(), TOLERANCE);
            assertEquals(1.0, result.averageDr(), TOLERANCE);
        }

        @Test
        void rejectsNullInput() {
            assertThrows(IllegalArgumentException.class, () -> WeightedBreakCalculator.calculate(null));
            assertThrows(IllegalArgumentException.class,
                    () -> WeightedBreakCalculator.calculateWeightedBreak(null));
        }
    }

    @Nested
    @DisplayName("DTOs")
    class Dtos {

        @Test
        void breakHitTypeExposesChainInformation() {
            assertFalse(BreakHitType.BODY.isChain());
            assertTrue(Double.isNaN(BreakHitType.BODY.chainMultiplier()));
            assertTrue(BreakHitType.SUPER_CHAIN.isChain());
            assertEquals(0.50, BreakHitType.SUPER_CHAIN.chainMultiplier(), EXACT);
            assertEquals(0.25, BreakHitType.BIG_CHAIN.chainMultiplier(), EXACT);
            assertEquals(0.12, BreakHitType.MID_CHAIN.chainMultiplier(), EXACT);
            assertEquals(0.06, BreakHitType.SMALL_CHAIN.chainMultiplier(), EXACT);
            assertEquals(5, BreakHitType.values().length);
            assertEquals(2, HitTarget.values().length);
        }

        @Test
        void inputCopiesDistributionDefensively() {
            double[] dists = {0.4, 0.6};
            WeightedBreakInput input = new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, true, dists);
            dists[0] = 0.9;

            assertEquals(0.4, input.dists()[0], EXACT);
            input.dists()[0] = 0.1;
            assertEquals(0.4, input.dists()[0], EXACT);
            assertNotSame(input.dists(), input.dists());
            assertNull(new WeightedBreakInput(25.0, null, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, false, null).dists());
        }

        @Test
        void inputImplementsValueSemanticsOverDistribution() {
            WeightedBreakInput left = new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 0, 0, 0, 0.0, false, true, new double[] {0.4, 0.6});
            WeightedBreakInput right = new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 0, 0, 0, 0.0, false, true, new double[] {0.4, 0.6});
            WeightedBreakInput other = new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 0, 0, 0, 0.0, false, true, new double[] {0.5, 0.5});
            WeightedBreakInput withoutMax = new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 1, 0, 0, 0, 0.0, false, true, new double[] {0.4, 0.6});

            assertEquals(left, left);
            assertEquals(left, right);
            assertEquals(left.hashCode(), right.hashCode());
            assertNotEquals(left, other);
            assertNotEquals(left, withoutMax);
            assertNotEquals(left, "not an input");
            assertTrue(left.toString().contains("dists=[0.4, 0.6]"));
            assertTrue(left.toString().contains("maxDr=3.0"));
            assertEquals(left.hashCode(), left.hashCode());
        }

        @Test
        void inputRejectsInvalidValues() {
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    -1.0, null, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    Double.NaN, null, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, null, -1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, null, 1.0, -4.0, 2, 0, 0, 0, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, -1, 0, 0, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 0, -1, 0, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 0, 0, -1, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 0, 0, 0, -1, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 0, 0, 0, 0, Double.NaN, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, Double.NaN, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, 0.0, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, -1.0, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, Double.POSITIVE_INFINITY, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, false, null));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, false, new double[] {0.4, -0.6}));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 0, 0, 0, 0, 0.0, false, false, new double[] {Double.NaN}));
        }

        @Test
        void resultCopiesDetailsDefensively() {
            WeightedBreakResult result = WeightedBreakCalculator.calculate(sectionFiveInput());

            assertThrows(UnsupportedOperationException.class,
                    () -> result.hitDetails().add(result.hitDetails().get(0)));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakResult(
                    0.0, 0.0, 0.0, 0.0, 0.0, null, 0.0, 0.0, 0.0, 0.0, 0.0));
            assertThrows(IllegalArgumentException.class, () -> new WeightedBreakResult(
                    0.0, 0.0, 0.0, 0.0, 0.0, Arrays.asList((BreakHitDetail) null), 0.0, 0.0, 0.0, 0.0, 0.0));
        }

        @Test
        void equalsComparesEveryField() {
            double[] dists = {0.4, 0.6};
            WeightedBreakInput base =
                    new WeightedBreakInput(25.0, 3.0, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, true, true, dists);

            assertEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    26.0, 3.0, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.5, 4.0, 2, 1, 2, 3, 4, 0.2, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.5, 2, 1, 2, 3, 4, 0.2, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 3, 1, 2, 3, 4, 0.2, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 2, 2, 3, 4, 0.2, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 3, 3, 4, 0.2, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 2, 4, 4, 0.2, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 2, 3, 5, 0.2, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 2, 3, 4, 0.3, true, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, false, true, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, true, false, new double[] {0.4, 0.6}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, true, true, new double[] {0.5, 0.5}));
            assertNotEquals(base, new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, true, true, null));

            WeightedBreakInput withoutMax = new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, true, true, null);
            assertEquals(withoutMax, new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, true, true, null));
            assertEquals(withoutMax.hashCode(), new WeightedBreakInput(
                    25.0, null, 1.0, 4.0, 2, 1, 2, 3, 4, 0.2, true, true, null).hashCode());
        }

        @Test
        void detailExposesValueSemantics() {
            BreakHitDetail detail = new BreakHitDetail(1, BreakHitType.BODY, 0.4, 0.55, 0.4, 1.0, 1.55);
            BreakHitDetail same = new BreakHitDetail(1, BreakHitType.BODY, 0.4, 0.55, 0.4, 1.0, 1.55);

            assertEquals(detail, same);
            assertEquals(detail.hashCode(), same.hashCode());
            assertTrue(detail.toString().contains("hitIndex=1"));
            assertNotEquals(detail, new BreakHitDetail(2, BreakHitType.BODY, 0.4, 0.55, 0.4, 1.0, 1.55));
        }
    }
}
