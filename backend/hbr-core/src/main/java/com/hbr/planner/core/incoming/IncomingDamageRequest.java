package com.hbr.planner.core.incoming;

import java.util.List;

/**
 * Immutable input of the incoming damage calculator.
 *
 * @param vit                 我方体力白值
 * @param spr                 我方精神白值
 * @param biasType            敌方技能偏向（体偏 / 精偏）
 * @param enemyBorder         敌方攻击属性 / Border
 * @param enemyPerc           敌方伤害倍率（UI 百分比已除以 100）
 * @param skillMin            敌方技能在属性持平时的基准强度
 * @param skillMax            敌方技能在满差值时的上限强度
 * @param skillDiff           敌方技能边界差值 a
 * @param mark                属性印记（减伤 10%）
 * @param necklace            加防项链（减伤 10%）
 * @param passiveDefPercent   其它加防百分比，取值 {@code <= 100}
 * @param extraDefUpPercents  额外独立加防百分比列表，{@code null} 归一化为空列表
 */
public record IncomingDamageRequest(double vit, double spr, DefenseBiasType biasType, double enemyBorder,
        double enemyPerc, double skillMin, double skillMax, double skillDiff, boolean mark, boolean necklace,
        double passiveDefPercent, List<Double> extraDefUpPercents) {

    public IncomingDamageRequest {
        if (biasType == null) {
            throw new IllegalArgumentException("biasType must not be null");
        }
        requireFinite(vit, "vit");
        requireFinite(spr, "spr");
        requireFinite(enemyBorder, "enemyBorder");
        requireFinite(enemyPerc, "enemyPerc");
        requireFinite(skillMin, "skillMin");
        requireFinite(skillMax, "skillMax");
        requireFinite(skillDiff, "skillDiff");
        requireFinite(passiveDefPercent, "passiveDefPercent");
        if (enemyPerc < 0.0) {
            throw new IllegalArgumentException("enemyPerc must not be negative: " + enemyPerc);
        }
        if (skillDiff < 0.0) {
            throw new IllegalArgumentException("skillDiff must not be negative: " + skillDiff);
        }
        if (passiveDefPercent > 100.0) {
            throw new IllegalArgumentException("passiveDefPercent must not exceed 100: " + passiveDefPercent);
        }
        if (extraDefUpPercents == null) {
            extraDefUpPercents = List.of();
        } else {
            double[] copy = new double[extraDefUpPercents.size()];
            for (int i = 0; i < copy.length; i++) {
                Double value = extraDefUpPercents.get(i);
                if (value == null) {
                    throw new IllegalArgumentException("extraDefUpPercents must not contain null at index " + i);
                }
                if (!Double.isFinite(value)) {
                    throw new IllegalArgumentException(
                            "extraDefUpPercents must be finite at index " + i + ": " + value);
                }
                if (value > 100.0) {
                    throw new IllegalArgumentException(
                            "extraDefUpPercents must not exceed 100 at index " + i + ": " + value);
                }
                copy[i] = value;
            }
            extraDefUpPercents = List.of(box(copy));
        }
    }

    /**
     * Convenience constructor without extra defense-up sources.
     */
    public IncomingDamageRequest(double vit, double spr, DefenseBiasType biasType, double enemyBorder,
            double enemyPerc, double skillMin, double skillMax, double skillDiff, boolean mark, boolean necklace,
            double passiveDefPercent) {
        this(vit, spr, biasType, enemyBorder, enemyPerc, skillMin, skillMax, skillDiff, mark, necklace,
                passiveDefPercent, List.of());
    }

    private static Double[] box(double[] values) {
        Double[] boxed = new Double[values.length];
        for (int i = 0; i < values.length; i++) {
            boxed[i] = values[i];
        }
        return boxed;
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }
}
