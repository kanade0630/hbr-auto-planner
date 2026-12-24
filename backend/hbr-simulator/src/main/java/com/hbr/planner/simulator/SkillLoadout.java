package com.hbr.planner.simulator;

import com.hbr.planner.model.ir.CompiledSkill;
import java.util.Objects;

/** 成员技能配置及剩余可用次数。 */
public record SkillLoadout(CompiledSkill skill, int level, int useCount) {

    public SkillLoadout {
        Objects.requireNonNull(skill, "skill must not be null");
        if (level < 1) {
            throw new IllegalArgumentException("技能等级必须大于等于 1");
        }
        if (useCount < -1) {
            throw new IllegalArgumentException("技能次数必须大于等于 -1");
        }
    }
}
