package com.hbr.planner.core.prob;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

import com.hbr.planner.core.BattleMath;

/**
 * Two-tier probability engine for the damage float (variance) distribution.
 *
 * <p>Model: {@code n} independent hits with weights {@code w_i > 0}, each uniformly floating inside
 * {@code [-0.1, 0.1]}, giving
 * {@code UP = sum(w_i * delta_i) / sum(w_i)} in {@code [-0.1, 0.1]}.
 *
 * <p>Tier 1 ({@link FloatSolverTier#EXACT_SPLINE}) rationalizes the weights to coprime integers and
 * evaluates the exact subset-sum polynomial in the log domain. Tier 2
 * ({@link FloatSolverTier#CHARACTERISTIC_SIMPSON}) integrates the characteristic function with a
 * composite Simpson rule. A whole curve is always produced by a single tier.
 */
public final class FloatProbCalculator {

    /** Half width of the uniform float range. */
    private static final double HALF_RANGE = 0.1;

    /** Denominator cap of the primary rationalization attempt. */
    private static final int PRIMARY_DENOMINATOR_CAP = 1000;

    /** Relative tolerance of the primary rationalization attempt. */
    private static final double PRIMARY_TOLERANCE = 1e-9;

    /** Scale of the degraded rationalization attempt. */
    private static final double FALLBACK_RATIONAL_SCALE = 100_000.0;

    /** Maximum allowed {@code K * n} for Tier 1. */
    private static final long MAX_KN_PRODUCT = 4_000_000L;

    /** Maximum allowed number of nonzero polynomial terms during expansion. */
    private static final int MAX_TERM_COUNT = 200_000;

    /** Maximum allowed cancellation condition number. */
    private static final double MAX_CONDITION = 1e8;

    /** Tolerance of the survival / density sanity checks. */
    private static final double SANITY_TOLERANCE = 1e-7;

    /** Envelope threshold of the safe early stop of the Simpson integration. */
    private static final double ENVELOPE_STOP_THRESHOLD = 1e-30;

    /** Minimum Simpson step count. */
    private static final int MIN_SIMPSON_STEPS = 4096;

    /** Maximum Simpson step count. */
    private static final int MAX_SIMPSON_STEPS = 200_000;

    /** Largest Simpson step size the step budget tries to achieve. */
    private static final double MAX_SIMPSON_STEP = 0.05;

    /** Bisection iteration count for quantile / threshold inversion. */
    private static final int BISECTION_ITERATIONS = 60;

    /** Subinterval count of the Riemann-Stieltjes expectation integral. */
    private static final int EXPECTATION_INTERVALS = 400;

    /** Probe points used to decide whether Tier 1 is healthy enough to be trusted. */
    private static final double[] PROBE_POINTS = {0.0, 0.025, 0.05, 0.075};

    private FloatProbCalculator() {
    }

    // ------------------------------------------------------------------
    // Weight utilities
    // ------------------------------------------------------------------

    /**
     * Parses a comma and/or whitespace separated weight specification.
     *
     * @return parsed weights, empty when {@code weightSpec} is {@code null} or blank
     * @throws IllegalArgumentException if a token is not a finite double greater than {@code 0.0}
     */
    public static double[] parseWeightString(String weightSpec) {
        if (weightSpec == null || weightSpec.isBlank()) {
            return new double[0];
        }
        String[] tokens = weightSpec.trim().split("[,\\s]+");
        List<Double> parsed = new ArrayList<>(tokens.length);
        for (String token : tokens) {
            if (token.isEmpty()) {
                continue;
            }
            double value;
            try {
                value = Double.parseDouble(token);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException("invalid weight token: '" + token + "'", ex);
            }
            if (!Double.isFinite(value) || value <= 0.0) {
                throw new IllegalArgumentException("weight must be finite and positive: '" + token + "'");
            }
            parsed.add(value);
        }
        double[] weights = new double[parsed.size()];
        for (int i = 0; i < weights.length; i++) {
            weights[i] = parsed.get(i);
        }
        return weights;
    }

