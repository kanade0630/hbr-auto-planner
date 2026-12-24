package com.hbr.planner.simulator;

import com.hbr.planner.model.BattleMode;

/**
 * Immutable battle configuration shared by every simulation step.
 */
public record BattleContext(
        BattleMode mode,
        int partySize,
        int maxTurns,
        double initialOdGauge,
        double initialEnemyDp,
        double initialEnemyHp) {

    public BattleContext {
        if (mode == null) {
            throw new IllegalArgumentException("mode must not be null");
        }
        if (partySize <= 0) {
            throw new IllegalArgumentException("partySize must be positive: " + partySize);
        }
        if (maxTurns <= 0) {
            throw new IllegalArgumentException("maxTurns must be positive: " + maxTurns);
        }
        if (initialEnemyDp < 0 || initialEnemyHp < 0) {
            throw new IllegalArgumentException("enemy DP/HP must not be negative");
        }
        if (initialOdGauge < 0) {
            throw new IllegalArgumentException("initialOdGauge must not be negative");
        }
    }

    /**
     * Convenience factory for a standard high-score battle with a 6-member party.
     */
    public static BattleContext standard(BattleMode mode, int maxTurns, double enemyDp, double enemyHp) {
        return new BattleContext(mode, 6, maxTurns, 0.0, enemyDp, enemyHp);
    }
}
