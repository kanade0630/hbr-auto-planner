package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 积分挑战单场战斗编译产物。
 */
public record ScoreAttackBattleIr(
        int id,
        String label,
        int difficulty,
        LocalizedText difficultyName,
        int difficultyScore,
        int recommendScore,
        List<String> enemyLabels,
        List<Integer> borderList,
        List<Long> dpList,
        List<Long> hpList,
        List<Double> atkRateList,
        int turnLimit) {

    public ScoreAttackBattleIr {
        label = IrCollections.emptyIfNull(label);
        enemyLabels = IrCollections.copyList(enemyLabels);
        borderList = IrCollections.copyList(borderList);
        dpList = IrCollections.copyList(dpList);
        hpList = IrCollections.copyList(hpList);
        atkRateList = IrCollections.copyList(atkRateList);
    }
}