    /**
     * Builds the per-hit weight list: body hits followed by the chain hits.
     *
     * <p>Custom body weights replace the default {@code hitCount} weights of {@code 1.0} and are kept
     * <b>unscaled</b> so their relative scale against the chain weights is preserved.
     *
     * @throws IllegalArgumentException on negative chain counts, invalid custom weights, or
     *         {@code hitCount <= 0} when no custom body weights are supplied
     */
    public static double[] buildHitWeights(int hitCount, double[] customBodyWeights, int superChain, int bigChain,
            int midChain, int smallChain) {
        if (superChain < 0 || bigChain < 0 || midChain < 0 || smallChain < 0) {
            throw new IllegalArgumentException("chain counts must not be negative");
        }
        double[] body;
        if (customBodyWeights != null && customBodyWeights.length > 0) {
            validateWeights(customBodyWeights, "customBodyWeights");
            body = customBodyWeights.clone();
        } else {
            if (hitCount <= 0) {
                throw new IllegalArgumentException(
                        "hitCount must be positive when no custom weights are given: " + hitCount);
            }
            body = new double[hitCount];
            Arrays.fill(body, 1.0);
        }
        double[] weights = new double[body.length + superChain + bigChain + midChain + smallChain];
        System.arraycopy(body, 0, weights, 0, body.length);
        int cursor = body.length;
        cursor = appendChain(weights, cursor, superChain, 0.5);
        cursor = appendChain(weights, cursor, bigChain, 0.25);
        cursor = appendChain(weights, cursor, midChain, 0.12);
        appendChain(weights, cursor, smallChain, 0.06);
        return weights;
    }

    private static int appendChain(double[] target, int cursor, int count, double weight) {
        for (int i = 0; i < count; i++) {
            target[cursor++] = weight;
        }
        return cursor;
    }

    /**
     * Repeats {@code weights} {@code bodyCount} times (multi-body arithmetic averaging).
     *
     * @throws IllegalArgumentException on empty / invalid weights or {@code bodyCount < 1}
     */
    public static double[] repeatForBodies(double[] weights, int bodyCount) {
        validateWeights(weights, "weights");
        if (bodyCount < 1) {
            throw new IllegalArgumentException("bodyCount must be positive: " + bodyCount);
        }
        double[] repeated = new double[weights.length * bodyCount];
        for (int b = 0; b < bodyCount; b++) {
            System.arraycopy(weights, 0, repeated, b * weights.length, weights.length);
        }
        return repeated;
    }

    /**
     * Analytical variance {@code (0.01 / 3) * sum(w_i^2) / (sum w_i)^2}.
     *
     * @throws IllegalArgumentException on empty / invalid weights
     */
    public static double analyticalVariance(double[] weights) {
        validateWeights(weights, "weights");
        double sum = 0.0;
        double sumSq = 0.0;
        for (double w : weights) {
            sum += w;
            sumSq += w * w;
        }
        return (0.01 / 3.0) * sumSq / (sum * sum);
    }

    // ------------------------------------------------------------------
    // Public evaluation API
    // ------------------------------------------------------------------

    /**
     * Survival probability {@code S(up) = P(UP > up)}.
     *
     * @throws IllegalArgumentException on invalid weights or non-finite {@code up}
     */
    public static double upProb(double[] weights, double up) {
        validateWeights(weights, "weights");
        requireFinite(up, "up");
        if (up <= -HALF_RANGE) {
            return 1.0;
        }
        if (up >= HALF_RANGE) {
            return 0.0;
        }
        ExactContext exact = ExactContext.tryBuild(weights);
        if (exact != null && exact.healthyOnProbes()) {
            Double value = exact.trySurvival(up);
            if (value != null) {
                return value;
            }
        }
        return new CharacteristicContext(weights).survival(up);
    }

    /**
     * Probability density {@code f(up)} of the float distribution.
     *
     * @throws IllegalArgumentException on invalid weights or non-finite {@code up}
     */
    public static double upPdf(double[] weights, double up) {
        validateWeights(weights, "weights");
        requireFinite(up, "up");
        if (up <= -HALF_RANGE || up >= HALF_RANGE) {
            return 0.0;
        }
        ExactContext exact = ExactContext.tryBuild(weights);
        if (exact != null && exact.healthyOnProbes()) {
            Double value = exact.tryPdf(up);
            if (value != null) {
                return value;
            }
        }
        return new CharacteristicContext(weights).pdf(up);
    }

    /**
     * Samples the float curve at 200 evenly spaced points.
     */
    public static FloatDistribution computeDistribution(double[] weights) {
        return computeDistribution(weights, 200);
    }

