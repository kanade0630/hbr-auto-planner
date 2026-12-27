package com.hbr.planner.server.web;

import java.util.List;
import java.util.Map;

/** 高分挑战场次下单个敌人槽位的真实数值摘要。 */
public record CatalogScoreAttackEnemyDto(
        int slotIndex,
        int id,
        String label,
        String nameJa,
        String nameZh,
        long dp,
        long hp,
        int paramBorder,
        double atkRate,
        int dpBarCount,
        int hpBarCount,
        List<Long> dpBars,
        List<Long> hpBars,
        Map<String, Integer> rawResistances,
        List<String> absorbElements,
        List<String> shieldElements,
        Double shieldDefUpRate) {
}
