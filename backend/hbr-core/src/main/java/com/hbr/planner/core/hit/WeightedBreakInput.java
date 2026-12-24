package com.hbr.planner.core.hit;

import java.util.Arrays;
import java.util.Objects;

/**
 * Input of the weighted break simulation.
 *
 * @param enemyDrPercent enemy break-rate absorption coefficient, in percent points (divided by 100 inside)
 * @param maxDr          enemy break-rate cap, or {@code null} for uncapped
 * @param initDr         break rate the enemy already has before the skill
 * @param skillDr        total break coefficient of the skill
 * @param origHits       number of body hits; {@code <= 0} yields an empty result
 * @param superChain     number of super chain hits ({@code 50%})
 * @param bigChain       number of big chain hits ({@code 25%})
 * @param midChain       number of mid chain hits ({@code 12%})
 * @param smallChain     number of small chain hits ({@code 6%})
 * @param otherDr        extra break-rate bonus from passives / accessories
 * @param earring        break earring toggle ({@code 5%} ~ {@code 15%})
 * @param necklace       star necklace toggle (fixed {@code +10%})
 * @param dists          damage share of every body hit, or {@code null} to fall back to {@code 0.05}
 */
public record WeightedBreakInput(
        double enemyDrPercent,
        Double maxDr,
        double initDr,
        double skillDr,
        int origHits,
        int superChain,
        int bigChain,
        int midChain,
        int smallChain,
        double otherDr,
        boolean earring,
        boolean necklace,
        double[] dists) {

    public WeightedBreakInput {
        HitValidation.requireNonNegativeFinite("enemyDrPercent", enemyDrPercent);
        HitValidation.requireNonNegativeFinite("initDr", initDr);
        HitValidation.requireNonNegativeFinite("skillDr", skillDr);
        HitValidation.requireNonNegative("superChain", superChain);
        HitValidation.requireNonNegative("bigChain", bigChain);
        HitValidation.requireNonNegative("midChain", midChain);
        HitValidation.requireNonNegative("smallChain", smallChain);
        HitValidation.requireFinite("otherDr", otherDr);
        if (maxDr != null) {
            HitValidation.requirePositiveFinite("maxDr", maxDr);
        }
        dists = dists == null ? null : HitValidation.cloneNonNegative("dists", dists);
    }

    @Override
    public double[] dists() {
        return dists == null ? null : dists.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof WeightedBreakInput that)) {
            return false;
        }
        return Double.compare(enemyDrPercent, that.enemyDrPercent) == 0
                && Objects.equals(maxDr, that.maxDr)
                && Double.compare(initDr, that.initDr) == 0
                && Double.compare(skillDr, that.skillDr) == 0
                && origHits == that.origHits
                && superChain == that.superChain
                && bigChain == that.bigChain
                && midChain == that.midChain
                && smallChain == that.smallChain
                && Double.compare(otherDr, that.otherDr) == 0
                && earring == that.earring
                && necklace == that.necklace
                && Arrays.equals(dists, that.dists);
    }

    @Override
    public int hashCode() {
        int result = Double.hashCode(enemyDrPercent);
        result = 31 * result + (maxDr == null ? 0 : Double.hashCode(maxDr));
        result = 31 * result + Double.hashCode(initDr);
        result = 31 * result + Double.hashCode(skillDr);
        result = 31 * result + origHits;
        result = 31 * result + superChain;
        result = 31 * result + bigChain;
        result = 31 * result + midChain;
        result = 31 * result + smallChain;
        result = 31 * result + Double.hashCode(otherDr);
        result = 31 * result + Boolean.hashCode(earring);
        result = 31 * result + Boolean.hashCode(necklace);
        result = 31 * result + Arrays.hashCode(dists);
        return result;
    }

    @Override
    public String toString() {
        return "WeightedBreakInput[enemyDrPercent=" + enemyDrPercent
                + ", maxDr=" + maxDr
                + ", initDr=" + initDr
                + ", skillDr=" + skillDr
                + ", origHits=" + origHits
                + ", superChain=" + superChain
                + ", bigChain=" + bigChain
                + ", midChain=" + midChain
                + ", smallChain=" + smallChain
                + ", otherDr=" + otherDr
                + ", earring=" + earring
                + ", necklace=" + necklace
                + ", dists=" + Arrays.toString(dists)
                + ']';
    }
}
