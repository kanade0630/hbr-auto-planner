package com.hbr.planner.core.hit;

import java.util.ArrayList;
import java.util.List;

/**
 * Weighted break simulation: walks every hit of a skill in strict order (body hits, then super, big,
 * mid and small chain hits) and accumulates the enemy break rate hit by hit.
 *
 * <p>Each hit is credited with the break rate that was already active <em>before</em> its own increment,
 * which reproduces the {@code dmg calc.xlsx} behaviour documented in {@code 加权破坏计算逻辑.md}.
 */
public final class WeightedBreakCalculator {

    /** Body hit damage share used when no per-hit distribution is supplied. */
    private static final double DEFAULT_BODY_MULTIPLIER = 0.05;

    private static final double NECKLACE_BONUS = 0.1;

    private static final double EARRING_MIN_BONUS = 0.05;

    private static final double EARRING_MAX_BONUS = 0.15;

    private static final int EARRING_FULL_HIT_COUNT = 10;

    private static final double PERCENT_DIVISOR = 100.0;

    private WeightedBreakCalculator() {
    }

    /**
     * Break earring bonus: {@code 5%} for a single hit, linearly growing to {@code 15%} at 10 hits and
     * capped at {@code 15%} beyond.
     */
    public static double earringBonus(int origHits, boolean earringEnabled) {
        if (!earringEnabled || origHits <= 0) {
            return 0.0;
        }
        if (origHits >= EARRING_FULL_HIT_COUNT) {
            return EARRING_MAX_BONUS;
        }
        return EARRING_MIN_BONUS + (origHits - 1) * ((EARRING_MAX_BONUS - EARRING_MIN_BONUS) / 9.0);
    }

    /**
     * Break earring bonus rounded half up to three decimals, matching the per-hit columns of the source
     * spreadsheet.
     */
    public static double earringBonusRounded(int origHits, boolean earringEnabled) {
        return Math.round(earringBonus(origHits, earringEnabled) * 1000.0) / 1000.0;
    }

    /**
     * Runs the full weighted break simulation.
     *
     * @throws IllegalArgumentException if {@code input} is {@code null}
     */
    public static WeightedBreakResult calculate(WeightedBreakInput input) {
        if (input == null) {
            throw new IllegalArgumentException("input must not be null");
        }
        if (input.origHits() <= 0) {
            return new WeightedBreakResult(0.0, 0.0, 0.0, 0.0, 0.0, List.of(), 0.0, 0.0, input.initDr(), 0.0, 0.0);
        }

        int origHits = input.origHits();
        double bonus = earringBonus(origHits, input.earring());
        double bonusRounded = earringBonusRounded(origHits, input.earring());
        double necklaceBonus = input.necklace() ? NECKLACE_BONUS : 0.0;
        double drMultiplierSummary = 1.0 + bonus + necklaceBonus + input.otherDr();
        double drMultiplierPerHit = 1.0 + bonusRounded + necklaceBonus + input.otherDr();
        double totalChainMult = BreakHitType.SUPER_CHAIN.chainMultiplier() * input.superChain()
                + BreakHitType.BIG_CHAIN.chainMultiplier() * input.bigChain()
                + BreakHitType.MID_CHAIN.chainMultiplier() * input.midChain()
                + BreakHitType.SMALL_CHAIN.chainMultiplier() * input.smallChain();
        double enemyDr = input.enemyDrPercent() / PERCENT_DIVISOR;

        double[] dists = input.dists();
        Double maxDr = input.maxDr();
        HitWalk walk = new HitWalk(
                input.initDr(),
                maxDr,
                origHits + input.superChain() + input.bigChain() + input.midChain() + input.smallChain());

        for (int bodyIndex = 0; bodyIndex < origHits; bodyIndex++) {
            double multiplier = dists != null && bodyIndex < dists.length
                    ? dists[bodyIndex]
                    : DEFAULT_BODY_MULTIPLIER;
            double drInc = input.skillDr() / origHits * enemyDr * drMultiplierPerHit;
            walk.settle(BreakHitType.BODY, multiplier, drInc);
        }
        walk.settleChain(BreakHitType.SUPER_CHAIN, input.superChain(), input.skillDr(), enemyDr, drMultiplierPerHit);
        walk.settleChain(BreakHitType.BIG_CHAIN, input.bigChain(), input.skillDr(), enemyDr, drMultiplierPerHit);
        walk.settleChain(BreakHitType.MID_CHAIN, input.midChain(), input.skillDr(), enemyDr, drMultiplierPerHit);
        walk.settleChain(BreakHitType.SMALL_CHAIN, input.smallChain(), input.skillDr(), enemyDr, drMultiplierPerHit);

        List<BreakHitDetail> hitDetails = walk.hitDetails();
        double weightedBreak = walk.weightedBreak();
        double theoreticalDrInc = input.skillDr() * (1.0 + totalChainMult) * drMultiplierSummary;
        double theoreticalBreakInc = theoreticalDrInc * enemyDr;
        double actualFinalDr = maxDr != null
                ? Math.min(maxDr, input.initDr() + theoreticalBreakInc)
                : input.initDr() + theoreticalBreakInc;
        double averageDr = weightedBreak / (1.0 + totalChainMult);
        return new WeightedBreakResult(
                bonus,
                bonusRounded,
                drMultiplierSummary,
                drMultiplierPerHit,
                totalChainMult,
                hitDetails,
                theoreticalDrInc,
                theoreticalBreakInc,
                actualFinalDr,
                weightedBreak,
                averageDr);
    }

    /**
     * Convenience accessor returning only the weighted break of the simulation.
     *
     * @throws IllegalArgumentException if {@code input} is {@code null}
     */
    public static double calculateWeightedBreak(WeightedBreakInput input) {
        return calculate(input).weightedBreak();
    }

    /**
     * Mutable cursor walking the hits of a skill in resolution order.
     */
    private static final class HitWalk {

        private final List<BreakHitDetail> hitDetails;
        private final Double maxDr;
        private int hitIndex = 1;
        private double cumDr;
        private double weightedBreak;

        private HitWalk(double initDr, Double maxDr, int capacity) {
            this.cumDr = initDr;
            this.maxDr = maxDr;
            this.hitDetails = new ArrayList<>(capacity);
        }

        private void settle(BreakHitType hitType, double multiplier, double drInc) {
            double cumDrBefore = cumDr;
            double weightedDamage = cumDrBefore * multiplier;
            double uncapped = cumDrBefore + drInc;
            double cumDrAfter = maxDr != null ? Math.min(maxDr, uncapped) : uncapped;
            hitDetails.add(new BreakHitDetail(
                    hitIndex, hitType, multiplier, drInc, weightedDamage, cumDrBefore, cumDrAfter));
            hitIndex++;
            weightedBreak += weightedDamage;
            cumDr = cumDrAfter;
        }

        private void settleChain(
                BreakHitType hitType, int count, double skillDr, double enemyDr, double drMultiplierPerHit) {
            double multiplier = hitType.chainMultiplier();
            double drInc = skillDr * multiplier * enemyDr * drMultiplierPerHit;
            for (int chain = 0; chain < count; chain++) {
                settle(hitType, multiplier, drInc);
            }
        }

        private List<BreakHitDetail> hitDetails() {
            return hitDetails;
        }

        private double weightedBreak() {
            return weightedBreak;
        }
    }
}
