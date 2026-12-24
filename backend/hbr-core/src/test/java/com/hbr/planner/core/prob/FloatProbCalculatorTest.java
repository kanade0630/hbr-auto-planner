package com.hbr.planner.core.prob;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.function.DoubleUnaryOperator;

import org.junit.jupiter.api.Test;

class FloatProbCalculatorTest {

    private static final double TOLERANCE = 1e-6;

    private static final double TIGHT_TOLERANCE = 1e-9;

    private static final MathContext MATH_CONTEXT = new MathContext(40, RoundingMode.HALF_EVEN);

    private static final double[] SINGLE_HIT = {1.0};

    private static final double[] TWO_EQUAL_HITS = {1.0, 1.0};

    private static final double[] THREE_UNEQUAL_HITS = {0.4, 0.6, 0.5};

    // ------------------------------------------------------------------
    // parseWeightString
    // ------------------------------------------------------------------

    @Test
    void parseWeightStringAcceptsCommaSeparatedValues() {
        assertArrayEquals(new double[]{0.3, 0.3, 0.4}, FloatProbCalculator.parseWeightString("0.3,0.3,0.4"),
                TOLERANCE);
    }

    @Test
    void parseWeightStringAcceptsWhitespaceSeparatedValues() {
        assertArrayEquals(new double[]{1.0, 2.5, 0.5}, FloatProbCalculator.parseWeightString("1 2.5 0.5"),
                TOLERANCE);
    }

    @Test
    void parseWeightStringAcceptsMixedDelimiters() {
        assertArrayEquals(new double[]{1.0, 2.0, 3.0, 4.0},
                FloatProbCalculator.parseWeightString(" 1, 2  3,4 "), TOLERANCE);
    }

    @Test
    void parseWeightStringIgnoresEmptyTokens() {
        assertArrayEquals(new double[]{1.0, 2.0}, FloatProbCalculator.parseWeightString(",1,,2,"), TOLERANCE);
    }

    @Test
    void parseWeightStringReturnsEmptyArrayForNullOrBlank() {
        assertEquals(0, FloatProbCalculator.parseWeightString(null).length);
        assertEquals(0, FloatProbCalculator.parseWeightString("").length);
        assertEquals(0, FloatProbCalculator.parseWeightString("   ").length);
    }

