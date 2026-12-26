package com.hbr.planner.server.battle;

/** 敌方配置请求。 */
public record EnemySetupRequest(
        String enemyLabel,
        Integer enemyId,
        Double dummyDp,
        Double dummyHp,
        Integer paramBorder,
        Double atkRate) {
}
