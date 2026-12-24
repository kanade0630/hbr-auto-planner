package com.hbr.planner.simulator.spi;

import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.TurnLogEntry;
import java.util.List;

/** 技能效果应用扩展点。 */
public interface EffectApplier {

    void applyPart(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            List<TurnLogEntry> log);
}
