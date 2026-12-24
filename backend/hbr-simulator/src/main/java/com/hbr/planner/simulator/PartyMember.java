package com.hbr.planner.simulator;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.ir.CompiledPassive;
import java.util.List;
import java.util.Objects;

/** 我方队伍成员配置。 */
public record PartyMember(
        int index,
        String characterLabel,
        int styleId,
        String role,
        String element,
        String weaponType,
        MemberStats stats,
        List<SkillLoadout> skills,
        List<CompiledPassive> passives,
        EquipmentConfig equipment,
        int limitBreak) {

    public PartyMember {
        characterLabel = characterLabel == null ? "" : characterLabel;
        role = role == null ? "" : role;
        element = element == null ? "" : element;
        weaponType = weaponType == null ? "" : weaponType;
        if (index < 0 || limitBreak < 0) {
            throw new IllegalArgumentException("成员索引和极限突破数不得为负数");
        }
        Objects.requireNonNull(stats, "stats must not be null");
        Objects.requireNonNull(equipment, "equipment must not be null");
        skills = List.copyOf(Objects.requireNonNull(skills, "skills must not be null"));
        passives = List.copyOf(Objects.requireNonNull(passives, "passives must not be null"));
    }
}
