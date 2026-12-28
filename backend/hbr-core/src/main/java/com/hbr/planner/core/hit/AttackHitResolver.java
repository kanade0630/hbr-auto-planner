package com.hbr.planner.core.hit;

import com.hbr.planner.core.od.OverdriveActionInput;
import com.hbr.planner.core.od.OverdriveActionResult;
import com.hbr.planner.core.od.OverdriveCalculator;
import java.util.ArrayList;
import java.util.List;

/**
 * Unified per-hit attack resolution: DP damage, mid-skill DP break with an immediate switch to HP,
 * per-hit break-rate accumulation, OverDrive production and per-hit damage weights.
 *
 * <p>Hits are resolved in strict order: every body hit (using its own power ratio), then the super, big,
 * mid and small chain hits. While the enemy still has DP, a hit is settled against the DP pool and
 * neither uses nor increases the break rate; the hit that depletes the DP pool does not spill damage into
 * HP. Every following hit of the same skill switches to the HP pool, is multiplied by the break rate that
 * was active before its own increment, and then raises the break rate.
 */
public final class AttackHitResolver {

    private static final double NECKLACE_BONUS = 0.1;

    private static final double PERCENT_DIVISOR = 100.0;

    private AttackHitResolver() {
    }

    /**
     * Resolves every hit of an attack.
     *
     * @throws IllegalArgumentException if {@code input} is {@code null}
     */
    public static AttackHitResolveResult resolve(AttackHitResolveInput input) {
        if (input == null) {
            throw new IllegalArgumentException("input must not be null");
        }
        double[] powerRatios = input.powerRatios();
        int origHits = powerRatios.length;
        int totalChainHits = input.superChain() + input.bigChain() + input.midChain() + input.smallChain();

        AttackOdParams odParams = input.odParams();
        OverdriveActionResult odResult = OverdriveCalculator.calculate(new OverdriveActionInput(
                origHits,
                totalChainHits,
                odParams.fixedOdPercent(),
                odParams.targets(),
                odParams.earringPercent(),
                odParams.odRatePercent(),
                odParams.odRisePercent(),
                odParams.extraOdRisePercent(),
                odParams.resist()));

        double drMultiplier = 1.0
                + WeightedBreakCalculator.earringBonusRounded(origHits, input.breakEarring())
                + (input.breakNecklace() ? NECKLACE_BONUS : 0.0)
                + input.otherDr();
        double enemyDr = input.enemyDrPercent() / PERCENT_DIVISOR;
        Double maxBreakRate = input.maxBreakRate();

        HitResolution resolution = new HitResolution(
                input.initialDp(),
                input.initialHp(),
                input.initialBreakRate(),
                origHits,
                origHits + totalChainHits);
        for (double powerRatio : powerRatios) {
            resolution.settle(input, BreakHitType.BODY, powerRatio, drMultiplier, enemyDr, maxBreakRate);
        }
        resolution.settleChain(input, BreakHitType.SUPER_CHAIN, input.superChain(), drMultiplier, enemyDr,
                maxBreakRate);
        resolution.settleChain(input, BreakHitType.BIG_CHAIN, input.bigChain(), drMultiplier, enemyDr, maxBreakRate);
        resolution.settleChain(input, BreakHitType.MID_CHAIN, input.midChain(), drMultiplier, enemyDr, maxBreakRate);
        resolution.settleChain(input, BreakHitType.SMALL_CHAIN, input.smallChain(), drMultiplier, enemyDr,
                maxBreakRate);

        List<ResolvedHit> hits = resolution.hits();
        double totalDpDamage = resolution.totalDpDamage();
        double totalHpDamage = resolution.totalHpDamage();
        double totalPreAttenuationDamage = totalDpDamage + totalHpDamage;
        double totalPostAttenuationDamage =
                input.attenuationFn().applyAsDouble(totalPreAttenuationDamage);

        double[] effectiveHitWeights = new double[hits.size()];
        if (totalPreAttenuationDamage > 0.0) {
            for (int index = 0; index < hits.size(); index++) {
                effectiveHitWeights[index] = hits.get(index).rawDamage() / totalPreAttenuationDamage;
            }
        }

        return new AttackHitResolveResult(
                hits,
                totalDpDamage,
                totalHpDamage,
                totalPreAttenuationDamage,
                totalPostAttenuationDamage,
                resolution.remainingDp(),
                resolution.remainingHp(),
                resolution.dpBroken(),
                resolution.breakHitIndex(),
                resolution.currentBreakRate(),
                odResult,
                effectiveHitWeights);
    }