    /**
     * Samples the float curve at {@code samples} evenly spaced points over {@code [-0.1, 0.1]}.
     *
     * <p>Whole-curve consistency: every point is produced by the same tier.
     *
     * @throws IllegalArgumentException on invalid weights or {@code samples < 2}
     */
    public static FloatDistribution computeDistribution(double[] weights, int samples) {
        if (samples < 2) {
            throw new IllegalArgumentException("samples must be at least 2: " + samples);
        }
        validateWeights(weights, "weights");
        double[] ups = new double[samples];
        for (int i = 0; i < samples; i++) {
            ups[i] = -HALF_RANGE + (2.0 * HALF_RANGE) * i / (samples - 1);
        }
        ExactContext exact = ExactContext.tryBuild(weights);
        if (exact != null) {
            FloatDistribution distribution = trySampleCurve(exact, weights, ups);
            if (distribution != null) {
                return distribution;
            }
        }
        FloatDistribution distribution = trySampleCurve(new CharacteristicContext(weights), weights, ups);
        if (distribution == null) {
            throw new IllegalStateException("characteristic solver failed for the whole curve");
        }
        return distribution;
    }

    /**
     * Float deviation reached with the given survival confidence, i.e. solves {@code S(up) = confidence}.
     *
     * @throws IllegalArgumentException on invalid weights or {@code confidence} outside {@code [0, 1]}
     */
    public static double quantileUp(double[] weights, double survivalConfidence) {
        validateWeights(weights, "weights");
        if (!Double.isFinite(survivalConfidence) || survivalConfidence < 0.0 || survivalConfidence > 1.0) {
            throw new IllegalArgumentException(
                    "survivalConfidence must be within [0, 1]: " + survivalConfidence);
        }
        ExactContext exact = ExactContext.tryBuild(weights);
        if (exact != null && exact.healthyOnProbes()) {
            Double quantile = tryQuantile(exact, survivalConfidence);
            if (quantile != null) {
                return quantile;
            }
        }
        Double quantile = tryQuantile(new CharacteristicContext(weights), survivalConfidence);
        if (quantile == null) {
            throw new IllegalStateException("characteristic solver failed while inverting the quantile");
        }
        return quantile;
    }

    /**
     * Evaluates the damage risk summary without a target damage.
     */
    public static DamageRiskSummary evaluateDamageRisk(double[] weights, double basePreAttenuationDamage,
            DoubleUnaryOperator attenuationFn) {
        return evaluateDamageRisk(weights, basePreAttenuationDamage, attenuationFn, null);
    }

    /**
     * Evaluates the damage risk summary of a base (pre-attenuation) damage under the float distribution.
     *
     * @throws IllegalArgumentException on invalid weights, negative / non-finite base damage,
     *         {@code null} attenuation function, or negative / non-finite target damage
     */
    public static DamageRiskSummary evaluateDamageRisk(double[] weights, double basePreAttenuationDamage,
            DoubleUnaryOperator attenuationFn, Double targetDamage) {
        validateWeights(weights, "weights");
        if (!Double.isFinite(basePreAttenuationDamage) || basePreAttenuationDamage < 0.0) {
            throw new IllegalArgumentException("basePreAttenuationDamage must be finite and non-negative: "
                    + basePreAttenuationDamage);
        }
        if (attenuationFn == null) {
            throw new IllegalArgumentException("attenuationFn must not be null");
        }
        if (targetDamage != null && (!Double.isFinite(targetDamage) || targetDamage < 0.0)) {
            throw new IllegalArgumentException("targetDamage must be finite and non-negative: " + targetDamage);
        }
        ExactContext exact = ExactContext.tryBuild(weights);
        if (exact != null && exact.healthyOnProbes()) {
            DamageRiskSummary summary =
                    tryEvaluateDamageRisk(exact, weights, basePreAttenuationDamage, attenuationFn, targetDamage);
            if (summary != null) {
                return summary;
            }
        }
        DamageRiskSummary summary = tryEvaluateDamageRisk(new CharacteristicContext(weights), weights,
                basePreAttenuationDamage, attenuationFn, targetDamage);
        if (summary == null) {
            throw new IllegalStateException("characteristic solver failed while evaluating the damage risk");
        }
        return summary;
    }

