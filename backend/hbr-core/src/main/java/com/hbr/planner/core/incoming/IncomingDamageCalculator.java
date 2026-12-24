package com.hbr.planner.core.incoming;

/**
 * Pure incoming damage calculator implementing {@code 受击伤害计算逻辑.md}.
 */
public final class IncomingDamageCalculator {

    private static final double MARK_MULTIPLIER = 0.9;

    private static final double NECKLACE_MULTIPLIER = 0.9;

    private static final double MIN_ROLL_FACTOR = 0.9;

    private static final double MAX_ROLL_FACTOR = 1.1;

    private IncomingDamageCalculator() {
    }

    /**
     * Calculates the incoming damage of a single enemy skill hit.
     *
     * @throws IllegalArgumentException if {@code request} is {@code null}
     */
    public static IncomingDamageResult calculate(IncomingDamageRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("request must not be null");
        }
        double biasValue = request.biasType().computeBias(request.vit(), request.spr());
        double delta = request.enemyBorder() - biasValue;
        double skillPower = skillPower(delta, request.skillMin(), request.skillMax(), request.skillDiff());
        double preTaxDmg = skillPower * request.enemyPerc();
        double defMultiplier = defMultiplier(request);
        double avgDmg = preTaxDmg * defMultiplier;
        return new IncomingDamageResult(biasValue, delta, skillPower, preTaxDmg, defMultiplier, avgDmg,
                MIN_ROLL_FACTOR * avgDmg, MAX_ROLL_FACTOR * avgDmg);
    }

    /**
     * Four-segment piecewise linear skill power interpolation.
     *
     * <p>With {@code skillDiff == 0} the first two branches already cover every {@code delta}
     * ({@code delta >= 0 -> skillMax}, {@code delta < 0 -> 1.0}), so no division by zero occurs.
     */
    private static double skillPower(double delta, double skillMin, double skillMax, double skillDiff) {
        if (delta >= skillDiff) {
            return skillMax;
        }
        if (delta < -skillDiff) {
            return 1.0;
        }
        if (delta >= 0.0) {
            return skillMin + (skillMax - skillMin) * (delta / skillDiff);
        }
        return skillMin + (skillMin - 1.0) * (delta / skillDiff);
    }

    /**
     * Multiplicative defense-up zone.
     */
    private static double defMultiplier(IncomingDamageRequest request) {
        double multiplier = 1.0;
        if (request.mark()) {
            multiplier *= MARK_MULTIPLIER;
        }
        if (request.necklace()) {
            multiplier *= NECKLACE_MULTIPLIER;
        }
        if (request.passiveDefPercent() > 0.0) {
            multiplier *= 1.0 - request.passiveDefPercent() / 100.0;
        }
        for (double percent : request.extraDefUpPercents()) {
            if (percent > 0.0) {
                multiplier *= 1.0 - percent / 100.0;
            }
        }
        return multiplier;
    }

    /**
     * @see IncomingDamageResult#survivesShield(double, boolean)
     */
    public static boolean survivesShield(IncomingDamageResult result, double currentDp, boolean useMaxRoll) {
        if (result == null) {
            throw new IllegalArgumentException("result must not be null");
        }
        return result.survivesShield(currentDp, useMaxRoll);
    }

    /**
     * @see IncomingDamageResult#survivesFatal(double, double, boolean)
     */
    public static boolean survivesFatal(IncomingDamageResult result, double currentDp, double currentHp,
            boolean useMaxRoll) {
        if (result == null) {
            throw new IllegalArgumentException("result must not be null");
        }
        return result.survivesFatal(currentDp, currentHp, useMaxRoll);
    }
}