    /**
     * 对齐官方规则「會造成2以上傷害值的攻擊技能的每1Hit傷害值將變為1」：
     * 开启后，每 Hit 原始伤害达到或超过 2.0 时压制为 1.0，低于 2.0 时保持原值。
     */
    private static double applyForceOneDamage(double rawDamage, boolean forceOneDamagePerHit) {
        return forceOneDamagePerHit && rawDamage >= 2.0 ? 1.0 : rawDamage;
    }

    /**
     * Mutable cursor resolving the hits of a single attack in order.
     */
    private static final class HitResolution {

        private final List<ResolvedHit> hits;
        private final int origHits;
        private double remainingDp;
        private double remainingHp;
        private double currentBreakRate;
        private double totalDpDamage;
        private double totalHpDamage;
        private boolean dpBroken;
        private int breakHitIndex = -1;

        private HitResolution(
                double initialDp,
                double initialHp,
                double initialBreakRate,
                int origHits,
                int capacity) {
            this.remainingDp = initialDp;
            this.remainingHp = initialHp;
            this.currentBreakRate = initialBreakRate;
            this.origHits = origHits;
            this.hits = new ArrayList<>(capacity);
        }

        private void settleChain(
                AttackHitResolveInput input,
                BreakHitType hitType,
                int count,
                double drMultiplier,
                double enemyDr,
                Double maxBreakRate) {
            double ratio = hitType.chainMultiplier();
            for (int chain = 0; chain < count; chain++) {
                settle(input, hitType, ratio, drMultiplier, enemyDr, maxBreakRate);
            }
        }

        private void settle(
                AttackHitResolveInput input,
                BreakHitType hitType,
                double ratio,
                double drMultiplier,
                double enemyDr,
                Double maxBreakRate) {
            int hitIndex = hits.size() + 1;
            double breakRateBefore = currentBreakRate;
            if (remainingDp > 0.0) {
                double rawDamage = applyForceOneDamage(input.dpBaseDamage() * ratio, input.forceOneDamagePerHit());
                remainingDp -= rawDamage;
                boolean triggeredBreak = false;
                if (remainingDp <= 0.0) {
                    remainingDp = 0.0;
                    triggeredBreak = true;
                    dpBroken = true;
                    breakHitIndex = hitIndex;
                }
                totalDpDamage += rawDamage;
                hits.add(new ResolvedHit(
                        hitIndex,
                        hitType,
                        HitTarget.DP,
                        ratio,
                        breakRateBefore,
                        breakRateBefore,
                        rawDamage,
                        rawDamage,
                        0.0,
                        triggeredBreak));
                return;
            }

            double rawDamage = applyForceOneDamage(
                    input.hpBaseDamage() * ratio * breakRateBefore, input.forceOneDamagePerHit());
            remainingHp = Math.max(0.0, remainingHp - rawDamage);
            totalHpDamage += rawDamage;
            double drInc = (hitType == BreakHitType.BODY
                    ? input.skillDr() / origHits
                    : input.skillDr() * ratio) * enemyDr * drMultiplier;
            double uncapped = breakRateBefore + drInc;
            currentBreakRate = maxBreakRate != null ? Math.min(maxBreakRate, uncapped) : uncapped;
            hits.add(new ResolvedHit(
                    hitIndex,
                    hitType,
                    HitTarget.HP,
                    ratio,
                    breakRateBefore,
                    currentBreakRate,
                    rawDamage,
                    0.0,
                    rawDamage,
                    false));
        }

        private List<ResolvedHit> hits() {
            return hits;
        }

        private double totalDpDamage() {
            return totalDpDamage;
        }

        private double totalHpDamage() {
            return totalHpDamage;
        }

        private double remainingDp() {
            return remainingDp;
        }

        private double remainingHp() {
            return remainingHp;
        }

        private boolean dpBroken() {
            return dpBroken;
        }

        private int breakHitIndex() {
            return breakHitIndex;
        }

        private double currentBreakRate() {
            return currentBreakRate;
        }
    }
}