    /**
     * Samples the whole curve with a single tier.
     *
     * @return the distribution, or {@code null} when the tier fails on any sample point
     */
    private static FloatDistribution trySampleCurve(SolverContext context, double[] weights, double[] ups) {
        List<FloatPoint> points = new ArrayList<>(ups.length);
        for (double up : ups) {
            Double survival = context.trySurvival(up);
            Double pdf = context.tryPdf(up);
            if (survival == null || pdf == null) {
                return null;
            }
            points.add(new FloatPoint(up, survival, pdf));
        }
        double variance = analyticalVariance(weights);
        return new FloatDistribution(context.tier(), points, variance, Math.sqrt(variance));
    }

    /**
     * Monotonic bisection on {@code S(up) = confidence} with a single tier.
     *
     * @return the quantile, or {@code null} when the tier fails on a bisection probe
     */
    private static Double tryQuantile(SolverContext context, double survivalConfidence) {
        if (survivalConfidence == 1.0) {
            return -HALF_RANGE;
        }
        if (survivalConfidence == 0.0) {
            return HALF_RANGE;
        }
        double low = -HALF_RANGE;
        double high = HALF_RANGE;
        for (int i = 0; i < BISECTION_ITERATIONS; i++) {
            double mid = 0.5 * (low + high);
            Double survival = context.trySurvival(mid);
            if (survival == null) {
                return null;
            }
            if (survival > survivalConfidence) {
                low = mid;
            } else {
                high = mid;
            }
        }
        return 0.5 * (low + high);
    }

    /**
     * Builds the damage risk summary with a single tier for every evaluation.
     *
     * @return the summary, or {@code null} when the tier fails on any evaluated point
     */
    private static DamageRiskSummary tryEvaluateDamageRisk(SolverContext context, double[] weights,
            double basePreAttenuationDamage, DoubleUnaryOperator attenuationFn, Double targetDamage) {
        DoubleUnaryOperator damage = up -> attenuationFn.applyAsDouble(basePreAttenuationDamage * (1.0 + up));

        double minDamage = damage.applyAsDouble(-HALF_RANGE);
        double maxDamage = damage.applyAsDouble(HALF_RANGE);

        double expectedDamage = minDamage;
        double step = (2.0 * HALF_RANGE) / EXPECTATION_INTERVALS;
        double previous = minDamage;
        for (int k = 0; k < EXPECTATION_INTERVALS; k++) {
            double midUp = -HALF_RANGE + (k + 0.5) * step;
            Double survival = context.trySurvival(midUp);
            if (survival == null) {
                return null;
            }
            double next = damage.applyAsDouble(-HALF_RANGE + (k + 1) * step);
            expectedDamage += survival * (next - previous);
            previous = next;
        }

        Double floorUp90 = tryQuantile(context, 0.90);
        Double floorUp95 = tryQuantile(context, 0.95);
        if (floorUp90 == null || floorUp95 == null) {
            return null;
        }
        double floorDamage90 = damage.applyAsDouble(floorUp90);
        double floorDamage95 = damage.applyAsDouble(floorUp95);

        Double reachTargetProbability = null;
        if (targetDamage != null) {
            if (targetDamage > maxDamage) {
                reachTargetProbability = 0.0;
            } else if (targetDamage <= minDamage) {
                reachTargetProbability = 1.0;
            } else {
                double low = -HALF_RANGE;
                double high = HALF_RANGE;
                for (int i = 0; i < BISECTION_ITERATIONS; i++) {
                    double mid = 0.5 * (low + high);
                    if (damage.applyAsDouble(mid) >= targetDamage) {
                        high = mid;
                    } else {
                        low = mid;
                    }
                }
                Double survival = context.trySurvival(high);
                if (survival == null) {
                    return null;
                }
                reachTargetProbability = survival;
            }
        }
        return new DamageRiskSummary(context.tier(), minDamage, maxDamage, expectedDamage, floorUp90, floorDamage90,
                floorUp95, floorDamage95, targetDamage, reachTargetProbability);
    }

    private static void validateWeights(double[] weights, String name) {
        if (weights == null || weights.length == 0) {
            throw new IllegalArgumentException(name + " must not be null or empty");
        }
        for (double w : weights) {
            if (!Double.isFinite(w) || w <= 0.0) {
                throw new IllegalArgumentException(name + " entries must be finite and positive: " + w);
            }
        }
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }

    // ------------------------------------------------------------------
    // Solver contexts
    // ------------------------------------------------------------------

    private interface SolverContext {

        FloatSolverTier tier();

        /**
         * @return survival probability, or {@code null} when the tier could not evaluate this point
         */
        Double trySurvival(double up);

