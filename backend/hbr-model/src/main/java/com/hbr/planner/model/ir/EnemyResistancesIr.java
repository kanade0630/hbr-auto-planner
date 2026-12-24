package com.hbr.planner.model.ir;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 敌方耐性编译产物。
 *
 * <p>除原始属性耐性外，还提供由其推导出的弱点加成与属性伤害倍率。
 */
public record EnemyResistancesIr(
        Map<String, Integer> rawElementResistances,
        Map<String, Double> elementWeaknessBonus,
        Map<String, Double> elementDamageMultiplier,
        Map<String, Integer> debuffResistances,
        boolean ignorePenetration,
        List<String> absorbElements) {

    public EnemyResistancesIr {
        rawElementResistances = IrCollections.copyMap(rawElementResistances);
        elementWeaknessBonus = IrCollections.copyMap(elementWeaknessBonus);
        elementDamageMultiplier = IrCollections.copyMap(elementDamageMultiplier);
        debuffResistances = IrCollections.copyMap(debuffResistances);
        absorbElements = IrCollections.copyList(absorbElements);
    }

    /**
     * 由原始属性耐性推导弱点加成与属性伤害倍率。
     *
     * <p>计算公式为：{@code elementWeaknessBonus = -raw / 100.0}，
     * {@code elementDamageMultiplier = 1.0 - raw / 100.0}，结果会消除负零。
     *
     * @param rawElementResistances 原始属性耐性映射，允许为 {@code null}
     * @param debuffResistances     减益耐性映射，允许为 {@code null}
     * @param ignorePenetration     是否无视贯穿
     * @param absorbElements        吸收属性列表，允许为 {@code null}
     * @return 推导完成的不可变耐性编译产物
     */
    public static EnemyResistancesIr fromRaw(
            Map<String, Integer> rawElementResistances,
            Map<String, Integer> debuffResistances,
            boolean ignorePenetration,
            List<String> absorbElements) {
        Map<String, Double> weaknessBonus = new HashMap<>();
        Map<String, Double> damageMultiplier = new HashMap<>();
        if (rawElementResistances != null) {
            for (Map.Entry<String, Integer> entry : rawElementResistances.entrySet()) {
                double raw = entry.getValue();
                weaknessBonus.put(entry.getKey(), IrCollections.normalizeZero(-raw / 100.0));
                damageMultiplier.put(entry.getKey(), IrCollections.normalizeZero(1.0 - raw / 100.0));
            }
        }
        return new EnemyResistancesIr(
                rawElementResistances,
                weaknessBonus,
                damageMultiplier,
                debuffResistances,
                ignorePenetration,
                absorbElements);
    }
}
