package com.hbr.planner.server.web;

import java.util.List;

/** 高分挑战单场战斗与关联敌人清单。 */
public record CatalogScoreAttackBattleDto(
        int id,
        String label,
        int difficulty,
        String difficultyNameJa,
        String difficultyNameZh,
        boolean ex,
        int turnLimit,
        List<CatalogScoreAttackEnemyDto> enemies) {
}
