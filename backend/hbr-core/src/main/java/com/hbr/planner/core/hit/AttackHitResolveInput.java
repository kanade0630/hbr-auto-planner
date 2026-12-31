package com.hbr.planner.core.hit;

import java.util.Arrays;
import java.util.Objects;
import java.util.function.DoubleUnaryOperator;

/**
 * Input of the unified per-hit attack resolution.
 *
 * @param powerRatios      damage ratio of every body hit, in resolution order
 * @param superChain       number of super chain hits ({@code 50%})
 * @param bigChain         number of big chain hits ({@code 25%})
 * @param midChain         number of mid chain hits ({@code 12%})
 * @param smallChain       number of small chain hits ({@code 6%})
 * @param dpBaseDamage     base damage used while the enemy still has DP
 * @param hpBaseDamage     base damage used once the enemy DP pool is depleted
 * @param initialDp        enemy DP before the skill
 * @param initialHp        enemy HP before the skill
 * @param initialBreakRate enemy break rate before the skill
 * @param maxBreakRate     break rate cap, or {@code null} for uncapped
 * @param enemyDrPercent   enemy break-rate absorption coefficient, in percent points
 * @param skillDr          total break coefficient of the skill
 * @param breakEarring     break earring toggle
 * @param breakNecklace    star necklace toggle
 * @param otherDr          extra break-rate bonus from passives / accessories
 * @param odParams         OverDrive attributes, defaults to {@link AttackOdParams#DEFAULT} when {@code null}
 * @param attenuationFn    post-processing of the total damage, defaults to the identity when {@code null}
 * @param forceOneDamagePerHit 对齐官方规则「會造成2以上傷害值的攻擊技能的每1Hit傷害值將變為1」：开启后，每 Hit 原始伤害达到或超过 {@code 2.0} 时压制为 {@code 1.0}
 */
