package com.hbr.planner.simulator;

import com.hbr.planner.core.BattleMath;
import java.util.Objects;

/**
 * Deterministic turn-by-turn battle state machine.
 *
 * <p>Phase 0 only models the skeleton: state initialization plus natural SP recovery. Both entry
 * points are pure, they never mutate the state passed in.
 */
public final class BattleSimulator {

    private static final int INITIAL_SP = 0;

    private static final int SP_RECOVERY_PER_TURN = 2;

    private static final int SP_MAX = 20;

    private static final int FRONT_SLOTS = 3;

    /**
     * Builds the initial state for the given battle configuration.
     */
    public BattleRuntimeState initialState(BattleContext ctx) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        int partySize = ctx.partySize();
        int[] sp = new int[partySize];
        int[] frontSlots = new int[partySize];
        for (int index = 0; index < partySize; index++) {
            sp[index] = INITIAL_SP;
            frontSlots[index] = index < FRONT_SLOTS ? 1 : 0;
        }
        double[] enemyDp = {ctx.initialEnemyDp()};
        double[] enemyHp = {ctx.initialEnemyHp()};
        return new BattleRuntimeState(sp, frontSlots, enemyDp, enemyHp, 0, 0.0, ctx.initialOdGauge());
    }

    /**
     * Advances the battle by one turn and returns a brand-new state.
     *
     * <p>The supplied state is never mutated: the returned state owns cloned primitive arrays.
     */
    public BattleRuntimeState stepTurn(BattleContext ctx, BattleRuntimeState current) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(current, "current must not be null");

        BattleRuntimeState next = current.copy();
        for (int index = 0; index < next.partySize(); index++) {
            int recovered = (int) BattleMath.clamp(
                    next.sp(index) + SP_RECOVERY_PER_TURN, 0, SP_MAX);
            next = next.withSp(index, recovered);
        }
        return next.withTurn(current.turn() + 1);
    }
}
