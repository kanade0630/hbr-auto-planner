package com.hbr.planner.server.battle;

/** 敌方配置请求。 */
public record EnemySetupRequest(
        String enemyLabel,
        Integer enemyId,
        Double dummyDp,
        Double dummyHp,
        Integer paramBorder,
        Double atkRate,
        String scoreAttackBattleLabel,
        Integer enemySlotIndex) {

    /** 兼容既有 6 参数构造。 */
    public EnemySetupRequest(
            String enemyLabel,
            Integer enemyId,
            Double dummyDp,
            Double dummyHp,
            Integer paramBorder,
            Double atkRate) {
        this(enemyLabel, enemyId, dummyDp, dummyHp, paramBorder, atkRate, null, null);
    }
}
