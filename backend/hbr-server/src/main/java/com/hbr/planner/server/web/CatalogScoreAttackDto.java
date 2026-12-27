package com.hbr.planner.server.web;

import java.util.List;

/** 高分挑战单期摘要与场次/词条明细。 */
public record CatalogScoreAttackDto(
        int id,
        String label,
        String nameJa,
        String nameZh,
        boolean hasEx,
        int maxRules,
        String primaryBossNameJa,
        String primaryBossNameZh,
        List<String> previewWeaknesses,
        List<String> previewResistances,
        List<CatalogScoreAttackBattleDto> battles,
        List<CatalogScoreAttackRuleDto> rules) {
}
