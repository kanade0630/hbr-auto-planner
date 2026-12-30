package com.hbr.planner.simulator.status;

import java.util.Arrays;

/**
 * 单个我方成员在承伤前的防御状态快照，供敌方回合结算使用。
 *
 * @param mark               是否处于属性印记 Lv2 及以上（受击减伤 10%）
 * @param extraDefUpPercents 独立乘算的加防减伤百分比数组（如 {@code 30.0} 表示减伤 30%），排除 {@code Barrier}
 * @param invincible         是否持有无敌状态
 * @param dodge              是否持有闪避状态
 * @param superAvoidance     是否持有超级回避状态
 * @param superIllusion      是否持有超级幻影状态
 * @param barrierAmount      当前可用护盾总数值
 * @param immortality        是否持有 HP 锁血不死状态
 * @param immortalityDp      是否持有 DP 锁盾不死状态
 * @param breakGuard         是否持有破盾守护状态
 * @param eaGuard            是否持有 EA 守护状态
 * @param debuffGuard        是否持有减益守护状态
 * @param provoke            是否持有挑衅状态
 * @param cover              是否持有单体援护状态
 * @param superCover         是否持有超级援护状态（含群体）
 */
public record IncomingDefenseProfile(
        boolean mark,
        double[] extraDefUpPercents,
        boolean invincible,
        boolean dodge,
        boolean superAvoidance,
        boolean superIllusion,
        double barrierAmount,
        boolean immortality,
        boolean immortalityDp,
        boolean breakGuard,
        boolean eaGuard,
        boolean debuffGuard,
        boolean provoke,
        boolean cover,
        boolean superCover) {

    /** 共享空加防数组，避免无加防状态时的热路径分配。 */
    public static final double[] EMPTY_PERCENTS = new double[0];

    /** 共享全空防御快照常量。 */
    public static final IncomingDefenseProfile EMPTY = new IncomingDefenseProfile(
            false, EMPTY_PERCENTS,
            false, false, false, false,
            0.0,
            false, false, false, false, false,
            false, false, false);

    public IncomingDefenseProfile {
        extraDefUpPercents = (extraDefUpPercents == null || extraDefUpPercents.length == 0)
                ? EMPTY_PERCENTS
                : extraDefUpPercents.clone();
    }

    @Override
    public double[] extraDefUpPercents() {
        return extraDefUpPercents.length == 0 ? EMPTY_PERCENTS : extraDefUpPercents.clone();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof IncomingDefenseProfile that)) {
            return false;
        }
        return mark == that.mark
                && Arrays.equals(extraDefUpPercents, that.extraDefUpPercents)
                && invincible == that.invincible
                && dodge == that.dodge
                && superAvoidance == that.superAvoidance
                && superIllusion == that.superIllusion
                && Double.compare(barrierAmount, that.barrierAmount) == 0
                && immortality == that.immortality
                && immortalityDp == that.immortalityDp
                && breakGuard == that.breakGuard
                && eaGuard == that.eaGuard
                && debuffGuard == that.debuffGuard
                && provoke == that.provoke
                && cover == that.cover
                && superCover == that.superCover;
    }

    @Override
    public int hashCode() {
        int result = Boolean.hashCode(mark);
        result = 31 * result + Arrays.hashCode(extraDefUpPercents);
        result = 31 * result + Boolean.hashCode(invincible);
        result = 31 * result + Boolean.hashCode(dodge);
        result = 31 * result + Boolean.hashCode(superAvoidance);
        result = 31 * result + Boolean.hashCode(superIllusion);
        result = 31 * result + Double.hashCode(barrierAmount);
        result = 31 * result + Boolean.hashCode(immortality);
        result = 31 * result + Boolean.hashCode(immortalityDp);
        result = 31 * result + Boolean.hashCode(breakGuard);
        result = 31 * result + Boolean.hashCode(eaGuard);
        result = 31 * result + Boolean.hashCode(debuffGuard);
        result = 31 * result + Boolean.hashCode(provoke);
        result = 31 * result + Boolean.hashCode(cover);
        result = 31 * result + Boolean.hashCode(superCover);
        return result;
    }

    @Override
    public String toString() {
        return "IncomingDefenseProfile[mark=" + mark
                + ", extraDefUpPercents=" + Arrays.toString(extraDefUpPercents)
                + ", invincible=" + invincible
                + ", dodge=" + dodge
                + ", superAvoidance=" + superAvoidance
                + ", superIllusion=" + superIllusion
                + ", barrierAmount=" + barrierAmount
                + ", immortality=" + immortality
                + ", immortalityDp=" + immortalityDp
                + ", breakGuard=" + breakGuard
                + ", eaGuard=" + eaGuard
                + ", debuffGuard=" + debuffGuard
                + ", provoke=" + provoke
                + ", cover=" + cover
                + ", superCover=" + superCover + "]";
    }
}
