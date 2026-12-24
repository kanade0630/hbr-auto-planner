package com.hbr.planner.simulator.spi;

import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.TurnLogEntry;
import java.util.List;
import java.util.Optional;

/** 行动合法性校验与结算扩展点。 */
public interface ActionResolver {

    Optional<String> validate(BattleContext ctx, MutableBattleState st, ActionChoice choice);

    ActionOutcome resolve(
            BattleContext ctx,
            MutableBattleState st,
            ActionChoice choice,
            List<TurnLogEntry> log);
}
