package com.hbr.planner.core.hit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.od.OverdriveActionInput;
import com.hbr.planner.core.od.OverdriveActionResult;
import com.hbr.planner.core.od.OverdriveCalculator;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleUnaryOperator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class AttackHitResolverTest {

    private static final double TOLERANCE = 1e-6;

    private static final double EXACT = 1e-12;

    private static AttackHitResolveInput plain(
            double[] powerRatios,
            double dpBaseDamage,
            double hpBaseDamage,
            double initialDp,
            double initialHp,
            double initialBreakRate,
            Double maxBreakRate,
            double enemyDrPercent,
            double skillDr) {
        return new AttackHitResolveInput(
                powerRatios, 0, 0, 0, 0, dpBaseDamage, hpBaseDamage, initialDp, initialHp,
                initialBreakRate, maxBreakRate, enemyDrPercent, skillDr, false, false, 0.0, null, null);
    }

    /** 与 {@link #plain} 参数一致，但显式指定 {@code forceOneDamagePerHit}。 */
    private static AttackHitResolveInput plainWithForce(
            double[] powerRatios,
            double dpBaseDamage,
            double hpBaseDamage,
            double initialDp,
            double initialHp,
            double initialBreakRate,
            Double maxBreakRate,
            double enemyDrPercent,
            double skillDr,
            boolean forceOneDamagePerHit) {
        return new AttackHitResolveInput(
                powerRatios, 0, 0, 0, 0, dpBaseDamage, hpBaseDamage, initialDp, initialHp,
                initialBreakRate, maxBreakRate, enemyDrPercent, skillDr, false, false, 0.0, null, null,
                forceOneDamagePerHit);
    }

    @Nested
    @DisplayName("pure DP attack")
    class PureDpAttack {

        @Test
        void keepsEveryHitOnTheDpPool() {
            AttackHitResolveResult result = AttackHitResolver.resolve(
                    plain(new double[] {0.5, 0.5}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0));

            assertEquals(2, result.hits().size());
            for (ResolvedHit hit : result.hits()) {
                assertSame(HitTarget.DP, hit.target());
                assertSame(BreakHitType.BODY, hit.hitType());
                assertFalse(hit.triggeredBreak());
                assertEquals(50.0, hit.rawDamage(), TOLERANCE);
                assertEquals(50.0, hit.dpDamage(), TOLERANCE);
                assertEquals(0.0, hit.hpDamage(), TOLERANCE);
                assertEquals(1.0, hit.breakRateBefore(), TOLERANCE);
                assertEquals(1.0, hit.breakRateAfter(), TOLERANCE);
            }
            assertEquals(1, result.hits().get(0).hitIndex());
            assertEquals(2, result.hits().get(1).hitIndex());

            assertEquals(100.0, result.totalDpDamage(), TOLERANCE);
            assertEquals(0.0, result.totalHpDamage(), TOLERANCE);
            assertEquals(100.0, result.totalPreAttenuationDamage(), TOLERANCE);
            assertEquals(100.0, result.totalPostAttenuationDamage(), TOLERANCE);
            assertEquals(900.0, result.remainingDp(), TOLERANCE);
            assertEquals(5000.0, result.remainingHp(), TOLERANCE);
            assertFalse(result.dpBroken());
            assertEquals(-1, result.breakHitIndex());
            assertEquals(1.0, result.finalBreakRate(), TOLERANCE);
        }

        @Test
        void computesDefaultOdProduction() {
            AttackHitResolveResult result = AttackHitResolver.resolve(
                    plain(new double[] {0.5, 0.5}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0));

            OverdriveActionResult expected = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(2, 0, 0.0, 1, 0.0, 100.0, 0.0, false));
            assertEquals(expected, result.odResult());
            assertEquals(2.5, result.odResult().j25(), TOLERANCE);
            assertEquals(5.0, result.odResult().totalOdPercent(), TOLERANCE);
            assertEquals(2.0, result.odResult().equivalentHits(), TOLERANCE);
        }
    }

    @Nested
    @DisplayName("mid-skill DP break")
    class MidSkillBreak {

        private AttackHitResolveInput breakingInput() {
            return new AttackHitResolveInput(
                    new double[] {0.5, 0.5}, 1, 0, 0, 0, 100.0, 1000.0, 60.0, 10000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, null, null);
        }

        @Test
        void switchesToHpRightAfterTheBreakingHit() {
            AttackHitResolveResult result = AttackHitResolver.resolve(breakingInput());

            assertEquals(3, result.hits().size());
            assertTrue(result.dpBroken());
            assertEquals(2, result.breakHitIndex());
            assertEquals(0.0, result.remainingDp(), TOLERANCE);
            assertEquals(9250.0, result.remainingHp(), TOLERANCE);
            assertEquals(2.0, result.finalBreakRate(), TOLERANCE);

            assertEquals(100.0, result.totalDpDamage(), TOLERANCE);
            assertEquals(750.0, result.totalHpDamage(), TOLERANCE);
            assertEquals(850.0, result.totalPreAttenuationDamage(), TOLERANCE);
            assertEquals(850.0, result.totalPostAttenuationDamage(), TOLERANCE);
        }

        @Test
        void breakingHitNeitherSpillsNorTouchesBreakRate() {
            AttackHitResolveResult result = AttackHitResolver.resolve(breakingInput());
            ResolvedHit breakingHit = result.hits().get(1);

            assertSame(HitTarget.DP, breakingHit.target());
            assertTrue(breakingHit.triggeredBreak());
            assertEquals(50.0, breakingHit.rawDamage(), TOLERANCE);
            assertEquals(50.0, breakingHit.dpDamage(), TOLERANCE);
            assertEquals(0.0, breakingHit.hpDamage(), TOLERANCE);
            assertEquals(1.0, breakingHit.breakRateBefore(), TOLERANCE);
            assertEquals(1.5, breakingHit.breakRateAfter(), TOLERANCE);
        }

        @Test
        void followingHitsUsePreIncrementBreakRateAndRaiseIt() {
            AttackHitResolveResult result = AttackHitResolver.resolve(breakingInput());
            ResolvedHit hpHit = result.hits().get(2);

            assertSame(HitTarget.HP, hpHit.target());
            assertSame(BreakHitType.SUPER_CHAIN, hpHit.hitType());
            assertFalse(hpHit.triggeredBreak());
            assertEquals(0.5, hpHit.ratio(), TOLERANCE);
            assertEquals(1.5, hpHit.breakRateBefore(), TOLERANCE);
            assertEquals(2.0, hpHit.breakRateAfter(), TOLERANCE);
            assertEquals(750.0, hpHit.rawDamage(), TOLERANCE);
            assertEquals(0.0, hpHit.dpDamage(), TOLERANCE);
            assertEquals(750.0, hpHit.hpDamage(), TOLERANCE);
        }

        @Test
        void clampsBreakRateAtMaxBreakRate() {
            AttackHitResolveResult result = AttackHitResolver.resolve(new AttackHitResolveInput(
                    new double[] {1.0}, 0, 0, 0, 0, 100.0, 1000.0, 0.0, 10000.0,
                    2.9, 3.0, 25.0, 4.0, false, false, 0.0, null, null));

            assertEquals(1, result.hits().size());
            ResolvedHit hit = result.hits().get(0);
            assertEquals(2.9, hit.breakRateBefore(), TOLERANCE);
            assertEquals(3.0, hit.breakRateAfter(), TOLERANCE);
            assertEquals(2900.0, hit.rawDamage(), TOLERANCE);
            assertEquals(3.0, result.finalBreakRate(), TOLERANCE);
        }

        @Test
        void resolvesAllChainTiersInStrictOrder() {
            AttackHitResolveResult result = AttackHitResolver.resolve(new AttackHitResolveInput(
                    new double[] {0.25, 0.25}, 1, 1, 1, 1, 100.0, 1000.0, 0.0, 100000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, null, null));

            List<BreakHitType> types = result.hits().stream().map(ResolvedHit::hitType).toList();
            assertEquals(List.of(BreakHitType.BODY, BreakHitType.BODY, BreakHitType.SUPER_CHAIN,
                    BreakHitType.BIG_CHAIN, BreakHitType.MID_CHAIN, BreakHitType.SMALL_CHAIN), types);
            for (int index = 0; index < types.size(); index++) {
                assertEquals(index + 1, result.hits().get(index).hitIndex());
            }
            assertEquals(0.5, result.hits().get(2).ratio(), TOLERANCE);
            assertEquals(0.25, result.hits().get(3).ratio(), TOLERANCE);
            assertEquals(0.12, result.hits().get(4).ratio(), TOLERANCE);
            assertEquals(0.06, result.hits().get(5).ratio(), TOLERANCE);
        }
    }

    @Nested
    @DisplayName("already broken enemy")
    class AlreadyBroken {

        private AttackHitResolveInput brokenInput() {
            return new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 0, 0, 0, 500.0, 1000.0, 0.0, 1_000_000.0,
                    1.0, 3.0, 25.0, 4.0, false, true, 0.0, null, null);
        }

        @Test
        void startsOnTheHpPoolImmediately() {
            AttackHitResolveResult result = AttackHitResolver.resolve(brokenInput());

            assertEquals(3, result.hits().size());
            for (ResolvedHit hit : result.hits()) {
                assertSame(HitTarget.HP, hit.target());
                assertFalse(hit.triggeredBreak());
                assertEquals(0.0, hit.dpDamage(), TOLERANCE);
                assertEquals(hit.rawDamage(), hit.hpDamage(), TOLERANCE);
            }
            assertFalse(result.dpBroken());
            assertEquals(-1, result.breakHitIndex());
            assertEquals(0.0, result.remainingDp(), TOLERANCE);
            assertEquals(0.0, result.totalDpDamage(), TOLERANCE);
        }

        @Test
        void matchesTheWeightedBreakSimulation() {
            AttackHitResolveResult result = AttackHitResolver.resolve(brokenInput());
            double weightedBreak = WeightedBreakCalculator.calculateWeightedBreak(new WeightedBreakInput(
                    25.0, 3.0, 1.0, 4.0, 2, 1, 0, 0, 0, 0.0, false, true, new double[] {0.4, 0.6}));

            assertEquals(2.38, weightedBreak, TOLERANCE);
            assertEquals(1000.0 * weightedBreak, result.totalHpDamage(), TOLERANCE);
            assertEquals(2380.0, result.totalHpDamage(), TOLERANCE);
            assertEquals(1_000_000.0 - 2380.0, result.remainingHp(), TOLERANCE);
            assertEquals(2.65, result.finalBreakRate(), TOLERANCE);
        }

        @Test
        void keepsPerHitBreakRateTrail() {
            AttackHitResolveResult result = AttackHitResolver.resolve(brokenInput());

            assertEquals(1.00, result.hits().get(0).breakRateBefore(), TOLERANCE);
            assertEquals(1.55, result.hits().get(0).breakRateAfter(), TOLERANCE);
            assertEquals(400.0, result.hits().get(0).rawDamage(), TOLERANCE);

            assertEquals(1.55, result.hits().get(1).breakRateBefore(), TOLERANCE);
            assertEquals(2.10, result.hits().get(1).breakRateAfter(), TOLERANCE);
            assertEquals(930.0, result.hits().get(1).rawDamage(), TOLERANCE);

            assertEquals(2.10, result.hits().get(2).breakRateBefore(), TOLERANCE);
            assertEquals(2.65, result.hits().get(2).breakRateAfter(), TOLERANCE);
            assertEquals(1050.0, result.hits().get(2).rawDamage(), TOLERANCE);
        }
    }

    @Nested
    @DisplayName("attenuation")
    class Attenuation {

        @Test
        void defaultsToIdentity() {
            AttackHitResolveResult result = AttackHitResolver.resolve(
                    plain(new double[] {0.5, 0.5}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0));

            assertEquals(result.totalPreAttenuationDamage(), result.totalPostAttenuationDamage(), EXACT);
        }

        @Test
        void appliesTheSuppliedFunction() {
            DoubleUnaryOperator half = value -> value * 0.5;
            AttackHitResolveResult result = AttackHitResolver.resolve(new AttackHitResolveInput(
                    new double[] {0.5, 0.5}, 0, 0, 0, 0, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, null, half));

            assertEquals(100.0, result.totalPreAttenuationDamage(), TOLERANCE);
            assertEquals(50.0, result.totalPostAttenuationDamage(), TOLERANCE);
        }
    }

    @Nested
    @DisplayName("OverDrive production")
    class OdProduction {

        @Test
        void usesBodyHitCountAndChainHitCount() {
            AttackOdParams odParams = new AttackOdParams(20.0, 2, 15.0, 100.0, 12.0, 0.0, false);
            AttackHitResolveResult result = AttackHitResolver.resolve(new AttackHitResolveInput(
                    new double[] {0.25, 0.25, 0.25, 0.25}, 2, 1, 0, 0, 100.0, 200.0, 100000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, odParams, null));

            OverdriveActionResult expected = OverdriveCalculator.calculate(
                    OverdriveActionInput.of(4, 3, 20.0, 2, 15.0, 100.0, 12.0, false));
            assertEquals(expected, result.odResult());
            assertEquals(66.07, result.odResult().totalOdPercent(), TOLERANCE);
            assertEquals(26.428, result.odResult().equivalentHits(), TOLERANCE);
        }

        @Test
        void keepsFixedChargeWhenResisted() {
            AttackOdParams odParams = new AttackOdParams(20.0, 2, 15.0, 100.0, 12.0, 0.0, true);
            AttackHitResolveResult result = AttackHitResolver.resolve(new AttackHitResolveInput(
                    new double[] {0.25, 0.25, 0.25, 0.25}, 2, 1, 0, 0, 100.0, 200.0, 100000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, odParams, null));

            assertEquals(24.07, result.odResult().fixedOdPartPercent(), TOLERANCE);
            assertEquals(0.0, result.odResult().hitOdPartPercent(), TOLERANCE);
            assertEquals(9.628, result.odResult().equivalentHits(), TOLERANCE);
        }

        @Test
        void appliesPerActionExtraOdRise() {
            AttackOdParams odParams = new AttackOdParams(0.0, 1, 0.0, 100.0, 0.0, 20.0, false);
            AttackHitResolveResult result = AttackHitResolver.resolve(new AttackHitResolveInput(
                    new double[] {1.0}, 0, 0, 0, 0, 100.0, 200.0, 100000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, odParams, null));

            assertEquals(1.2, result.odResult().odRiseMultiplier(), TOLERANCE);
            assertEquals(3.0, result.odResult().j25(), TOLERANCE);
            assertEquals(3.0, result.odResult().totalOdPercent(), TOLERANCE);
        }

        @Test
        void handlesZeroHitFixedOdSkill() {
            AttackOdParams odParams = new AttackOdParams(30.0, 1, 0.0, 100.0, 0.0, 0.0, false);
            AttackHitResolveResult result = AttackHitResolver.resolve(new AttackHitResolveInput(
                    new double[0], 0, 0, 0, 0, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, odParams, null));

            assertTrue(result.hits().isEmpty());
            assertEquals(30.0, result.odResult().fixedOdPartPercent(), TOLERANCE);
            assertEquals(0.0, result.odResult().hitOdPartPercent(), TOLERANCE);
            assertEquals(30.0, result.odResult().totalOdPercent(), TOLERANCE);
            assertEquals(0.0, result.totalDpDamage(), EXACT);
            assertEquals(0.0, result.totalHpDamage(), EXACT);
            assertEquals(0.0, result.totalPreAttenuationDamage(), EXACT);
            assertEquals(0.0, result.totalPostAttenuationDamage(), EXACT);
            assertEquals(1000.0, result.remainingDp(), EXACT);
            assertEquals(5000.0, result.remainingHp(), EXACT);
            assertFalse(result.dpBroken());
            assertEquals(-1, result.breakHitIndex());
            assertEquals(1.0, result.finalBreakRate(), EXACT);
            assertEquals(0, result.effectiveHitWeights().length);
        }
    }

    @Nested
    @DisplayName("effective hit weights")
    class EffectiveHitWeights {

        @Test
        void normalisesRawDamageToOne() {
            AttackHitResolveResult result = AttackHitResolver.resolve(new AttackHitResolveInput(
                    new double[] {0.5, 0.5}, 1, 0, 0, 0, 100.0, 1000.0, 60.0, 10000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, null, null));

            double[] weights = result.effectiveHitWeights();
            assertEquals(3, weights.length);
            double sum = 0.0;
            for (int index = 0; index < weights.length; index++) {
                assertEquals(result.hits().get(index).rawDamage() / result.totalPreAttenuationDamage(),
                        weights[index], TOLERANCE);
                sum += weights[index];
            }
            assertEquals(1.0, sum, TOLERANCE);
            assertEquals(1.0 / 17.0, weights[0], TOLERANCE);
            assertEquals(1.0 / 17.0, weights[1], TOLERANCE);
            assertEquals(15.0 / 17.0, weights[2], TOLERANCE);
        }

        @Test
        void returnsZeroesWithoutNaNWhenNothingIsDealt() {
            AttackHitResolveResult result = AttackHitResolver.resolve(
                    plain(new double[] {0.0, 0.0}, 0.0, 0.0, 100.0, 5000.0, 1.0, null, 25.0, 4.0));

            assertEquals(0.0, result.totalPreAttenuationDamage(), EXACT);
            double[] weights = result.effectiveHitWeights();
            assertEquals(2, weights.length);
            for (double weight : weights) {
                assertEquals(0.0, weight, EXACT);
                assertFalse(Double.isNaN(weight));
            }
        }

        @Test
        void isCopiedDefensively() {
            AttackHitResolveResult result = AttackHitResolver.resolve(
                    plain(new double[] {0.5, 0.5}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0));

            double[] weights = result.effectiveHitWeights();
            weights[0] = 42.0;
            assertEquals(0.5, result.effectiveHitWeights()[0], TOLERANCE);
            assertNotSame(result.effectiveHitWeights(), result.effectiveHitWeights());
        }
    }

    @Nested
    @DisplayName("force one damage per hit")
    class ForceOneDamagePerHit {

        @Test
        void clampsDpHitsAtOrAboveTwoAndKeepsLowerOnes() {
            AttackHitResolveResult result = AttackHitResolver.resolve(plainWithForce(
                    new double[] {0.15, 0.199, 0.2, 1.0}, 10.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0,
                    true));

            assertEquals(4, result.hits().size());
            assertEquals(1.5, result.hits().get(0).rawDamage(), TOLERANCE);
            assertEquals(1.99, result.hits().get(1).rawDamage(), TOLERANCE);
            assertEquals(1.0, result.hits().get(2).rawDamage(), TOLERANCE);
            assertEquals(1.0, result.hits().get(3).rawDamage(), TOLERANCE);
            for (ResolvedHit hit : result.hits()) {
                assertSame(HitTarget.DP, hit.target());
                assertEquals(hit.rawDamage(), hit.dpDamage(), TOLERANCE);
                assertEquals(0.0, hit.hpDamage(), TOLERANCE);
                assertFalse(hit.triggeredBreak());
            }

            assertEquals(5.49, result.totalDpDamage(), TOLERANCE);
            assertEquals(0.0, result.totalHpDamage(), TOLERANCE);
            assertEquals(994.51, result.remainingDp(), TOLERANCE);
            assertFalse(result.dpBroken());

            double[] weights = result.effectiveHitWeights();
            assertEquals(4, weights.length);
            double sum = 0.0;
            for (int index = 0; index < weights.length; index++) {
                assertEquals(result.hits().get(index).rawDamage() / result.totalPreAttenuationDamage(),
                        weights[index], TOLERANCE);
                sum += weights[index];
            }
            assertEquals(1.0, sum, TOLERANCE);
        }

        @Test
        void dpBreakUsesTheClampedDamage() {
            AttackHitResolveResult forced = AttackHitResolver.resolve(plainWithForce(
                    new double[] {1.0, 1.0}, 100.0, 1000.0, 2.0, 10000.0, 1.0, null, 25.0, 4.0, true));

            assertEquals(2, forced.hits().size());
            assertEquals(1.0, forced.hits().get(0).rawDamage(), TOLERANCE);
            assertFalse(forced.hits().get(0).triggeredBreak());
            assertEquals(1.0, forced.hits().get(1).rawDamage(), TOLERANCE);
            assertTrue(forced.hits().get(1).triggeredBreak());
            assertTrue(forced.dpBroken());
            assertEquals(2, forced.breakHitIndex());
            assertEquals(0.0, forced.remainingDp(), TOLERANCE);
            assertEquals(2.0, forced.totalDpDamage(), TOLERANCE);

            AttackHitResolveResult unforced = AttackHitResolver.resolve(
                    plain(new double[] {1.0, 1.0}, 100.0, 1000.0, 2.0, 10000.0, 1.0, null, 25.0, 4.0));
            assertEquals(1, unforced.breakHitIndex());
        }

        @Test
        void clampsHpHitsButKeepsBreakRateProgression() {
            AttackHitResolveResult forced = AttackHitResolver.resolve(plainWithForce(
                    new double[] {1.0, 1.0}, 100.0, 1.5, 0.0, 100.0, 1.0, null, 25.0, 8.0, true));
            AttackHitResolveResult unforced = AttackHitResolver.resolve(
                    plain(new double[] {1.0, 1.0}, 100.0, 1.5, 0.0, 100.0, 1.0, null, 25.0, 8.0));

            assertEquals(2, forced.hits().size());
            assertEquals(1.5, forced.hits().get(0).rawDamage(), TOLERANCE);
            assertEquals(1.0, forced.hits().get(1).rawDamage(), TOLERANCE);
            assertEquals(1.5, unforced.hits().get(0).rawDamage(), TOLERANCE);
            assertEquals(3.0, unforced.hits().get(1).rawDamage(), TOLERANCE);
            for (ResolvedHit hit : forced.hits()) {
                assertSame(HitTarget.HP, hit.target());
                assertEquals(hit.rawDamage(), hit.hpDamage(), TOLERANCE);
                assertEquals(0.0, hit.dpDamage(), TOLERANCE);
            }

            assertEquals(2.5, forced.totalHpDamage(), TOLERANCE);
            assertEquals(97.5, forced.remainingHp(), TOLERANCE);
            assertEquals(4.5, unforced.totalHpDamage(), TOLERANCE);
            assertEquals(95.5, unforced.remainingHp(), TOLERANCE);

            assertEquals(1.0, forced.hits().get(0).breakRateBefore(), TOLERANCE);
            assertEquals(2.0, forced.hits().get(0).breakRateAfter(), TOLERANCE);
            assertEquals(2.0, forced.hits().get(1).breakRateBefore(), TOLERANCE);
            assertEquals(3.0, forced.hits().get(1).breakRateAfter(), TOLERANCE);
            assertEquals(3.0, forced.finalBreakRate(), TOLERANCE);
            assertEquals(unforced.finalBreakRate(), forced.finalBreakRate(), TOLERANCE);
            for (int index = 0; index < forced.hits().size(); index++) {
                assertEquals(unforced.hits().get(index).breakRateBefore(),
                        forced.hits().get(index).breakRateBefore(), TOLERANCE);
                assertEquals(unforced.hits().get(index).breakRateAfter(),
                        forced.hits().get(index).breakRateAfter(), TOLERANCE);
            }
        }

        @Test
        void keepsHitCountAndOdProductionUntouched() {
            AttackOdParams odParams = new AttackOdParams(20.0, 2, 15.0, 100.0, 12.0, 0.0, false);
            AttackHitResolveResult unforced = AttackHitResolver.resolve(new AttackHitResolveInput(
                    new double[] {0.5, 0.5}, 1, 1, 1, 1, 100.0, 1000.0, 0.0, 100000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, odParams, null, false));
            AttackHitResolveResult forced = AttackHitResolver.resolve(new AttackHitResolveInput(
                    new double[] {0.5, 0.5}, 1, 1, 1, 1, 100.0, 1000.0, 0.0, 100000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, odParams, null, true));

            assertEquals(6, unforced.hits().size());
            assertEquals(unforced.hits().size(), forced.hits().size());
            assertEquals(unforced.odResult(), forced.odResult());
        }

        @Test
        void legacyConstructorDefaultsToFalse() {
            AttackHitResolveInput legacy = new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null);
            AttackHitResolveInput explicitFalse = new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null, false);
            AttackHitResolveInput explicitTrue = new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null, true);

            assertFalse(legacy.forceOneDamagePerHit());
            assertFalse(explicitFalse.forceOneDamagePerHit());
            assertTrue(explicitTrue.forceOneDamagePerHit());

            assertEquals(legacy, explicitFalse);
            assertEquals(legacy.hashCode(), explicitFalse.hashCode());
            assertNotEquals(legacy, explicitTrue);
            assertNotEquals(explicitTrue, explicitFalse);

            assertTrue(legacy.toString().contains("forceOneDamagePerHit=false"));
            assertTrue(explicitTrue.toString().contains("forceOneDamagePerHit=true"));
        }
    }

    @Nested
    @DisplayName("validation and DTOs")
    class Validation {

        @Test
        void rejectsNullInput() {
            assertThrows(IllegalArgumentException.class, () -> AttackHitResolver.resolve(null));
        }

        @Test
        void rejectsChainHitsWithoutBodyHits() {
            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveInput(
                    new double[0], 1, 0, 0, 0, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, null, null));
            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveInput(
                    new double[0], 0, 0, 1, 0, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, null, null));
        }

        @Test
        void rejectsInvalidHitDefinitions() {
            assertThrows(IllegalArgumentException.class, () -> plain(
                    null, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {-0.5}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {Double.NaN}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveInput(
                    new double[] {1.0}, -1, 0, 0, 0, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, null, null));
            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveInput(
                    new double[] {1.0}, 0, -1, 0, 0, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, null, null));
            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveInput(
                    new double[] {1.0}, 0, 0, -1, 0, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, null, null));
            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveInput(
                    new double[] {1.0}, 0, 0, 0, -1, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, null, null));
        }

        @Test
        void rejectsInvalidDamageAndBreakValues() {
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, -1.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, -1.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, 200.0, -1.0, 5000.0, 1.0, null, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, 200.0, 1000.0, -1.0, 1.0, null, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, 200.0, 1000.0, 5000.0, -1.0, null, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, -25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, -4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, 200.0, 1000.0, 5000.0, Double.NaN, null, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, Double.NaN, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, 200.0, 1000.0, 5000.0, 1.0, 0.0, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, 200.0, 1000.0, 5000.0, 1.0, -1.0, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> plain(
                    new double[] {1.0}, 100.0, 200.0, 1000.0, 5000.0, 1.0, Double.NaN, 25.0, 4.0));
            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveInput(
                    new double[] {1.0}, 0, 0, 0, 0, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, false, false, Double.NaN, null, null));
        }

        @Test
        void defaultsOdParamsAndAttenuation() {
            AttackHitResolveInput input = plain(
                    new double[] {1.0}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0);

            assertEquals(AttackOdParams.DEFAULT, input.odParams());
            assertEquals(0.0, input.odParams().fixedOdPercent(), EXACT);
            assertEquals(1, input.odParams().targets());
            assertEquals(0.0, input.odParams().earringPercent(), EXACT);
            assertEquals(100.0, input.odParams().odRatePercent(), EXACT);
            assertEquals(0.0, input.odParams().odRisePercent(), EXACT);
            assertEquals(0.0, input.odParams().extraOdRisePercent(), EXACT);
            assertFalse(input.odParams().resist());
            assertEquals(1.0, input.attenuationFn().applyAsDouble(1.0), EXACT);
        }

        @Test
        void odParamsRejectInvalidValues() {
            assertThrows(IllegalArgumentException.class,
                    () -> new AttackOdParams(-1.0, 1, 0.0, 100.0, 0.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttackOdParams(0.0, -1, 0.0, 100.0, 0.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttackOdParams(0.0, 1, -1.0, 100.0, 0.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttackOdParams(0.0, 1, 0.0, -1.0, 0.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttackOdParams(Double.NaN, 1, 0.0, 100.0, 0.0, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttackOdParams(0.0, 1, 0.0, 100.0, Double.NaN, 0.0, false));
            assertThrows(IllegalArgumentException.class,
                    () -> new AttackOdParams(0.0, 1, 0.0, 100.0, 0.0, Double.POSITIVE_INFINITY, false));
        }

        @Test
        void inputCopiesPowerRatiosDefensively() {
            double[] ratios = {0.4, 0.6};
            AttackHitResolveInput input = plain(ratios, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0);
            ratios[0] = 0.9;

            assertEquals(0.4, input.powerRatios()[0], EXACT);
            input.powerRatios()[0] = 0.1;
            assertEquals(0.4, input.powerRatios()[0], EXACT);
            assertNotSame(input.powerRatios(), input.powerRatios());
        }

        @Test
        void inputImplementsValueSemantics() {
            AttackHitResolveInput left = plain(
                    new double[] {0.4, 0.6}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0);
            AttackHitResolveInput right = plain(
                    new double[] {0.4, 0.6}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0);
            AttackHitResolveInput other = plain(
                    new double[] {0.5, 0.5}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0);

            assertEquals(left, left);
            assertEquals(left, right);
            assertEquals(left.hashCode(), right.hashCode());
            assertNotEquals(left, other);
            assertNotEquals(left, "not an input");
            assertTrue(left.toString().contains("powerRatios=[0.4, 0.6]"));
            assertTrue(left.toString().contains("odParams="));
            assertTrue(left.toString().contains("attenuationFn="));
        }

        @Test
        void resultValidatesAndImplementsValueSemantics() {
            AttackHitResolveInput input = plain(
                    new double[] {0.4, 0.6}, 100.0, 200.0, 1000.0, 5000.0, 1.0, null, 25.0, 4.0);
            AttackHitResolveResult left = AttackHitResolver.resolve(input);
            AttackHitResolveResult right = AttackHitResolver.resolve(input);

            assertEquals(left, left);
            assertEquals(left, right);
            assertEquals(left.hashCode(), right.hashCode());
            assertNotEquals(left, "not a result");
            assertTrue(left.toString().contains("effectiveHitWeights=["));
            assertThrows(UnsupportedOperationException.class, () -> left.hits().add(left.hits().get(0)));

            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveResult(
                    null, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, -1, 0.0, left.odResult(), new double[0]));
            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveResult(
                    Arrays.asList((ResolvedHit) null), 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, -1, 0.0,
                    left.odResult(), new double[0]));
            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveResult(
                    List.of(), 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, -1, 0.0, null, new double[0]));
            assertThrows(IllegalArgumentException.class, () -> new AttackHitResolveResult(
                    List.of(), 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, false, -1, 0.0, left.odResult(), null));
        }

        @Test
        void inputEqualsComparesEveryField() {
            AttackHitResolveInput base = new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null);

            assertEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertEquals(base.hashCode(), new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null).hashCode());
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.5, 0.5}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 2, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 3, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 4, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 5, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 150.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 250.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1500.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 6000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.5, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 30.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 5.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, false, true, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, false, 0.2, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.3, AttackOdParams.DEFAULT, null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2,
                    new AttackOdParams(10.0, 1, 0.0, 100.0, 0.0, 0.0, false), null));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, value -> value * 2.0));
            assertNotEquals(base, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, 3.0, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null, true));

            AttackHitResolveInput withoutMax = new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null);
            assertEquals(withoutMax, new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null));
            assertEquals(withoutMax.hashCode(), new AttackHitResolveInput(
                    new double[] {0.4, 0.6}, 1, 2, 3, 4, 100.0, 200.0, 1000.0, 5000.0,
                    1.0, null, 25.0, 4.0, true, true, 0.2, AttackOdParams.DEFAULT, null).hashCode());
        }

        @Test
        void resultEqualsComparesEveryField() {
            AttackHitResolveInput input = new AttackHitResolveInput(
                    new double[] {0.5, 0.5}, 1, 0, 0, 0, 100.0, 1000.0, 60.0, 10000.0,
                    1.0, null, 25.0, 4.0, false, false, 0.0, AttackOdParams.DEFAULT, null);
            AttackHitResolveResult base = AttackHitResolver.resolve(input);
            ResolvedHit firstHit = base.hits().get(0);
            OverdriveActionResult odResult = base.odResult();

            assertEquals(base, AttackHitResolver.resolve(input));
            assertNotEquals(base, new AttackHitResolveResult(
                    List.of(), base.totalDpDamage(), base.totalHpDamage(), base.totalPreAttenuationDamage(),
                    base.totalPostAttenuationDamage(), base.remainingDp(), base.remainingHp(), base.dpBroken(),
                    base.breakHitIndex(), base.finalBreakRate(), odResult, base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), 1.0, base.totalHpDamage(), base.totalPreAttenuationDamage(),
                    base.totalPostAttenuationDamage(), base.remainingDp(), base.remainingHp(), base.dpBroken(),
                    base.breakHitIndex(), base.finalBreakRate(), odResult, base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), base.totalDpDamage(), 1.0, base.totalPreAttenuationDamage(),
                    base.totalPostAttenuationDamage(), base.remainingDp(), base.remainingHp(), base.dpBroken(),
                    base.breakHitIndex(), base.finalBreakRate(), odResult, base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), base.totalDpDamage(), base.totalHpDamage(), 1.0,
                    base.totalPostAttenuationDamage(), base.remainingDp(), base.remainingHp(), base.dpBroken(),
                    base.breakHitIndex(), base.finalBreakRate(), odResult, base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), base.totalDpDamage(), base.totalHpDamage(), base.totalPreAttenuationDamage(),
                    1.0, base.remainingDp(), base.remainingHp(), base.dpBroken(),
                    base.breakHitIndex(), base.finalBreakRate(), odResult, base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), base.totalDpDamage(), base.totalHpDamage(), base.totalPreAttenuationDamage(),
                    base.totalPostAttenuationDamage(), 1.0, base.remainingHp(), base.dpBroken(),
                    base.breakHitIndex(), base.finalBreakRate(), odResult, base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), base.totalDpDamage(), base.totalHpDamage(), base.totalPreAttenuationDamage(),
                    base.totalPostAttenuationDamage(), base.remainingDp(), 1.0, base.dpBroken(),
                    base.breakHitIndex(), base.finalBreakRate(), odResult, base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), base.totalDpDamage(), base.totalHpDamage(), base.totalPreAttenuationDamage(),
                    base.totalPostAttenuationDamage(), base.remainingDp(), base.remainingHp(), !base.dpBroken(),
                    base.breakHitIndex(), base.finalBreakRate(), odResult, base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), base.totalDpDamage(), base.totalHpDamage(), base.totalPreAttenuationDamage(),
                    base.totalPostAttenuationDamage(), base.remainingDp(), base.remainingHp(), base.dpBroken(),
                    9, base.finalBreakRate(), odResult, base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), base.totalDpDamage(), base.totalHpDamage(), base.totalPreAttenuationDamage(),
                    base.totalPostAttenuationDamage(), base.remainingDp(), base.remainingHp(), base.dpBroken(),
                    base.breakHitIndex(), 9.0, odResult, base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    List.of(firstHit), base.totalDpDamage(), base.totalHpDamage(),
                    base.totalPreAttenuationDamage(), base.totalPostAttenuationDamage(), base.remainingDp(),
                    base.remainingHp(), base.dpBroken(), base.breakHitIndex(), base.finalBreakRate(), odResult,
                    base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), base.totalDpDamage(), base.totalHpDamage(), base.totalPreAttenuationDamage(),
                    base.totalPostAttenuationDamage(), base.remainingDp(), base.remainingHp(), base.dpBroken(),
                    base.breakHitIndex(), base.finalBreakRate(),
                    OverdriveCalculator.calculate(OverdriveActionInput.of(9, 0, 0.0, 1, 0.0, 100.0, 0.0, false)),
                    base.effectiveHitWeights()));
            assertNotEquals(base, new AttackHitResolveResult(
                    base.hits(), base.totalDpDamage(), base.totalHpDamage(), base.totalPreAttenuationDamage(),
                    base.totalPostAttenuationDamage(), base.remainingDp(), base.remainingHp(), base.dpBroken(),
                    base.breakHitIndex(), base.finalBreakRate(), odResult, new double[] {1.0, 0.0, 0.0}));
        }

        @Test
        void resolvedHitExposesValueSemantics() {
            ResolvedHit hit = new ResolvedHit(
                    1, BreakHitType.BODY, HitTarget.DP, 0.5, 1.0, 1.0, 50.0, 50.0, 0.0, false);
            ResolvedHit same = new ResolvedHit(
                    1, BreakHitType.BODY, HitTarget.DP, 0.5, 1.0, 1.0, 50.0, 50.0, 0.0, false);

            assertEquals(hit, same);
            assertEquals(hit.hashCode(), same.hashCode());
            assertTrue(hit.toString().contains("hitIndex=1"));
            assertNotEquals(hit, new ResolvedHit(
                    1, BreakHitType.BODY, HitTarget.HP, 0.5, 1.0, 1.0, 50.0, 50.0, 0.0, false));
        }

        @Test
        void resolveSummaryAppliesEnemyDrResistAsIndependentMultiplier() {
            AttackHitResolver.AttackHitSummary baseline = AttackHitResolver.resolveSummary(
                    new double[] {1.0}, 0, 0, 0, 0,
                    0.0, 100.0, 0.0, 10_000.0,
                    1.0, 9.99, 100.0, 2.0,
                    false, false, 0.5, 0.0,
                    null, DoubleUnaryOperator.identity(), false);
            AttackHitResolver.AttackHitSummary resisted = AttackHitResolver.resolveSummary(
                    new double[] {1.0}, 0, 0, 0, 0,
                    0.0, 100.0, 0.0, 10_000.0,
                    1.0, 9.99, 100.0, 2.0,
                    false, false, 0.5, 0.4,
                    null, DoubleUnaryOperator.identity(), false);

            // (1 + 0.5) * 2.0 = 3.0; 耐性 0.4 => 3.0 * (1 - 0.4) = 1.8
            assertEquals(4.0, baseline.finalBreakRate(), TOLERANCE);
            assertEquals(2.8, resisted.finalBreakRate(), TOLERANCE);
        }
    }
}