        /**
         * @return density, or {@code null} when the tier could not evaluate this point
         */
        Double tryPdf(double up);

        default double survival(double up) {
            Double value = trySurvival(up);
            if (value == null) {
                throw new IllegalStateException("solver failed at up=" + up);
            }
            return value;
        }

        default double pdf(double up) {
            Double value = tryPdf(up);
            if (value == null) {
                throw new IllegalStateException("solver failed at up=" + up);
            }
            return value;
        }
    }

    /**
     * Tier 1: exact analytical B-spline / polynomial evaluation.
     */
    private static final class ExactContext implements SolverContext {

        private final int hitCount;
        private final double bigK;
        private final double logDenominator;
        private final int[] exponents;
        private final double[] coefficients;

        private ExactContext(int hitCount, double bigK, double logDenominator, int[] exponents,
                double[] coefficients) {
            this.hitCount = hitCount;
            this.bigK = bigK;
            this.logDenominator = logDenominator;
            this.exponents = exponents;
            this.coefficients = coefficients;
        }

        /**
         * @return a ready context, or {@code null} when Tier 1 is not eligible for these weights
         */
        static ExactContext tryBuild(double[] weights) {
            int n = weights.length;
            double maxWeight = 0.0;
            for (double w : weights) {
                maxWeight = Math.max(maxWeight, w);
            }
            double[] normalized = new double[n];
            for (int i = 0; i < n; i++) {
                normalized[i] = weights[i] / maxWeight;
            }

            long[] integers = rationalize(normalized, PRIMARY_DENOMINATOR_CAP);
            if (integers == null || !withinBudget(integers)) {
                integers = rationalizeFallback(normalized);
            }
            if (integers == null || !withinBudget(integers)) {
                return null;
            }

            long bigKLong = 0L;
            for (long k : integers) {
                bigKLong += k;
            }
            long maxExponent = bigKLong / 2L;

            double logDenominator = 0.0;
            for (int j = 1; j <= n; j++) {
                logDenominator += Math.log(j);
            }
            for (long k : integers) {
                logDenominator += Math.log(k);
            }

            int[] exponents = {0};
            double[] coefficients = {1.0};
            for (long k : integers) {
                if (k > maxExponent) {
                    // The shifted contribution lies entirely outside the retained window.
                    continue;
                }
                int shift = (int) k;
                int surviving = 0;
                while (surviving < exponents.length && (long) exponents[surviving] + shift <= maxExponent) {
                    surviving++;
                }
                int capacity = exponents.length + surviving;
                int[] mergedExponents = new int[capacity];
                double[] mergedCoefficients = new double[capacity];
                int out = 0;
                int i = 0;
                int j = 0;
                while (i < exponents.length || j < surviving) {
                    int left = i < exponents.length ? exponents[i] : Integer.MAX_VALUE;
                    int right = j < surviving ? exponents[j] + shift : Integer.MAX_VALUE;
                    if (left < right) {
                        mergedExponents[out] = left;
                        mergedCoefficients[out] = coefficients[i];
                        i++;
                    } else if (right < left) {
                        mergedExponents[out] = right;
                        mergedCoefficients[out] = -coefficients[j];
                        j++;
                    } else {
                        mergedExponents[out] = left;
                        mergedCoefficients[out] = coefficients[i] - coefficients[j];
                        i++;
                        j++;
                    }
                    out++;
                }
                int count = 0;
                int[] nextExponents = new int[out];
                double[] nextCoefficients = new double[out];
                for (int idx = 0; idx < out; idx++) {
                    double coefficient = mergedCoefficients[idx];
                    if (!Double.isFinite(coefficient)) {
                        return null;
                    }
                    if (coefficient == 0.0) {
                        continue;
                    }
                    nextExponents[count] = mergedExponents[idx];
                    nextCoefficients[count] = coefficient;
                    count++;
                }
                if (count == 0 || count > MAX_TERM_COUNT) {
                    return null;
                }
                exponents = count == out ? nextExponents : Arrays.copyOf(nextExponents, count);
                coefficients = count == out ? nextCoefficients : Arrays.copyOf(nextCoefficients, count);
            }
            return new ExactContext(n, (double) bigKLong, logDenominator, exponents, coefficients);
        }

