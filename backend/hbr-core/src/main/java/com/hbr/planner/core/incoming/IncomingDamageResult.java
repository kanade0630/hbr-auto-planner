package com.hbr.planner.core.incoming;

/**
 * Immutable result of the incoming damage calculator.
 *
 * @param biasValue     我方加权体精白值
 * @param delta         敌我属性差 Δ = enemyBorder - biasValue
 * @param skillPower    四段插值后的敌方技能强度
 * @param preTaxDmg     税前伤害
 * @param defMultiplier 加防乘区
 * @param avgDmg        均伤
 * @param minDmg        浮动下限 (0.9 × avgDmg)
 * @param maxDmg        浮动上限 (1.1 × avgDmg)
 */
public record IncomingDamageResult(double biasValue, double delta, double skillPower, double preTaxDmg,
        double defMultiplier, double avgDmg, double minDmg, double maxDmg) {

    /**
     * Whether the current DP survives this hit.
     *
     * @param useMaxRoll compare against the upper roll bound instead of the average
     * @throws IllegalArgumentException if {@code currentDp} is negative or non-finite
     */
    public boolean survivesShield(double currentDp, boolean useMaxRoll) {
        requireNonNegativeFinite(currentDp, "currentDp");
        return currentDp > (useMaxRoll ? maxDmg : avgDmg);
    }

    /**
     * Conservative EHP survival check: the hit is survived when the current HP is positive and
     * {@code currentDp + currentHp} strictly exceeds the incoming damage.
     *
     * @param useMaxRoll compare against the upper roll bound instead of the average
     * @throws IllegalArgumentException if {@code currentDp} or {@code currentHp} is negative or non-finite
     */
    public boolean survivesFatal(double currentDp, double currentHp, boolean useMaxRoll) {
        requireNonNegativeFinite(currentDp, "currentDp");
        requireNonNegativeFinite(currentHp, "currentHp");
        return currentHp > 0.0 && (currentDp + currentHp) > (useMaxRoll ? maxDmg : avgDmg);
    }

    private static void requireNonNegativeFinite(double value, String name) {
        if (!Double.isFinite(value) || value < 0.0) {
            throw new IllegalArgumentException(name + " must be finite and non-negative: " + value);
        }
    }
}
