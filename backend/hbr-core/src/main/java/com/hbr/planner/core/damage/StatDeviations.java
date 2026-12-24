package com.hbr.planner.core.damage;

/**
 * Attribute biases derived from the four panel stats.
 *
 * @param hpBias   HP (strength) bias, {@code (2 * str + dex) / 3}
 * @param dpBias   DP (dexterity) bias, {@code (2 * dex + str) / 3}
 * @param intBias  intelligence bias, {@code (2 * intelligence + luck) / 3}
 * @param luckBias luck bias, {@code (2 * luck + intelligence) / 3}
 */
public record StatDeviations(double hpBias, double dpBias, double intBias, double luckBias) {
}
