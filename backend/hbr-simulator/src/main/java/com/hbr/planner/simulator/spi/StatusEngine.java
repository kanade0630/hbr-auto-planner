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

    void onEnemyTurnEnd(BattleContext ctx, MutableBattleState st);

    int dispel(
            BattleContext ctx,
            MutableBattleState st,
            int targetIndex,
            boolean buffs,
            boolean debuffs,
            int maxCount);
}