        private static boolean withinBudget(long[] integers) {
            long bigK = 0L;
            for (long k : integers) {
                if (k <= 0L) {
                    return false;
                }
                bigK += k;
                if (bigK > MAX_KN_PRODUCT) {
                    return false;
                }
            }
            return bigK <= MAX_KN_PRODUCT / integers.length;
        }

        boolean healthyOnProbes() {
            for (double probe : PROBE_POINTS) {
                if (trySurvival(probe) == null || tryPdf(probe) == null) {
                    return false;
                }
            }
            return true;
        }

        @Override
        public FloatSolverTier tier() {
            return FloatSolverTier.EXACT_SPLINE;
        }

        @Override
        public Double trySurvival(double up) {
            if (up <= -HALF_RANGE) {
                return 1.0;
            }
            if (up >= HALF_RANGE) {
                return 0.0;
            }
            Double value = evaluate(xOf(Math.abs(up)), true);
            if (value == null) {
                return null;
            }
            double result = up < 0.0 ? 1.0 - value : value;
            return BattleMath.clamp(result, 0.0, 1.0);
        }

        @Override
        public Double tryPdf(double up) {
            if (up <= -HALF_RANGE || up >= HALF_RANGE) {
                return 0.0;
            }
            Double value = evaluate(xOf(Math.abs(up)), false);
            return value == null ? null : Math.max(0.0, value);
        }

        private double xOf(double absUp) {
            return 0.5 * bigK * (1.0 - 10.0 * absUp);
        }

        /**
         * Log-domain evaluation of {@code sum_{q < x} c_q * (x - q)^p} scaled by the normalization.
         *
         * @return the clamped value, or {@code null} when the cancellation condition number or a sanity
         *         check fails
         */
        private Double evaluate(double x, boolean survival) {
            int exponentPower = survival ? hitCount : hitCount - 1;
            double logPrefix = survival ? 0.0 : Math.log(5.0 * hitCount * bigK);
            double maxLog = Double.NEGATIVE_INFINITY;
            double[] logs = null;
            int count = 0;
            for (int i = 0; i < exponents.length; i++) {
                double coefficient = coefficients[i];
                if (coefficient == 0.0) {
                    continue;
                }
                double delta = x - exponents[i];
                if (!(delta > 0.0)) {
                    continue;
                }
                double logTerm = logPrefix + Math.log(Math.abs(coefficient));
                if (exponentPower > 0) {
                    logTerm += exponentPower * Math.log(delta);
                }
                logTerm -= logDenominator;
                if (logs == null) {
                    logs = new double[exponents.length];
                }
                logs[count++] = logTerm;
                if (logTerm > maxLog) {
                    maxLog = logTerm;
                }
            }
            if (count == 0 || maxLog == Double.NEGATIVE_INFINITY) {
                return 0.0;
            }
            double signedSum = 0.0;
            double absSum = 0.0;
            int cursor = 0;
            for (int i = 0; i < exponents.length && cursor < count; i++) {
                double coefficient = coefficients[i];
                if (coefficient == 0.0) {
                    continue;
                }
                double delta = x - exponents[i];
                if (!(delta > 0.0)) {
                    continue;
                }
                double scaled = Math.exp(logs[cursor++] - maxLog);
                signedSum += Math.signum(coefficient) * scaled;
                absSum += scaled;
            }
            if (!Double.isFinite(signedSum) || !Double.isFinite(absSum) || absSum <= 0.0) {
                return null;
            }
            double condition = absSum / Math.abs(signedSum);
            if (!Double.isFinite(condition) || condition > MAX_CONDITION) {
                return null;
            }
            double result = signedSum * Math.exp(maxLog);
            if (!Double.isFinite(result)) {
                return null;
            }
            if (survival) {
                if (result < -SANITY_TOLERANCE || result > 1.0 + SANITY_TOLERANCE) {
                    return null;
                }
                return BattleMath.clamp(result, 0.0, 1.0);
            }
            if (result < -SANITY_TOLERANCE) {
                return null;
            }
            return Math.max(0.0, result);
        }
    }

    // ------------------------------------------------------------------
    // Rationalization helpers
    // ------------------------------------------------------------------

