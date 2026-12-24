package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 编译后的敌人。
 *
 * @param elementShield 属性护盾，允许为 {@code null}
 */
public record CompiledEnemy(
        int id,
        String label,
        LocalizedText name,
        EnemyBaseParamIr baseParam,
        EnemyResistancesIr resistances,
        List<EnemyBarIr> dpBars,
        List<EnemyBarIr> hpBars,
        int extraSp,
        ElementShieldIr elementShield,
        List<CompiledSkill> skills,
        List<EnemyPatternEntryIr> pattern) {

    public CompiledEnemy {
        label = IrCollections.emptyIfNull(label);
        dpBars = IrCollections.copyList(dpBars);
        hpBars = IrCollections.copyList(hpBars);
        skills = IrCollections.copyList(skills);
        pattern = IrCollections.copyList(pattern);
    }
}
