package com.hbr.planner.server.web;

import com.hbr.planner.simulator.BattleRuntimeState;
import java.util.ArrayList;
import java.util.List;

/** 战斗状态快照。 */
public record BattleStateSnapshot(
        int turn,
        int subTurn,
        String turnKind,
        int[] sp,
        int[] ep,
        double[] dp,
        double[] hp,
        int[] token,
        int[] order,
        int[] skillUses,
        int[] skillUseOffsets,
        double odGauge,
        int activeOdLevel,
        int odTurnsRemaining,
        int[] pendingOdQueue,
        int pendingOdCount,
        int extraTurnMask,
        int barIndex,
        double enemyDp,
        double enemyHp,
        double breakRate,
        boolean broken,
        int elementShieldRemaining,
        int statusCount,
        int[] statusIds,
        double[] statusValues,
        int[] statusRemainings,
        int[] statusOwners,
        int[] statusTargets,
        boolean[] statusIsPassive,
        int[] statusExitConds,
        List<StatusEntrySnapshot> statuses,
        double totalDamage,
        double maxSingleDamage) {

    public static BattleStateSnapshot from(BattleRuntimeState state) {
        List<StatusEntrySnapshot> statuses = new ArrayList<>();
        int[] ids = state.statusIds();
        double[] values = state.statusValues();
        int[] remainings = state.statusRemainings();
        int[] owners = state.statusOwners();
        int[] targets = state.statusTargets();
        boolean[] passive = state.statusIsPassive();
        int[] exits = state.statusExitConds();
        for (int index = 0; index < state.statusCount(); index++) {
            statuses.add(new StatusEntrySnapshot(ids[index], values[index], remainings[index],
                    owners[index], targets[index], passive[index], exits[index]));
        }
        return new BattleStateSnapshot(state.turn(), state.subTurn(), state.turnKind().name(),
                state.sp(), state.ep(), state.dp(), state.hp(), state.token(), state.order(),
                state.skillUses(), state.skillUseOffsets(), state.odGauge(), state.activeOdLevel(),
                state.odTurnsRemaining(), state.pendingOdQueue(), state.pendingOdCount(),
                state.extraTurnMask(), state.barIndex(), state.enemyDp(), state.enemyHp(),
                state.breakRate(), state.broken(), state.elementShieldRemaining(), state.statusCount(),
                ids, values, remainings, owners, targets, passive, exits, List.copyOf(statuses),
                state.totalDamage(), state.maxSingleDamage());
    }
}