    private static long[] rationalize(double[] normalized, int denominatorCap) {
        int n = normalized.length;
        long[] numerators = new long[n];
        long[] denominators = new long[n];
        for (int i = 0; i < n; i++) {
            long[] fraction = toFraction(normalized[i], denominatorCap);
            if (fraction == null) {
                return null;
            }
            numerators[i] = fraction[0];
            denominators[i] = fraction[1];
        }
        long lcm = 1L;
        for (long denominator : denominators) {
            try {
                lcm = Math.multiplyExact(lcm / gcd(lcm, denominator), denominator);
            } catch (ArithmeticException ex) {
                return null;
            }
            if (lcm > MAX_KN_PRODUCT) {
                return null;
            }
        }
        long[] integers = new long[n];
        for (int i = 0; i < n; i++) {
            long scale = lcm / denominators[i];
            try {
                integers[i] = Math.multiplyExact(numerators[i], scale);
            } catch (ArithmeticException ex) {
                return null;
            }
            if (integers[i] <= 0L) {
                return null;
            }
        }
        return reduce(integers);
    }

    private static long[] rationalizeFallback(double[] normalized) {
        int n = normalized.length;
        long[] integers = new long[n];
        for (int i = 0; i < n; i++) {
            double scaled = normalized[i] * FALLBACK_RATIONAL_SCALE;
            if (!Double.isFinite(scaled) || scaled > 1e15) {
                return null;
            }
            integers[i] = Math.max(1L, Math.round(scaled));
        }
        return reduce(integers);
    }

    private static long[] reduce(long[] integers) {
        long gcd = 0L;
        for (long value : integers) {
            gcd = gcd(gcd, value);
        }
        if (gcd <= 1L) {
            return integers;
        }
        long[] reduced = new long[integers.length];
        for (int i = 0; i < integers.length; i++) {
            reduced[i] = integers[i] / gcd;
        }
        return reduced;
    }

    private static long gcd(long a, long b) {
        long x = Math.abs(a);
        long y = Math.abs(b);
        while (y != 0L) {
            long t = x % y;
            x = y;
            y = t;
        }
        return x;
    }

