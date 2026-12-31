package com.hbr.planner.simulator.spi;

import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.TurnKind;

/** 状态与修正量计算扩展点。 */
public interface StatusEngine {

    void apply(BattleContext ctx, MutableBattleState st, StatusApplication application);

    ModifierSnapshot modifiersFor(
            BattleContext ctx,
            MutableBattleState st,
            int attackerIndex,
            AttackProfile profile);

    void onAttackSkillUsed(
            BattleContext ctx,
            MutableBattleState st,
            int attackerIndex,
            AttackProfile profile);

    void onPlayerTurnEnd(BattleContext ctx, MutableBattleState st, TurnKind turnKind, int actorMask);

    /**
     * 敌方回合开始时触发的状态衰减钩子，默认空实现以保持历史实现兼容。
     */
    default void onEnemyTurnStart(BattleContext ctx, MutableBattleState st) {
    }

    /**
     * OverDrive 结束时触发的状态清理钩子（清理 {@code OVER_DRIVE_END} 退出条件状态），默认空实现以保持历史实现兼容。
     */
    default void onOverDriveEnd(BattleContext ctx, MutableBattleState st) {
    }

    void onEnemyTurnEnd(BattleContext ctx, MutableBattleState st);

    int dispel(
            BattleContext ctx,
            MutableBattleState st,
            int targetIndex,
            boolean buffs,
            boolean debuffs,
            int maxCount);

    /**
     * 尝试为指定敌方目标消耗一次承伤上限保护。
     *
     * @param ctx              战斗上下文
     * @param st               可变战斗状态
     * @param enemyTargetIndex 敌方目标索引
     * @return 返回 {@code true} 表示已消耗一次承伤上限保护；默认实现不提供保护，返回 {@code false}
     */
    default boolean consumeTakenDamageLimit(
            BattleContext ctx, MutableBattleState st, int enemyTargetIndex) {
        return false;
    }

    /**
     * 群攻命中除首目标外的额外敌方槽位时，仅递减该敌方槽位上的按次（COUNT）减益状态。
     */
    default void onAdditionalEnemyHit(
            BattleContext ctx, MutableBattleState st, int enemyTargetIndex) {
    }
}
