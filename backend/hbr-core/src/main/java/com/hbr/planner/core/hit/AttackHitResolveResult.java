package com.hbr.planner.core.hit;

import com.hbr.planner.core.od.OverdriveActionResult;
import java.util.Arrays;
import java.util.List;

/**
 * Output of the unified per-hit attack resolution.
 *
 * @param hits                        resolved hits in resolution order
 * @param totalDpDamage               summed DP damage
 * @param totalHpDamage               summed HP damage
 * @param totalPreAttenuationDamage   total damage before attenuation
 * @param totalPostAttenuationDamage  total damage after attenuation
 * @param remainingDp                 enemy DP left after the skill
 * @param remainingHp                 enemy HP left after the skill
 * @param dpBroken                    whether this skill depleted the DP pool
 * @param breakHitIndex               one-based index of the breaking hit, {@code -1} when no break happened
 * @param finalBreakRate              break rate after the skill
 * @param odResult                    OverDrive production of the skill
 * @param effectiveHitWeights         per-hit damage weights normalised to {@code 1.0}
 */
public record AttackHitResolveResult(
        List<ResolvedHit> hits,
        double totalDpDamage,
        double totalHpDamage,
        double totalPreAttenuationDamage,
        double totalPostAttenuationDamage,
        double remainingDp,
        double remainingHp,
        boolean dpBroken,
        int breakHitIndex,
        double finalBreakRate,
        OverdriveActionResult odResult,
        double[] effectiveHitWeights) {

    public AttackHitResolveResult {
        hits = HitValidation.copyOfNonNull("hits", hits);
        HitValidation.requireNonNull("odResult", odResult);
        HitValidation.requireNonNull("effectiveHitWeights", effectiveHitWeights);
        effectiveHitWeights = effectiveHitWeights.clone();
    }

    /** 包内工厂：内部解析得到的命中元素均非空，直接构造不可变列表供公开构造器零重复拷贝接收。 */
    static AttackHitResolveResult fromInternal(
            ResolvedHit[] hitsArray,
            int hitCount,
            double totalDpDamage,
            double totalHpDamage,
            double totalPreAttenuationDamage,
            double totalPostAttenuationDamage,
            double remainingDp,
            double remainingHp,
            boolean dpBroken,
            int breakHitIndex,
            double finalBreakRate,
            OverdriveActionResult odResult,
            double[] effectiveHitWeights) {
        return new AttackHitResolveResult(
                List.of(Arrays.copyOf(hitsArray, hitCount)),
                totalDpDamage,
                totalHpDamage,
                totalPreAttenuationDamage,
                totalPostAttenuationDamage,
                remainingDp,
                remainingHp,
                dpBroken,
                breakHitIndex,
                finalBreakRate,
                odResult,
                effectiveHitWeights);
    }

    @Override
    public double[] effectiveHitWeights() {
        return effectiveHitWeights.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof AttackHitResolveResult that)) {
            return false;
        }
        return Double.compare(totalDpDamage, that.totalDpDamage) == 0
                && Double.compare(totalHpDamage, that.totalHpDamage) == 0
                && Double.compare(totalPreAttenuationDamage, that.totalPreAttenuationDamage) == 0
                && Double.compare(totalPostAttenuationDamage, that.totalPostAttenuationDamage) == 0
                && Double.compare(remainingDp, that.remainingDp) == 0
                && Double.compare(remainingHp, that.remainingHp) == 0
                && dpBroken == that.dpBroken
                && breakHitIndex == that.breakHitIndex
                && Double.compare(finalBreakRate, that.finalBreakRate) == 0
                && hits.equals(that.hits)
                && odResult.equals(that.odResult)
                && Arrays.equals(effectiveHitWeights, that.effectiveHitWeights);
    }

    @Override
    public int hashCode() {
        int result = hits.hashCode();
        result = 31 * result + Double.hashCode(totalDpDamage);
        result = 31 * result + Double.hashCode(totalHpDamage);
        result = 31 * result + Double.hashCode(totalPreAttenuationDamage);
        result = 31 * result + Double.hashCode(totalPostAttenuationDamage);
        result = 31 * result + Double.hashCode(remainingDp);
        result = 31 * result + Double.hashCode(remainingHp);
        result = 31 * result + Boolean.hashCode(dpBroken);
        result = 31 * result + breakHitIndex;
        result = 31 * result + Double.hashCode(finalBreakRate);
        result = 31 * result + odResult.hashCode();
        result = 31 * result + Arrays.hashCode(effectiveHitWeights);
        return result;
    }

    @Override
    public String toString() {
        return "AttackHitResolveResult[hits=" + hits
                + ", totalDpDamage=" + totalDpDamage
                + ", totalHpDamage=" + totalHpDamage
                + ", totalPreAttenuationDamage=" + totalPreAttenuationDamage
                + ", totalPostAttenuationDamage=" + totalPostAttenuationDamage
                + ", remainingDp=" + remainingDp
                + ", remainingHp=" + remainingHp
                + ", dpBroken=" + dpBroken
                + ", breakHitIndex=" + breakHitIndex
                + ", finalBreakRate=" + finalBreakRate
                + ", odResult=" + odResult
                + ", effectiveHitWeights=" + Arrays.toString(effectiveHitWeights)
                + ']';
    }
}
