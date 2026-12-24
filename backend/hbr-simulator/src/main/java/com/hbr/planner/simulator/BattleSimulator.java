package com.hbr.planner.simulator;

import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.spi.ActionResolver;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.StatusEngine;
import com.hbr.planner.simulator.spi.TurnFlow;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import com.hbr.planner.simulator.turn.DefaultTurnFlow;
import java.util.Objects;

/** 模拟器组装根。 */
public final class BattleSimulator {

    private final StatusEngine statusEngine;
    private final EffectApplier effectApplier;
    private final ActionResolver actionResolver;
    private final TurnFlow turnFlow;

    /** 使用 Phase 3 默认桩实现构造模拟器。 */
    public BattleSimulator() {
        StatusEngine status = new DefaultStatusEngine();
        this.statusEngine = status;
        this.effectApplier = new DefaultEffectApplier(status);
        this.actionResolver = new DefaultActionResolver(status, effectApplier);
        this.turnFlow = new DefaultTurnFlow(status, actionResolver, effectApplier);
    }

    /** 使用自定义 SPI 实现构造模拟器。 */
    public BattleSimulator(
            StatusEngine statusEngine,
            EffectApplier effectApplier,
            ActionResolver actionResolver,
            TurnFlow turnFlow) {
        this.statusEngine = Objects.requireNonNull(statusEngine, "statusEngine must not be null");
        this.effectApplier = Objects.requireNonNull(effectApplier, "effectApplier must not be null");
        this.actionResolver = Objects.requireNonNull(actionResolver, "actionResolver must not be null");
        this.turnFlow = Objects.requireNonNull(turnFlow, "turnFlow must not be null");
    }

    public StatusEngine statusEngine() {
        return statusEngine;
    }

    public EffectApplier effectApplier() {
        return effectApplier;
    }

    public ActionResolver actionResolver() {
        return actionResolver;
    }

    public TurnFlow turnFlow() {
        return turnFlow;
    }

    public BattleRuntimeState initialState(BattleContext ctx) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        return new MutableBattleState(ctx).freeze();
    }

    public TurnResult stepTurn(BattleContext ctx, BattleRuntimeState state, TurnDecision decision) {
        return turnFlow.step(ctx, state, decision);
    }

    public TurnResult stepTurn(BattleContext ctx, BattleRuntimeState state) {
        return stepTurn(ctx, state, TurnDecision.empty());
    }
}
