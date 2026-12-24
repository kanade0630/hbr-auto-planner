package com.hbr.planner.simulator;

/** 我方成员基础属性。 */
public record MemberStats(
        int str,
        int dex,
        int con,
        int mnd,
        int wis,
        int luk,
        long maxDp,
        long maxHp) {

    public MemberStats {
        if (str < 0 || dex < 0 || con < 0 || mnd < 0 || wis < 0 || luk < 0 || maxDp < 0 || maxHp < 0) {
            throw new IllegalArgumentException("成员属性不得为负数");
        }
    }
}
