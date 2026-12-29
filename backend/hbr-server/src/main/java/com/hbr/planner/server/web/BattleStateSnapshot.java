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
        double maxSingleDamage,
        int[] fireMark,
        int[] iceMark,
        int[] lightMark,
        int[] thunderMark,
        int[] darkMark,
        boolean[] reinforcedMode,
        String[] reinforcedElement,
        boolean[] divineMightMode,
        boolean[] enemyAlive,
        String[] enemyLabels,
        int[] enemyBarIndices,
        double[] enemyDps,
        double[] enemyHps,
        double[] enemyBreakRates,
        boolean[] enemyBrokens,
        int[] enemyElementShieldRemainings,
        double[] enemyInscriptionDamages,
        int[] enemyInscriptionHits,
        double synchroGauge,
        boolean synchroBurstActive,
        boolean synchroFullOdGranted,
        boolean synchroBacklineActionUnlocked) {

    /** 兼容旧版 34 参构造器，新增 P2/P3 状态字段默认为空数组及 0/false。 */
    public BattleStateSnapshot(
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
        this(turn, subTurn, turnKind, sp, ep, dp, hp, token, order, skillUses, skillUseOffsets,
                odGauge, activeOdLevel, odTurnsRemaining, pendingOdQueue, pendingOdCount,
                extraTurnMask, barIndex, enemyDp, enemyHp, breakRate, broken,
                elementShieldRemaining, statusCount, statusIds, statusValues, statusRemainings,
                statusOwners, statusTargets, statusIsPassive, statusExitConds, statuses,
                totalDamage, maxSingleDamage,
                new int[0], new int[0], new int[0], new int[0], new int[0],
                new boolean[0], new String[0], new boolean[0],
                new boolean[0], new String[0], new int[0],
                new double[0], new double[0], new double[0],
                new boolean[0], new int[0],
                new double[0], new int[0],
                0.0, false, false, false);
    }

    /** 从运行时战斗状态构建完整快照（包含 P2/P3 属性印记、强化/神威模式、多敌与同步率字段）。 */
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
                state.totalDamage(), state.maxSingleDamage(),
                state.fireMark(), state.iceMark(), state.lightMark(), state.thunderMark(),
                state.darkMark(), state.reinforcedMode(), state.reinforcedElement(),
                state.divineMightMode(), state.enemyAlive(), state.enemyLabels(),
                state.enemyBarIndices(), state.enemyDps(), state.enemyHps(),
                state.enemyBreakRates(), state.enemyBrokens(), state.enemyElementShieldRemainings(),
                state.enemyInscriptionDamages(), state.enemyInscriptionHitsArr(),
                state.synchroGauge(), state.synchroBurstActive(), state.synchroFullOdGranted(),
                state.synchroBacklineActionUnlocked());
    }
}
