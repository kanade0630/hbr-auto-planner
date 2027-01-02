package com.hbr.planner.core.hit;

import com.hbr.planner.core.od.OverdriveActionInput;
import com.hbr.planner.core.od.OverdriveActionResult;
import com.hbr.planner.core.od.OverdriveCalculator;
import java.util.List;
import java.util.function.DoubleUnaryOperator;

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
        double[] powerRatios = input.powerRatiosInternal();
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
        double maxBreakRate = input.maxBreakRate() != null ? input.maxBreakRate() : Double.NaN;

        // 与完整明细版本共用同一结算游标，recordHits=true 时记录每个 ResolvedHit 供权重计算。
        HitResolution resolution = new HitResolution(
                input.initialDp(),
                input.initialHp(),
                input.initialBreakRate(),
                input.dpBaseDamage(),
                input.hpBaseDamage(),
                input.skillDr(),
                input.forceOneDamagePerHit(),
                origHits,
                origHits + totalChainHits,
                true);
        for (double powerRatio : powerRatios) {
            resolution.settle(BreakHitType.BODY, powerRatio, drMultiplier, enemyDr, maxBreakRate);
        }
        resolution.settleChain(BreakHitType.SUPER_CHAIN, input.superChain(), drMultiplier, enemyDr, maxBreakRate);
        resolution.settleChain(BreakHitType.BIG_CHAIN, input.bigChain(), drMultiplier, enemyDr, maxBreakRate);
        resolution.settleChain(BreakHitType.MID_CHAIN, input.midChain(), drMultiplier, enemyDr, maxBreakRate);
        resolution.settleChain(BreakHitType.SMALL_CHAIN, input.smallChain(), drMultiplier, enemyDr, maxBreakRate);

        ResolvedHit[] hitsArray = resolution.hitsArray();
        int hitCount = resolution.hitCount();
        double totalDpDamage = resolution.totalDpDamage();
        double totalHpDamage = resolution.totalHpDamage();
        double totalPreAttenuationDamage = totalDpDamage + totalHpDamage;
        DoubleUnaryOperator attenuationFn = input.attenuationFn();
        double totalPostAttenuationDamage = attenuationFn.applyAsDouble(totalPreAttenuationDamage);

        double[] effectiveHitWeights = new double[hitCount];
        if (totalPreAttenuationDamage > 0.0) {
            for (int index = 0; index < hitCount; index++) {
                effectiveHitWeights[index] = hitsArray[index].rawDamage() / totalPreAttenuationDamage;
            }
        }

        return AttackHitResolveResult.fromInternal(
                hitsArray,
                hitCount,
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
     * 仅汇总值的攻击结算结果，不构造逐 Hit 明细、权重数组或输入包装 record，供模拟器热路径使用。
     */
    public record AttackHitSummary(
            double totalPreAttenuationDamage,
            double totalPostAttenuationDamage,
            double remainingDp,
            double remainingHp,
            boolean dpBroken,
            double finalBreakRate,
            double totalOdPercent,
            int hitCount) {
    }

    /**
     * 与 {@link #resolve(AttackHitResolveInput)} 共享同一结算游标的汇总快路径。
     *
     * @param maxBreakRate 破坏率上限；非正或 {@code NaN} 表示无上限
     */
    public static AttackHitSummary resolveSummary(
            double[] powerRatios,
            int superChain,
            int bigChain,
            int midChain,
            int smallChain,
            double dpBaseDamage,
            double hpBaseDamage,
            double initialDp,
            double initialHp,
            double initialBreakRate,
            double maxBreakRate,
            double enemyDrPercent,
            double skillDr,
            boolean breakEarring,
            boolean breakNecklace,
            double otherDr,
            AttackOdParams odParams,
            DoubleUnaryOperator attenuationFn,
            boolean forceOneDamagePerHit) {
        return resolveSummary(
                powerRatios,
                superChain,
                bigChain,
                midChain,
                smallChain,
                dpBaseDamage,
                hpBaseDamage,
                initialDp,
                initialHp,
                initialBreakRate,
                maxBreakRate,
                enemyDrPercent,
                skillDr,
                breakEarring,
                breakNecklace,
                otherDr,
                0.0,
                odParams,
                attenuationFn,
                forceOneDamagePerHit);
    }

    /**
     * 与 {@link #resolve(AttackHitResolveInput)} 共享同一结算游标的汇总快路径，支持敌人破坏率耐性独立乘算。
     *
     * @param maxBreakRate  破坏率上限；非正或 {@code NaN} 表示无上限
     * @param enemyDrResist 敌人破坏率耐性（小数口径，如 {@code 0.25} 表示破坏率上升量乘以 {@code 0.75}）
     */
    public static AttackHitSummary resolveSummary(
            double[] powerRatios,
            int superChain,
            int bigChain,
            int midChain,
            int smallChain,
            double dpBaseDamage,
            double hpBaseDamage,
            double initialDp,
            double initialHp,
            double initialBreakRate,
            double maxBreakRate,
            double enemyDrPercent,
            double skillDr,
            boolean breakEarring,
            boolean breakNecklace,
            double otherDr,
            double enemyDrResist,
            AttackOdParams odParams,
            DoubleUnaryOperator attenuationFn,
            boolean forceOneDamagePerHit) {
        int origHits = powerRatios.length;
        int totalChainHits = superChain + bigChain + midChain + smallChain;
        AttackOdParams effectiveOd = odParams == null ? AttackOdParams.DEFAULT : odParams;
        OverdriveActionResult odResult = OverdriveCalculator.calculate(new OverdriveActionInput(
                origHits,
                totalChainHits,
                effectiveOd.fixedOdPercent(),
                effectiveOd.targets(),
                effectiveOd.earringPercent(),
                effectiveOd.odRatePercent(),
                effectiveOd.odRisePercent(),
                effectiveOd.extraOdRisePercent(),
                effectiveOd.resist()));

        double drMultiplier = (1.0
                + WeightedBreakCalculator.earringBonusRounded(origHits, breakEarring)
                + (breakNecklace ? NECKLACE_BONUS : 0.0)
                + otherDr)
                * Math.max(0.0, 1.0 - Math.max(0.0, enemyDrResist));
        double enemyDr = enemyDrPercent / PERCENT_DIVISOR;
        double cap = maxBreakRate > 0.0 ? maxBreakRate : Double.NaN;

        HitResolution resolution = new HitResolution(
                initialDp,
                initialHp,
                initialBreakRate,
                dpBaseDamage,
                hpBaseDamage,
                skillDr,
                forceOneDamagePerHit,
                origHits,
                origHits + totalChainHits,
                false);
        for (double powerRatio : powerRatios) {
            resolution.settle(BreakHitType.BODY, powerRatio, drMultiplier, enemyDr, cap);
        }
        resolution.settleChain(BreakHitType.SUPER_CHAIN, superChain, drMultiplier, enemyDr, cap);
        resolution.settleChain(BreakHitType.BIG_CHAIN, bigChain, drMultiplier, enemyDr, cap);
        resolution.settleChain(BreakHitType.MID_CHAIN, midChain, drMultiplier, enemyDr, cap);
        resolution.settleChain(BreakHitType.SMALL_CHAIN, smallChain, drMultiplier, enemyDr, cap);

        double totalDpDamage = resolution.totalDpDamage();
        double totalHpDamage = resolution.totalHpDamage();
        double totalPreAttenuationDamage = totalDpDamage + totalHpDamage;
        DoubleUnaryOperator effectiveAttenuation =
                attenuationFn == null ? DoubleUnaryOperator.identity() : attenuationFn;
        double totalPostAttenuationDamage = effectiveAttenuation.applyAsDouble(totalPreAttenuationDamage);
        return new AttackHitSummary(
                totalPreAttenuationDamage,
                totalPostAttenuationDamage,
                resolution.remainingDp(),
                resolution.remainingHp(),
                resolution.dpBroken(),
                resolution.currentBreakRate(),
                odResult.totalOdPercent(),
                resolution.hitCount());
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

        private final ResolvedHit[] hits;
        private final int origHits;
        private final double dpBaseDamage;
        private final double hpBaseDamage;
        private final double skillDr;
        private final boolean forceOneDamagePerHit;
        private int hitCount;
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
                double dpBaseDamage,
                double hpBaseDamage,
                double skillDr,
                boolean forceOneDamagePerHit,
                int origHits,
                int capacity,
                boolean recordHits) {
            this.remainingDp = initialDp;
            this.remainingHp = initialHp;
            this.currentBreakRate = initialBreakRate;
            this.dpBaseDamage = dpBaseDamage;
            this.hpBaseDamage = hpBaseDamage;
            this.skillDr = skillDr;
            this.forceOneDamagePerHit = forceOneDamagePerHit;
            this.origHits = origHits;
            this.hits = recordHits ? new ResolvedHit[capacity] : null;
        }

        private void settleChain(
                BreakHitType hitType,
                int count,
                double drMultiplier,
                double enemyDr,
                double maxBreakRate) {
            double ratio = hitType.chainMultiplier();
            for (int chain = 0; chain < count; chain++) {
                settle(hitType, ratio, drMultiplier, enemyDr, maxBreakRate);
            }
        }

        private void settle(
                BreakHitType hitType,
                double ratio,
                double drMultiplier,
                double enemyDr,
                double maxBreakRate) {
            int hitIndex = ++hitCount;
            double breakRateBefore = currentBreakRate;
            if (remainingDp > 0.0) {
                double rawDamage = applyForceOneDamage(dpBaseDamage * ratio, forceOneDamagePerHit);
                remainingDp -= rawDamage;
                boolean triggeredBreak = false;
                if (remainingDp <= 0.0) {
                    remainingDp = 0.0;
                    triggeredBreak = true;
                    dpBroken = true;
                    breakHitIndex = hitIndex;
                    // 破盾的最后 1 Hit 也会累积破坏率，后续 Hit 可立即享受该增量。
                    double drInc = (hitType == BreakHitType.BODY
                            ? skillDr / origHits
                            : skillDr * ratio) * enemyDr * drMultiplier;
                    double uncapped = breakRateBefore + drInc;
                    currentBreakRate = Double.isNaN(maxBreakRate) ? uncapped : Math.min(maxBreakRate, uncapped);
                }
                totalDpDamage += rawDamage;
                if (hits != null) {
                    hits[hitCount - 1] = new ResolvedHit(
                            hitIndex,
                            hitType,
                            HitTarget.DP,
                            ratio,
                            breakRateBefore,
                            currentBreakRate,
                            rawDamage,
                            rawDamage,
                            0.0,
                            triggeredBreak);
                }
                return;
            }

            double rawDamage = applyForceOneDamage(
                    hpBaseDamage * ratio * breakRateBefore, forceOneDamagePerHit);
            remainingHp = Math.max(0.0, remainingHp - rawDamage);
            totalHpDamage += rawDamage;
            double drInc = (hitType == BreakHitType.BODY
                    ? skillDr / origHits
                    : skillDr * ratio) * enemyDr * drMultiplier;
            double uncapped = breakRateBefore + drInc;
            currentBreakRate = Double.isNaN(maxBreakRate) ? uncapped : Math.min(maxBreakRate, uncapped);
            if (hits != null) {
                hits[hitCount - 1] = new ResolvedHit(
                        hitIndex,
                        hitType,
                        HitTarget.HP,
                        ratio,
                        breakRateBefore,
                        currentBreakRate,
                        rawDamage,
                        0.0,
                        rawDamage,
                        false);
            }
        }

        private ResolvedHit[] hitsArray() {
            return hits;
        }

        private int hitCount() {
            return hitCount;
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
