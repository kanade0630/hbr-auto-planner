package com.hbr.planner.core.stat;

/**
 * Derived weighted white values (偏向加权值).
 *
 * @param hpBias   力偏 {@code (2 * str + dex) / 3}
 * @param dpBias   灵偏 {@code (2 * dex + str) / 3}
 * @param intBias  智偏 {@code (2 * intel + luck) / 3}
 * @param luckBias 运偏 {@code (2 * luck + intel) / 3}
 * @param vitBias  体偏 {@code (2 * vit + spr) / 3}
 * @param sprBias  精偏 {@code (2 * spr + vit) / 3}
 */
public record BiasStats(double hpBias, double dpBias, double intBias, double luckBias, double vitBias,
        double sprBias) {
}
