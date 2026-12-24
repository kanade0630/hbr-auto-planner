package com.hbr.planner.model.ir;

import java.util.List;
import java.util.Map;

/**
 * 战斗全局配置编译产物。
 */
public record BattleConfigIr(
        int initialSp,
        int spRecoveryPerTurn,
        int maxSp,
        int maxEp,
        int maxToken,
        double baseHitOdPercent,
        List<Double> normalOdDamageMultipliers,
        List<Double> exOdDamageMultipliers,
        List<Integer> normalOdSpRecovery,
        List<Integer> exOdSpRecovery,
        List<Integer> normalOdTurnCounts,
        List<Integer> exOdTurnCounts,
        Map<String, Double> funnelHitMultipliers,
        double baseCritRate,
        double baseCritDamageBonus,
        double critBorderReduction,
        double normalAttenuationThreshold,
        double normalAttenuationCap,
        double normalAttenuationDecay,
        double exAttenuationThreshold,
        double exAttenuationA,
        double exAttenuationB) {

    public BattleConfigIr {
        normalOdDamageMultipliers = IrCollections.copyList(normalOdDamageMultipliers);
        exOdDamageMultipliers = IrCollections.copyList(exOdDamageMultipliers);
        normalOdSpRecovery = IrCollections.copyList(normalOdSpRecovery);
        exOdSpRecovery = IrCollections.copyList(exOdSpRecovery);
        normalOdTurnCounts = IrCollections.copyList(normalOdTurnCounts);
        exOdTurnCounts = IrCollections.copyList(exOdTurnCounts);
        funnelHitMultipliers = IrCollections.copyMap(funnelHitMultipliers);
    }
}