    @Test
    void parseWeightStringRejectsInvalidTokens() {
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.parseWeightString("abc"));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.parseWeightString("0"));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.parseWeightString("-0.5"));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.parseWeightString("NaN"));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.parseWeightString("Infinity"));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.parseWeightString("1.0,abc"));
    }

    // ------------------------------------------------------------------
    // buildHitWeights / repeatForBodies / analyticalVariance
    // ------------------------------------------------------------------

    @Test
    void buildHitWeightsDefaultsToUnitBodyWeights() {
        assertArrayEquals(new double[]{1.0, 1.0, 1.0},
                FloatProbCalculator.buildHitWeights(3, null, 0, 0, 0, 0), TOLERANCE);
        assertArrayEquals(new double[]{1.0}, FloatProbCalculator.buildHitWeights(1, new double[0], 0, 0, 0, 0),
                TOLERANCE);
    }

    @Test
    void buildHitWeightsKeepsCustomBodyWeightsUnscaledAndAppendsChains() {
        double[] weights = FloatProbCalculator.buildHitWeights(5, new double[]{0.3, 0.7}, 1, 1, 1, 1);
        assertArrayEquals(new double[]{0.3, 0.7, 0.5, 0.25, 0.12, 0.06}, weights, TOLERANCE);
    }

    @Test
    void buildHitWeightsAppendsRepeatedChainWeightsInOrder() {
        double[] weights = FloatProbCalculator.buildHitWeights(1, null, 2, 2, 2, 2);
        assertArrayEquals(new double[]{1.0, 0.5, 0.5, 0.25, 0.25, 0.12, 0.12, 0.06, 0.06}, weights, TOLERANCE);
    }

    @Test
    void buildHitWeightsRejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.buildHitWeights(0, null, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.buildHitWeights(-1, null, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.buildHitWeights(1, null, -1, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.buildHitWeights(1, null, 0, -1, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.buildHitWeights(1, null, 0, 0, -1, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.buildHitWeights(1, null, 0, 0, 0, -1));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.buildHitWeights(1, new double[]{0.0}, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.buildHitWeights(1, new double[]{-1.0}, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.buildHitWeights(1, new double[]{Double.NaN}, 0, 0, 0, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.buildHitWeights(1, new double[]{Double.POSITIVE_INFINITY}, 0, 0, 0, 0));
    }

    @Test
    void repeatForBodiesRepeatsWeightsPerBody() {
        double[] repeated = FloatProbCalculator.repeatForBodies(new double[]{1.0, 0.5}, 3);
        assertArrayEquals(new double[]{1.0, 0.5, 1.0, 0.5, 1.0, 0.5}, repeated, TOLERANCE);
    }

    @Test
    void repeatForBodiesRejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.repeatForBodies(new double[]{1.0}, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.repeatForBodies(new double[]{1.0}, -2));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.repeatForBodies(new double[0], 2));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.repeatForBodies(null, 2));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.repeatForBodies(new double[]{0.0}, 2));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.repeatForBodies(new double[]{Double.NaN}, 2));
    }

    @Test
    void analyticalVarianceMatchesClosedForm() {
        double[] weights = {0.4, 0.6, 0.5};
        double sum = 1.5;
        double sumSq = 0.16 + 0.36 + 0.25;
        assertEquals((0.01 / 3.0) * sumSq / (sum * sum), FloatProbCalculator.analyticalVariance(weights),
                TIGHT_TOLERANCE);
        assertEquals(0.01 / 6.0, FloatProbCalculator.analyticalVariance(TWO_EQUAL_HITS), TIGHT_TOLERANCE);
    }

    @Test
    void analyticalVarianceRejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.analyticalVariance(new double[0]));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.analyticalVariance(null));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.analyticalVariance(new double[]{1.0, 0.0}));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.analyticalVariance(new double[]{Double.NEGATIVE_INFINITY}));
    }

    // ------------------------------------------------------------------
    // Exact tier: 1 hit
    // ------------------------------------------------------------------

    @Test
    void singleHitFollowsUniformDistribution() {
        for (double up : new double[]{-0.09, -0.05, 0.0, 0.03, 0.05, 0.09}) {
            assertEquals((0.1 - up) / 0.2, FloatProbCalculator.upProb(SINGLE_HIT, up), TOLERANCE);
            assertEquals(5.0, FloatProbCalculator.upPdf(SINGLE_HIT, up), TOLERANCE);
        }
    }

    @Test
    void singleHitBoundariesAreClamped() {
        assertEquals(1.0, FloatProbCalculator.upProb(SINGLE_HIT, -0.1), TOLERANCE);
        assertEquals(0.0, FloatProbCalculator.upProb(SINGLE_HIT, 0.1), TOLERANCE);
        assertEquals(1.0, FloatProbCalculator.upProb(SINGLE_HIT, -0.2), TOLERANCE);
        assertEquals(0.0, FloatProbCalculator.upProb(SINGLE_HIT, 0.2), TOLERANCE);
        assertEquals(0.0, FloatProbCalculator.upPdf(SINGLE_HIT, -0.1), TOLERANCE);
        assertEquals(0.0, FloatProbCalculator.upPdf(SINGLE_HIT, 0.1), TOLERANCE);
        assertEquals(0.0, FloatProbCalculator.upPdf(SINGLE_HIT, -0.2), TOLERANCE);
        assertEquals(0.0, FloatProbCalculator.upPdf(SINGLE_HIT, 0.2), TOLERANCE);
    }

    @Test
    void singleHitDistributionReportsExactTier() {
        FloatDistribution distribution = FloatProbCalculator.computeDistribution(SINGLE_HIT, 11);
        assertEquals(FloatSolverTier.EXACT_SPLINE, distribution.solverTier());
        assertEquals(0.01 / 3.0, distribution.variance(), TIGHT_TOLERANCE);
        assertEquals(Math.sqrt(0.01 / 3.0), distribution.stdDev(), TIGHT_TOLERANCE);
        assertEquals(11, distribution.points().size());
        assertEquals(-0.1, distribution.points().get(0).up(), TIGHT_TOLERANCE);
        assertEquals(0.1, distribution.points().get(10).up(), TIGHT_TOLERANCE);
        assertEquals(1.0, distribution.points().get(0).survivalProb(), TOLERANCE);
        assertEquals(0.0, distribution.points().get(10).survivalProb(), TOLERANCE);
        assertEquals(0.5, distribution.points().get(5).survivalProb(), TOLERANCE);
    }

    @Test
    void distributionPointsAreDefensivelyCopied() {
        FloatDistribution distribution = FloatProbCalculator.computeDistribution(SINGLE_HIT, 5);
        assertThrows(UnsupportedOperationException.class,
                () -> distribution.points().add(new FloatPoint(0.0, 0.5, 5.0)));
        assertThrows(NullPointerException.class,
                () -> new FloatDistribution(FloatSolverTier.EXACT_SPLINE, null, 0.0, 0.0));
        List<FloatPoint> mutable = new ArrayList<>();
        mutable.add(new FloatPoint(0.0, 0.5, 5.0));
        FloatDistribution copy = new FloatDistribution(FloatSolverTier.EXACT_SPLINE, mutable, 0.0, 0.0);
        mutable.clear();
        assertEquals(1, copy.points().size());
    }

    @Test
    void defaultDistributionUsesTwoHundredSamples() {
        assertEquals(200, FloatProbCalculator.computeDistribution(SINGLE_HIT).points().size());
    }

    @Test
    void computeDistributionRejectsTooFewSamplesAndInvalidWeights() {
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.computeDistribution(SINGLE_HIT, 1));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.computeDistribution(SINGLE_HIT, 0));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.computeDistribution(new double[0], 10));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.computeDistribution(new double[]{-1.0}, 10));
    }

    // ------------------------------------------------------------------
    // Exact tier: 2 hits
    // ------------------------------------------------------------------

    @Test
    void twoEqualHitsFollowTriangularDistribution() {
        assertEquals(0.5, FloatProbCalculator.upProb(TWO_EQUAL_HITS, 0.0), TOLERANCE);
        assertEquals(10.0, FloatProbCalculator.upPdf(TWO_EQUAL_HITS, 0.0), TOLERANCE);
        assertEquals(0.125, FloatProbCalculator.upProb(TWO_EQUAL_HITS, 0.05), TOLERANCE);
        assertEquals(5.0, FloatProbCalculator.upPdf(TWO_EQUAL_HITS, 0.05), TOLERANCE);
        assertEquals(0.875, FloatProbCalculator.upProb(TWO_EQUAL_HITS, -0.05), TOLERANCE);
        assertEquals(FloatSolverTier.EXACT_SPLINE,
                FloatProbCalculator.computeDistribution(TWO_EQUAL_HITS, 11).solverTier());
    }

    @Test
    void twoUnequalHitsMatchClosedForm() {
        double[] weights = {0.25, 0.75};
        double high = 0.075;
        double low = 0.025;
        for (double up : new double[]{0.0, 0.03, 0.05, 0.07, 0.09, -0.03, -0.07}) {
            double absUp = Math.abs(up);
            double expectedSurvival;
            double expectedPdf;
            if (absUp <= high - low) {
                expectedSurvival = 0.5 - absUp / (2.0 * high);
                expectedPdf = 1.0 / (2.0 * high);
            } else {
                double tail = high + low - absUp;
                expectedSurvival = tail * tail / (8.0 * high * low);
                expectedPdf = tail / (4.0 * high * low);
            }
            if (up < 0.0) {
                expectedSurvival = 1.0 - expectedSurvival;
            }
            assertEquals(expectedSurvival, FloatProbCalculator.upProb(weights, up), TOLERANCE);
            assertEquals(expectedPdf, FloatProbCalculator.upPdf(weights, up), TOLERANCE);
        }
    }

    // ------------------------------------------------------------------
    // Exact tier: 3 unequal hits against a BigDecimal reference
    // ------------------------------------------------------------------

    @Test
    void threeUnequalHitsMatchHighPrecisionReference() {
        int[] rationalWeights = {4, 6, 5};
        double maxSurvivalError = 0.0;
        double maxPdfError = 0.0;
        for (int i = 1; i < 200; i++) {
            double up = -0.1 + 0.2 * i / 200.0;
            double survival = FloatProbCalculator.upProb(THREE_UNEQUAL_HITS, up);
            double pdf = FloatProbCalculator.upPdf(THREE_UNEQUAL_HITS, up);
            double expectedSurvival = referenceSurvival(rationalWeights, up);
            double expectedPdf = referencePdf(rationalWeights, up);
            maxSurvivalError = Math.max(maxSurvivalError, Math.abs(survival - expectedSurvival));
            maxPdfError = Math.max(maxPdfError, Math.abs(pdf - expectedPdf));
        }
        assertTrue(maxSurvivalError < TOLERANCE, "survival error=" + maxSurvivalError);
        assertTrue(maxPdfError < TOLERANCE, "pdf error=" + maxPdfError);
    }

    @Test
    void threeUnequalHitsAreSymmetricAndNormalized() {
        for (double up : new double[]{0.01, 0.025, 0.05, 0.08}) {
            assertEquals(1.0, FloatProbCalculator.upProb(THREE_UNEQUAL_HITS, up)
                    + FloatProbCalculator.upProb(THREE_UNEQUAL_HITS, -up), TIGHT_TOLERANCE);
            assertEquals(FloatProbCalculator.upPdf(THREE_UNEQUAL_HITS, up),
                    FloatProbCalculator.upPdf(THREE_UNEQUAL_HITS, -up), TIGHT_TOLERANCE);
        }
        FloatDistribution distribution = FloatProbCalculator.computeDistribution(THREE_UNEQUAL_HITS, 2001);
        assertEquals(FloatSolverTier.EXACT_SPLINE, distribution.solverTier());
        assertEquals(1.0, integratePdf(distribution), 1e-4);
        assertEquals(FloatProbCalculator.analyticalVariance(THREE_UNEQUAL_HITS), distribution.variance(),
                TIGHT_TOLERANCE);
        assertEquals(Math.sqrt(distribution.variance()), distribution.stdDev(), TIGHT_TOLERANCE);
    }

    // ------------------------------------------------------------------
    // Degraded rationalization / fallback tier
    // ------------------------------------------------------------------

    @Test
    void irrationalWeightsStayAccurateThroughDegradedRationalization() {
        double[] weights = {Math.PI, Math.E};
        double high = 0.1 * Math.PI / (Math.PI + Math.E);
        double low = 0.1 * Math.E / (Math.PI + Math.E);
        double maxSurvivalError = 0.0;
        double maxPdfError = 0.0;
        for (int i = 1; i < 200; i++) {
            double up = -0.1 + 0.2 * i / 200.0;
            double absUp = Math.abs(up);
            double expectedSurvival;
            double expectedPdf;
            if (absUp <= high - low) {
                expectedSurvival = 0.5 - absUp / (2.0 * high);
                expectedPdf = 1.0 / (2.0 * high);
            } else {
                double tail = high + low - absUp;
                expectedSurvival = tail * tail / (8.0 * high * low);
                expectedPdf = tail / (4.0 * high * low);
            }
            if (up < 0.0) {
                expectedSurvival = 1.0 - expectedSurvival;
            }
            maxSurvivalError = Math.max(maxSurvivalError,
                    Math.abs(FloatProbCalculator.upProb(weights, up) - expectedSurvival));
            maxPdfError = Math.max(maxPdfError, Math.abs(FloatProbCalculator.upPdf(weights, up) - expectedPdf));
        }
        assertTrue(maxSurvivalError < TOLERANCE, "survival error=" + maxSurvivalError);
        assertTrue(maxPdfError < 1e-4, "pdf error=" + maxPdfError);
    }

    @Test
    void weightsBeyondDenominatorCapStillUseExactTier() {
        double[] weights = {1.0, Math.sqrt(2.0) / 2.0};
        assertEquals(FloatSolverTier.EXACT_SPLINE,
                FloatProbCalculator.computeDistribution(weights, 21).solverTier());
        assertEquals(0.5, FloatProbCalculator.upProb(weights, 0.0), TOLERANCE);
    }

    @Test
    void highHitCountFallsBackToCharacteristicSimpson() {
        double[] body = FloatProbCalculator.buildHitWeights(8, null, 2, 2, 2, 2);
        double[] weights = FloatProbCalculator.repeatForBodies(body, 4);
        assertEquals(64, weights.length);

        FloatDistribution distribution = FloatProbCalculator.computeDistribution(weights, 201);
        assertEquals(FloatSolverTier.CHARACTERISTIC_SIMPSON, distribution.solverTier());
        assertEquals(FloatProbCalculator.analyticalVariance(weights), distribution.variance(), TIGHT_TOLERANCE);

        List<FloatPoint> points = distribution.points();
        for (int i = 0; i + 1 < points.size(); i++) {
            assertTrue(points.get(i).survivalProb() >= points.get(i + 1).survivalProb() - 1e-9,
                    "survival must be non-increasing at index " + i);
        }
        for (int i = 0; i < points.size(); i++) {
            double mirrored = points.get(points.size() - 1 - i).survivalProb();
            assertEquals(1.0, points.get(i).survivalProb() + mirrored, 1e-9);
        }
        assertEquals(1.0, integratePdf(distribution), 1e-6);
        assertEquals(0.5, FloatProbCalculator.upProb(weights, 0.0), 1e-6);
    }

    @Test
    void characteristicSimpsonMatchesSeededMonteCarlo() {
        double[] body = FloatProbCalculator.buildHitWeights(8, null, 2, 2, 2, 2);
        double[] weights = FloatProbCalculator.repeatForBodies(body, 4);
        double weightSum = 0.0;
        for (double w : weights) {
            weightSum += w;
        }

        int sampleCount = 200_000;
        Random random = new Random(42);
        double[] samples = new double[sampleCount];
        double sum = 0.0;
        double sumSquares = 0.0;
        for (int i = 0; i < sampleCount; i++) {
            double accumulator = 0.0;
            for (double w : weights) {
                accumulator += w * (random.nextDouble() * 0.2 - 0.1);
            }
            double up = accumulator / weightSum;
            samples[i] = up;
            sum += up;
            sumSquares += up * up;
        }
        Arrays.sort(samples);
        double mean = sum / sampleCount;
        double variance = sumSquares / sampleCount - mean * mean;

        double analyticVariance = FloatProbCalculator.analyticalVariance(weights);
        assertEquals(0.0, mean, 1e-4);
        assertEquals(analyticVariance, variance, 1e-4);
        assertEquals(Math.sqrt(analyticVariance), Math.sqrt(variance), 1e-4);

        double monteCarloQuantile90 = samples[(int) (0.10 * sampleCount)];
        double monteCarloQuantile95 = samples[(int) (0.05 * sampleCount)];
        assertEquals(monteCarloQuantile90, FloatProbCalculator.quantileUp(weights, 0.90), 0.005);
        assertEquals(monteCarloQuantile95, FloatProbCalculator.quantileUp(weights, 0.95), 0.005);

        double monteCarloSurvivalAtZero =
                (double) (sampleCount - countLessOrEqual(samples, 0.0)) / sampleCount;
        assertEquals(monteCarloSurvivalAtZero, FloatProbCalculator.upProb(weights, 0.0), 0.005);
        double monteCarloSurvivalAt002 =
                (double) (sampleCount - countLessOrEqual(samples, 0.02)) / sampleCount;
        assertEquals(monteCarloSurvivalAt002, FloatProbCalculator.upProb(weights, 0.02), 0.005);
    }

    @Test
    void wholeCurveUsesASingleSolverTier() {
        double[] weights = new double[47];
        Arrays.fill(weights, 1.0);
        // Only two sample points: Tier 1 stays healthy, so the whole (tiny) curve uses it.
        assertEquals(FloatSolverTier.EXACT_SPLINE,
                FloatProbCalculator.computeDistribution(weights, 2).solverTier());
        // The dense curve hits an ill-conditioned point, so every point is recomputed with Tier 2.
        assertEquals(FloatSolverTier.CHARACTERISTIC_SIMPSON,
                FloatProbCalculator.computeDistribution(weights, 200).solverTier());
    }

    @Test
    void ineligibleWeightsFallBackToCharacteristicSimpson() {
        double[] weights = new double[25];
        Arrays.fill(weights, 1.0);
        weights[24] = Math.PI;
        assertEquals(FloatSolverTier.CHARACTERISTIC_SIMPSON,
                FloatProbCalculator.computeDistribution(weights, 41).solverTier());
        assertEquals(0.5, FloatProbCalculator.upProb(weights, 0.0), 1e-6);
    }

    @Test
    void singleHeavyHitPrunesShiftedPolynomialTerms() {
        // k = {1, 8} with K / 2 = 4: the shift of the heavy hit lands outside the retained window.
        double[] weights = {1.0, 8.0};
        assertEquals(FloatSolverTier.EXACT_SPLINE,
                FloatProbCalculator.computeDistribution(weights, 21).solverTier());
        double high = 0.1 * 8.0 / 9.0;
        double low = 0.1 * 1.0 / 9.0;
        assertEquals(0.5, FloatProbCalculator.upProb(weights, 0.0), TOLERANCE);
        assertEquals(1.0 / (2.0 * high), FloatProbCalculator.upPdf(weights, 0.0), TOLERANCE);
        // Flat plateau region |up| <= high - low.
        double plateauUp = 0.05;
        assertEquals(0.5 - plateauUp / (2.0 * high), FloatProbCalculator.upProb(weights, plateauUp), TOLERANCE);
        assertEquals(1.0 / (2.0 * high), FloatProbCalculator.upPdf(weights, plateauUp), TOLERANCE);
        // Tail region high - low < |up| < high + low.
        double tailUp = 0.08;
        double tail = high + low - tailUp;
        assertEquals(tail * tail / (8.0 * high * low), FloatProbCalculator.upProb(weights, tailUp), TOLERANCE);
        assertEquals(tail / (4.0 * high * low), FloatProbCalculator.upPdf(weights, tailUp), TOLERANCE);
        // Negative side is the mirrored survival value.
        assertEquals(1.0 - FloatProbCalculator.upProb(weights, plateauUp),
                FloatProbCalculator.upProb(weights, -plateauUp), TIGHT_TOLERANCE);
    }

    @Test
    void primeDenominatorWeightsUseDegradedRationalization() {
        // LCM of the primary rationalization overflows the K * n budget, so the 1e5 scaled path is used.
        double[] weights = {1.0 / 997.0, 1.0 / 991.0, 1.0 / 983.0, 1.0 / 977.0, 1.0 / 971.0, 1.0 / 967.0};
        FloatDistribution distribution = FloatProbCalculator.computeDistribution(weights, 201);
        assertEquals(FloatSolverTier.EXACT_SPLINE, distribution.solverTier());
        assertEquals(1.0, integratePdf(distribution), 1e-6);
        assertEquals(0.5, FloatProbCalculator.upProb(weights, 0.0), TOLERANCE);
        List<FloatPoint> points = distribution.points();
        for (int i = 0; i < points.size(); i++) {
            double mirrored = points.get(points.size() - 1 - i).survivalProb();
            assertEquals(1.0, points.get(i).survivalProb() + mirrored, 1e-9);
        }
    }

    @Test
    void denseHighPrecisionWeightsExceedExactTierBudget() {
        double[] weights = new double[45];
        for (int i = 0; i < weights.length; i++) {
            weights[i] = Math.sqrt(2.0) + i * 0.003;
        }
        FloatDistribution distribution = FloatProbCalculator.computeDistribution(weights, 101);
        assertEquals(FloatSolverTier.CHARACTERISTIC_SIMPSON, distribution.solverTier());
        assertEquals(Math.sqrt(FloatProbCalculator.analyticalVariance(weights)), distribution.stdDev(),
                TIGHT_TOLERANCE);
        assertEquals(1.0, integratePdf(distribution), 1e-6);
        assertEquals(0.5, FloatProbCalculator.upProb(weights, 0.0), 1e-6);
        assertEquals(FloatSolverTier.CHARACTERISTIC_SIMPSON,
                FloatProbCalculator.evaluateDamageRisk(weights, 1000.0, DoubleUnaryOperator.identity()).solverTier());
    }

    @Test
    void pointwiseApiStaysConsistentWithWholeCurveTier() {
        double[] weights = new double[47];
        Arrays.fill(weights, 1.0);
        FloatDistribution distribution = FloatProbCalculator.computeDistribution(weights, 200);
        assertEquals(FloatSolverTier.CHARACTERISTIC_SIMPSON, distribution.solverTier());
        for (FloatPoint point : distribution.points()) {
            assertEquals(point.survivalProb(), FloatProbCalculator.upProb(weights, point.up()), 1e-12);
            assertEquals(point.pdf(), FloatProbCalculator.upPdf(weights, point.up()), 1e-12);
        }
    }

    // ------------------------------------------------------------------
    // Quantiles
    // ------------------------------------------------------------------

    @Test
    void quantileUpSolvesSurvivalEquation() {
        assertEquals(-0.08, FloatProbCalculator.quantileUp(SINGLE_HIT, 0.90), TOLERANCE);
        assertEquals(-0.09, FloatProbCalculator.quantileUp(SINGLE_HIT, 0.95), TOLERANCE);
        assertEquals(0.0, FloatProbCalculator.quantileUp(SINGLE_HIT, 0.50), TOLERANCE);
        assertEquals(-0.1, FloatProbCalculator.quantileUp(SINGLE_HIT, 1.0), TOLERANCE);
        assertEquals(0.1, FloatProbCalculator.quantileUp(SINGLE_HIT, 0.0), TOLERANCE);
    }

    @Test
    void quantileUpIsMonotonicInConfidence() {
        double[] weights = {0.4, 0.6, 0.5};
        double previous = Double.POSITIVE_INFINITY;
        for (double confidence = 0.05; confidence <= 0.95; confidence += 0.05) {
            double quantile = FloatProbCalculator.quantileUp(weights, confidence);
            assertTrue(quantile <= previous + 1e-9, "quantile must decrease with confidence");
            previous = quantile;
            assertEquals(confidence, FloatProbCalculator.upProb(weights, quantile), 1e-6);
        }
    }

    @Test
    void quantileUpRejectsInvalidInput() {
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.quantileUp(SINGLE_HIT, -0.1));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.quantileUp(SINGLE_HIT, 1.1));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.quantileUp(SINGLE_HIT, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.quantileUp(new double[0], 0.5));
    }

    @Test
    void upProbAndUpPdfValidateInput() {
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.upProb(SINGLE_HIT, Double.NaN));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.upProb(SINGLE_HIT, Double.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.upPdf(SINGLE_HIT, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.upProb(new double[0], 0.0));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.upPdf(null, 0.0));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.upProb(new double[]{0.0}, 0.0));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator.upPdf(new double[]{-2.0}, 0.0));
    }

    @Test
    void resultsAreScaleInvariant() {
        double[] base = {0.4, 0.6, 0.5};
        double[] scaled = {0.4 * 1e6, 0.6 * 1e6, 0.5 * 1e6};
        assertEquals(FloatProbCalculator.upProb(base, 0.03), FloatProbCalculator.upProb(scaled, 0.03),
                TIGHT_TOLERANCE);
        assertEquals(FloatProbCalculator.upPdf(base, 0.03), FloatProbCalculator.upPdf(scaled, 0.03),
                TIGHT_TOLERANCE);
    }

    // ------------------------------------------------------------------
    // Damage risk summary
    // ------------------------------------------------------------------

    @Test
    void evaluateDamageRiskWithIdentityAttenuation() {
        DamageRiskSummary summary =
                FloatProbCalculator.evaluateDamageRisk(SINGLE_HIT, 1000.0, DoubleUnaryOperator.identity());
        assertEquals(FloatSolverTier.EXACT_SPLINE, summary.solverTier());
        assertEquals(900.0, summary.minDamage(), TOLERANCE);
        assertEquals(1100.0, summary.maxDamage(), TOLERANCE);
        assertEquals(1000.0, summary.expectedDamage(), TOLERANCE);
        assertEquals(-0.08, summary.floorUp90(), TOLERANCE);
        assertEquals(920.0, summary.floorDamage90(), TOLERANCE);
        assertEquals(-0.09, summary.floorUp95(), TOLERANCE);
        assertEquals(910.0, summary.floorDamage95(), TOLERANCE);
        assertNull(summary.targetDamage());
        assertNull(summary.reachTargetProbability());
    }

    @Test
    void evaluateDamageRiskTargetProbabilityBranches() {
        DamageRiskSummary belowMin =
                FloatProbCalculator.evaluateDamageRisk(SINGLE_HIT, 1000.0, DoubleUnaryOperator.identity(), 800.0);
        assertEquals(1.0, belowMin.reachTargetProbability(), TOLERANCE);
        assertEquals(800.0, belowMin.targetDamage(), TOLERANCE);

        DamageRiskSummary atMin =
                FloatProbCalculator.evaluateDamageRisk(SINGLE_HIT, 1000.0, DoubleUnaryOperator.identity(), 900.0);
        assertEquals(1.0, atMin.reachTargetProbability(), TOLERANCE);

        DamageRiskSummary aboveMax =
                FloatProbCalculator.evaluateDamageRisk(SINGLE_HIT, 1000.0, DoubleUnaryOperator.identity(), 1200.0);
        assertEquals(0.0, aboveMax.reachTargetProbability(), TOLERANCE);

        DamageRiskSummary midRange =
                FloatProbCalculator.evaluateDamageRisk(SINGLE_HIT, 1000.0, DoubleUnaryOperator.identity(), 1000.0);
        assertEquals(0.5, midRange.reachTargetProbability(), TOLERANCE);

        DamageRiskSummary upperMid =
                FloatProbCalculator.evaluateDamageRisk(SINGLE_HIT, 1000.0, DoubleUnaryOperator.identity(), 1050.0);
        assertEquals(0.25, upperMid.reachTargetProbability(), 1e-4);
    }

    @Test
    void evaluateDamageRiskWithNormalAttenuation() {
        double[] weights = {0.4, 0.6, 0.5};
        DamageRiskSummary summary = FloatProbCalculator.evaluateDamageRisk(weights, 1.5e9,
                FloatProbCalculatorTest::normalAttenuation, 1.2e9);
        assertEquals(FloatSolverTier.EXACT_SPLINE, summary.solverTier());
        assertEquals(normalAttenuation(1.5e9 * 0.9), summary.minDamage(), 1e-2);
        assertEquals(normalAttenuation(1.5e9 * 1.1), summary.maxDamage(), 1e-2);
        assertTrue(summary.floorDamage95() <= summary.floorDamage90() + 1e-6);
        assertTrue(summary.floorDamage90() <= summary.expectedDamage() + 1e-6);
        assertTrue(summary.expectedDamage() <= summary.maxDamage() + 1e-6);
        assertNotNull(summary.reachTargetProbability());
        assertTrue(summary.reachTargetProbability() >= 0.0 && summary.reachTargetProbability() <= 1.0);
    }

    @Test
    void evaluateDamageRiskHandlesAttenuationCapPlateau() {
        double[] weights = {Math.PI, Math.E};
        DamageRiskSummary summary = FloatProbCalculator.evaluateDamageRisk(weights, 1e11,
                FloatProbCalculatorTest::normalAttenuation, 2e9);
        assertEquals(2e9, summary.minDamage(), TOLERANCE);
        assertEquals(2e9, summary.maxDamage(), TOLERANCE);
        assertEquals(2e9, summary.expectedDamage(), 1e-2);
        assertEquals(1.0, summary.reachTargetProbability(), TOLERANCE);

        DamageRiskSummary unreachable = FloatProbCalculator.evaluateDamageRisk(weights, 1e11,
                FloatProbCalculatorTest::normalAttenuation, 2e9 + 1.0);
        assertEquals(0.0, unreachable.reachTargetProbability(), TOLERANCE);
    }

    @Test
    void evaluateDamageRiskWithExAttenuation() {
        double[] body = FloatProbCalculator.buildHitWeights(8, null, 2, 2, 2, 2);
        double[] weights = FloatProbCalculator.repeatForBodies(body, 4);
        DamageRiskSummary summary = FloatProbCalculator.evaluateDamageRisk(weights, 5e7,
                FloatProbCalculatorTest::exAttenuation, 4.5e7);
        assertEquals(FloatSolverTier.CHARACTERISTIC_SIMPSON, summary.solverTier());
        assertEquals(exAttenuation(5e7 * 0.9), summary.minDamage(), 1e-2);
        assertEquals(exAttenuation(5e7 * 1.1), summary.maxDamage(), 1e-2);
        assertTrue(summary.floorDamage95() <= summary.floorDamage90() + 1e-6);
        assertTrue(summary.floorDamage90() <= summary.expectedDamage() + 1e-6);
        assertTrue(summary.expectedDamage() <= summary.maxDamage() + 1e-6);
        assertTrue(summary.reachTargetProbability() > 0.0 && summary.reachTargetProbability() < 1.0);
    }

    @Test
    void evaluateDamageRiskValidatesInput() {
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.evaluateDamageRisk(new double[0], 1000.0, DoubleUnaryOperator.identity()));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.evaluateDamageRisk(SINGLE_HIT, -1.0, DoubleUnaryOperator.identity()));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.evaluateDamageRisk(SINGLE_HIT, Double.NaN, DoubleUnaryOperator.identity()));
        assertThrows(IllegalArgumentException.class,
                () -> FloatProbCalculator.evaluateDamageRisk(SINGLE_HIT, 1000.0, null));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator
                .evaluateDamageRisk(SINGLE_HIT, 1000.0, DoubleUnaryOperator.identity(), -1.0));
        assertThrows(IllegalArgumentException.class, () -> FloatProbCalculator
                .evaluateDamageRisk(SINGLE_HIT, 1000.0, DoubleUnaryOperator.identity(), Double.NaN));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static double integratePdf(FloatDistribution distribution) {
        List<FloatPoint> points = distribution.points();
        double step = (points.get(points.size() - 1).up() - points.get(0).up()) / (points.size() - 1);
        double integral = 0.0;
        for (int i = 0; i < points.size(); i++) {
            double weight = (i == 0 || i == points.size() - 1) ? 0.5 : 1.0;
            integral += weight * points.get(i).pdf() * step;
        }
        return integral;
    }

    private static int countLessOrEqual(double[] sorted, double value) {
        int low = 0;
        int high = sorted.length;
        while (low < high) {
            int mid = (low + high) >>> 1;
            if (sorted[mid] <= value) {
                low = mid + 1;
            } else {
                high = mid;
            }
        }
        return low;
    }

    private static double normalAttenuation(double damage) {
        if (damage <= 1e9) {
            return damage;
        }
        double attenuated = Math.min(2e9 - 1e9 * Math.exp(0.7 - 0.7 * damage / 1e9), 2e9);
        return Math.floor(attenuated * 100.0) / 100.0;
    }

    private static double exAttenuation(double damage) {
        if (damage <= 1e7) {
            return damage;
        }
        double firstLayer = 1e7 + 443_400_000.0 * Math.log(1.0 + 0.02046 * (damage - 1e7) / 1e7);
        firstLayer = Math.floor(Math.min(firstLayer, 9_007_199_254_740_991.0) * 100.0) / 100.0;
        return firstLayer > 1e9 ? normalAttenuation(firstLayer) : firstLayer;
    }

    private static double referenceSurvival(int[] rationalWeights, double up) {
        double value = referencePolynomial(rationalWeights, up, rationalWeights.length);
        return up < 0.0 ? 1.0 - value : value;
    }

    private static double referencePdf(int[] rationalWeights, double up) {
        return referencePolynomial(rationalWeights, up, rationalWeights.length - 1);
    }

    /**
     * Independent high-precision evaluation of the subset-sum polynomial (no log domain, no shared code).
     */
    private static double referencePolynomial(int[] rationalWeights, double up, int power) {
        int n = rationalWeights.length;
        int total = 0;
        BigDecimal product = BigDecimal.ONE;
        for (int k : rationalWeights) {
            total += k;
            product = product.multiply(BigDecimal.valueOf(k));
        }
        BigInteger[] coefficients = expand(rationalWeights, total);
        BigDecimal absUp = new BigDecimal(Math.abs(up));
        BigDecimal x = BigDecimal.valueOf(total)
                .multiply(BigDecimal.ONE.subtract(absUp.multiply(BigDecimal.TEN)), MATH_CONTEXT)
                .divide(BigDecimal.valueOf(2), MATH_CONTEXT);
        BigDecimal sum = BigDecimal.ZERO;
        for (int q = 0; q < coefficients.length; q++) {
            if (coefficients[q].signum() == 0) {
                continue;
            }
            BigDecimal delta = x.subtract(BigDecimal.valueOf(q));
            if (delta.signum() <= 0) {
                continue;
            }
            sum = sum.add(new BigDecimal(coefficients[q]).multiply(delta.pow(power, MATH_CONTEXT)), MATH_CONTEXT);
        }
        BigDecimal factorial = BigDecimal.ONE;
        for (int j = 2; j <= n; j++) {
            factorial = factorial.multiply(BigDecimal.valueOf(j));
        }
        BigDecimal result = sum.divide(factorial.multiply(product), MATH_CONTEXT);
        if (power == n - 1) {
            result = result.multiply(BigDecimal.valueOf(5.0 * n * total));
        }
        return result.doubleValue();
    }

    private static BigInteger[] expand(int[] rationalWeights, int total) {
        BigInteger[] coefficients = new BigInteger[total + 1];
        Arrays.fill(coefficients, BigInteger.ZERO);
        coefficients[0] = BigInteger.ONE;
        int top = 0;
        for (int k : rationalWeights) {
            for (int q = top; q >= 0; q--) {
                if (coefficients[q].signum() != 0) {
                    coefficients[q + k] = coefficients[q + k].subtract(coefficients[q]);
                }
            }
            top += k;
        }
        return coefficients;
    }
}