public record AttackHitResolveInput(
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
        Double maxBreakRate,
        double enemyDrPercent,
        double skillDr,
        boolean breakEarring,
        boolean breakNecklace,
        double otherDr,
        AttackOdParams odParams,
        DoubleUnaryOperator attenuationFn,
        boolean forceOneDamagePerHit) {

    /**
     * 兼容既有调用方的 18 参数构造器。
     *
     * <p>{@code forceOneDamagePerHit} 默认取 {@code false}，即不压制每 Hit 伤害，保持既有结算行为不变。
     */
    public AttackHitResolveInput(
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
            Double maxBreakRate,
            double enemyDrPercent,
            double skillDr,
            boolean breakEarring,
            boolean breakNecklace,
            double otherDr,
            AttackOdParams odParams,
            DoubleUnaryOperator attenuationFn) {
        this(powerRatios, superChain, bigChain, midChain, smallChain, dpBaseDamage, hpBaseDamage, initialDp,
                initialHp, initialBreakRate, maxBreakRate, enemyDrPercent, skillDr, breakEarring, breakNecklace,
                otherDr, odParams, attenuationFn, false);
    }

    public AttackHitResolveInput {
        powerRatios = HitValidation.cloneNonNegative("powerRatios", powerRatios);
        HitValidation.requireNonNegative("superChain", superChain);
        HitValidation.requireNonNegative("bigChain", bigChain);
        HitValidation.requireNonNegative("midChain", midChain);
        HitValidation.requireNonNegative("smallChain", smallChain);
        int totalChainHits = superChain + bigChain + midChain + smallChain;
        if (powerRatios.length == 0 && totalChainHits > 0) {
            throw new IllegalArgumentException(
                    "chain hits require at least one body hit: powerRatios is empty but chainHits=" + totalChainHits);
        }
        HitValidation.requireNonNegativeFinite("dpBaseDamage", dpBaseDamage);
        HitValidation.requireNonNegativeFinite("hpBaseDamage", hpBaseDamage);
        HitValidation.requireNonNegativeFinite("initialDp", initialDp);
        HitValidation.requireNonNegativeFinite("initialHp", initialHp);
        HitValidation.requireNonNegativeFinite("initialBreakRate", initialBreakRate);
        HitValidation.requireNonNegativeFinite("enemyDrPercent", enemyDrPercent);
        HitValidation.requireNonNegativeFinite("skillDr", skillDr);
        HitValidation.requireFinite("otherDr", otherDr);
        if (maxBreakRate != null) {
            HitValidation.requirePositiveFinite("maxBreakRate", maxBreakRate);
        }
        odParams = odParams == null ? AttackOdParams.DEFAULT : odParams;
        attenuationFn = attenuationFn == null ? DoubleUnaryOperator.identity() : attenuationFn;
    }

    @Override
    public double[] powerRatios() {
        return powerRatios.clone();
    }

    /** 包内只读访问内部倍率数组，供同包解析器避免二次克隆；外部契约仍由 {@link #powerRatios()} 保证。 */
    double[] powerRatiosInternal() {
        return powerRatios;
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof AttackHitResolveInput that)) {
            return false;
        }
        return superChain == that.superChain
                && bigChain == that.bigChain
                && midChain == that.midChain
                && smallChain == that.smallChain
                && Double.compare(dpBaseDamage, that.dpBaseDamage) == 0
                && Double.compare(hpBaseDamage, that.hpBaseDamage) == 0
                && Double.compare(initialDp, that.initialDp) == 0
                && Double.compare(initialHp, that.initialHp) == 0
                && Double.compare(initialBreakRate, that.initialBreakRate) == 0
                && Objects.equals(maxBreakRate, that.maxBreakRate)
                && Double.compare(enemyDrPercent, that.enemyDrPercent) == 0
                && Double.compare(skillDr, that.skillDr) == 0
                && breakEarring == that.breakEarring
                && breakNecklace == that.breakNecklace
                && Double.compare(otherDr, that.otherDr) == 0
                && Arrays.equals(powerRatios, that.powerRatios)
                && Objects.equals(odParams, that.odParams)
                && Objects.equals(attenuationFn, that.attenuationFn)
                && forceOneDamagePerHit == that.forceOneDamagePerHit;
    }

    @Override
    public int hashCode() {
        int result = Arrays.hashCode(powerRatios);
        result = 31 * result + superChain;
        result = 31 * result + bigChain;
        result = 31 * result + midChain;
        result = 31 * result + smallChain;
        result = 31 * result + Double.hashCode(dpBaseDamage);
        result = 31 * result + Double.hashCode(hpBaseDamage);
        result = 31 * result + Double.hashCode(initialDp);
        result = 31 * result + Double.hashCode(initialHp);
        result = 31 * result + Double.hashCode(initialBreakRate);
        result = 31 * result + (maxBreakRate == null ? 0 : Double.hashCode(maxBreakRate));
        result = 31 * result + Double.hashCode(enemyDrPercent);
        result = 31 * result + Double.hashCode(skillDr);
        result = 31 * result + Boolean.hashCode(breakEarring);
        result = 31 * result + Boolean.hashCode(breakNecklace);
        result = 31 * result + Double.hashCode(otherDr);
        result = 31 * result + Objects.hashCode(odParams);
        result = 31 * result + Objects.hashCode(attenuationFn);
        result = 31 * result + Boolean.hashCode(forceOneDamagePerHit);
        return result;
    }

    @Override
    public String toString() {
        return "AttackHitResolveInput[powerRatios=" + Arrays.toString(powerRatios)
                + ", superChain=" + superChain
                + ", bigChain=" + bigChain
                + ", midChain=" + midChain
                + ", smallChain=" + smallChain
                + ", dpBaseDamage=" + dpBaseDamage
                + ", hpBaseDamage=" + hpBaseDamage
                + ", initialDp=" + initialDp
                + ", initialHp=" + initialHp
                + ", initialBreakRate=" + initialBreakRate
                + ", maxBreakRate=" + maxBreakRate
                + ", enemyDrPercent=" + enemyDrPercent
                + ", skillDr=" + skillDr
                + ", breakEarring=" + breakEarring
                + ", breakNecklace=" + breakNecklace
                + ", otherDr=" + otherDr
                + ", odParams=" + odParams
                + ", attenuationFn=" + attenuationFn
                + ", forceOneDamagePerHit=" + forceOneDamagePerHit
                + ']';
    }
}