    /**
     * Continued-fraction rationalization with a denominator cap.
     *
     * @return {@code {numerator, denominator}}, or {@code null} when no convergent inside the cap
     *         matches the requested tolerance
     */
    private static long[] toFraction(double value, int denominatorCap) {
        if (!Double.isFinite(value) || value <= 0.0) {
            return null;
        }
        long previousNumerator = 0L; // p(-2)
        long previousDenominator = 1L; // q(-2)
        long numerator = 1L; // p(-1)
        long denominator = 0L; // q(-1)
        double remainder = value;
        for (int i = 0; i < 64; i++) {
            long integerPart = (long) Math.floor(remainder);
            long nextNumerator;
            long nextDenominator;
            try {
                nextNumerator = Math.addExact(Math.multiplyExact(integerPart, numerator), previousNumerator);
                nextDenominator = Math.addExact(Math.multiplyExact(integerPart, denominator), previousDenominator);
            } catch (ArithmeticException ex) {
                return null;
            }
            if (nextDenominator > denominatorCap || nextDenominator <= 0L) {
                return null;
            }
            previousNumerator = numerator;
            previousDenominator = denominator;
            numerator = nextNumerator;
            denominator = nextDenominator;
            if (numerator > 0L && denominator > 0L) {
                double approximation = (double) numerator / denominator;
                if (Math.abs(approximation - value) <= PRIMARY_TOLERANCE * Math.max(1.0, value)) {
                    return new long[]{numerator, denominator};
                }
            }
            double fractionPart = remainder - integerPart;
            if (fractionPart <= 1e-12) {
                return null;
            }
            remainder = 1.0 / fractionPart;
            if (!Double.isFinite(remainder)) {
                return null;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Tier 2: characteristic function composite Simpson
    // ------------------------------------------------------------------

    private static final class CharacteristicContext implements SolverContext {

        private final double[] normalizedWeights;
        private final double stepSize;
        private final double[] phi;
        private final int lastIndex;
        private final double stdDev;

        CharacteristicContext(double[] weights) {
            int n = weights.length;
            double sum = 0.0;
            for (double w : weights) {
                sum += w;
            }
            this.normalizedWeights = new double[n];
            double minScaled = Double.POSITIVE_INFINITY;
            double sumSquares = 0.0;
            for (int i = 0; i < n; i++) {
                this.normalizedWeights[i] = weights[i] / sum;
                minScaled = Math.min(minScaled, HALF_RANGE * this.normalizedWeights[i]);
                sumSquares += this.normalizedWeights[i] * this.normalizedWeights[i];
            }
            this.stdDev = Math.sqrt((0.01 / 3.0) * sumSquares);
            double candidate = 4.0 * Math.PI / minScaled;
            double tMax = Math.min(Math.max(300.0, candidate), 1e5);
            int required = (int) Math.ceil(tMax / MAX_SIMPSON_STEP);
            int steps = Math.max(MIN_SIMPSON_STEPS, Math.min(MAX_SIMPSON_STEPS, required));
            if (steps % 2 != 0) {
                steps++;
            }
            steps = Math.min(steps, MAX_SIMPSON_STEPS);
            this.stepSize = tMax / steps;
            this.phi = new double[steps + 1];
            double logThreshold = Math.log(ENVELOPE_STOP_THRESHOLD);
            int last = steps;
            for (int k = 0; k <= steps; k++) {
                double t = k * this.stepSize;
                this.phi[k] = characteristic(normalizedWeights, t);
                if (k > 0 && k % 2 == 0 && logEnvelope(normalizedWeights, t) < logThreshold) {
                    last = k;
                    break;
                }
            }
            this.lastIndex = last;
        }

        @Override
        public FloatSolverTier tier() {
            return FloatSolverTier.CHARACTERISTIC_SIMPSON;
        }

        @Override
        public Double trySurvival(double up) {
            if (up <= -HALF_RANGE) {
                return 1.0;
            }
            if (up >= HALF_RANGE) {
                return 0.0;
            }
            return BattleMath.clamp(0.5 - simpson(up) / Math.PI, 0.0, 1.0);
        }

        @Override
        public Double tryPdf(double up) {
            double absUp = Math.abs(up);
            if (absUp >= HALF_RANGE) {
                return 0.0;
            }
            double epsilon = Math.min(1e-5, 1e-3 * stdDev);
            epsilon = Math.min(epsilon, HALF_RANGE - absUp);
            if (!(epsilon > 0.0)) {
                return 0.0;
            }
            if (absUp == 0.0) {
                double survivalPlus = rawSurvival(epsilon);
                return Math.max(0.0, (1.0 - 2.0 * survivalPlus) / (2.0 * epsilon));
            }
            double left = rawSurvival(absUp - epsilon);
            double right = rawSurvival(absUp + epsilon);
            return Math.max(0.0, (left - right) / (2.0 * epsilon));
        }

        private double rawSurvival(double up) {
            return BattleMath.clamp(0.5 - simpson(up) / Math.PI, 0.0, 1.0);
        }

        /**
         * Composite Simpson integral of {@code sin(up * t) / t * phi(t)} over {@code [0, t_end]}.
         *
         * <p>{@code sin(up * k * h)} is produced by the angle-addition recurrence and re-anchored with an
         * exact {@code Math.sin} every 1024 steps, which keeps the inner loop free of transcendental
         * calls without accumulating drift.
         */
        private double simpson(double up) {
            int n = lastIndex;
            double h = stepSize;
            double theta = up * h;
            double sinTheta = Math.sin(theta);
            double cosTheta = Math.cos(theta);
            double sinValue = sinTheta;
            double cosValue = cosTheta;
            double sum = up;
            for (int k = 1; k <= n; k++) {
                if (k > 1 && (k & 1023) == 1) {
                    double angle = k * theta;
                    sinValue = Math.sin(angle);
                    cosValue = Math.cos(angle);
                }
                double g = sinValue / (k * h) * phi[k];
                double coefficient = (k == n) ? 1.0 : ((k % 2 == 1) ? 4.0 : 2.0);
                sum += coefficient * g;
                double nextSin = sinValue * cosTheta + cosValue * sinTheta;
                double nextCos = cosValue * cosTheta - sinValue * sinTheta;
                sinValue = nextSin;
                cosValue = nextCos;
            }
            return sum * h / 3.0;
        }
    }

    private static double characteristic(double[] normalizedWeights, double t) {
        double product = 1.0;
        for (double w : normalizedWeights) {
            product *= sinc(HALF_RANGE * w * t);
        }
        return product;
    }

    private static double logEnvelope(double[] normalizedWeights, double t) {
        double logSum = 0.0;
        for (double w : normalizedWeights) {
            double u = HALF_RANGE * w * t;
            if (u > 1.0) {
                logSum -= Math.log(u);
            }
        }
        return logSum;
    }

    private static double sinc(double u) {
        if (Math.abs(u) < 1e-12) {
            return 1.0;
        }
        return Math.sin(u) / u;
    }
}
