package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 编译后的积分挑战。
 *
 * @param exOdOverride EX 超越覆写，允许为 {@code null}
 */
public record CompiledScoreAttack(
        int id,
        String label,
        LocalizedText name,
        LocalizedText description,
        ScoreAttackCalcIr scoreCalc,
        ScoreAttackOdOverrideIr exOdOverride,
        int maxRules,
        List<ScoreAttackBattleIr> battles,
        List<ScoreAttackRuleIr> rules) {

    public CompiledScoreAttack {
        label = IrCollections.emptyIfNull(label);
        battles = IrCollections.copyList(battles);
        rules = IrCollections.copyList(rules);
    }
}
