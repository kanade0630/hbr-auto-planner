package com.hbr.planner.simulator;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.ir.CompiledPassive;
import java.util.ArrayList;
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
        int limitBreak,
        int initialSpBonus,
        String team,
        List<String> elements,
        OrbEnhancementConfig orbEnhancement) {

    public PartyMember {
        characterLabel = characterLabel == null ? "" : characterLabel;
        role = role == null ? "" : role;
        element = element == null ? "" : element;
        weaponType = weaponType == null ? "" : weaponType;
        team = team == null ? "" : team.trim();
        orbEnhancement = orbEnhancement == null ? OrbEnhancementConfig.NONE : orbEnhancement;
        if (elements == null || elements.isEmpty()) {
            elements = element.isEmpty() ? List.of() : List.of(element);
        } else {
            List<String> cleaned = new ArrayList<>(elements.size());
            for (String entry : elements) {
                if (entry != null) {
                    String trimmed = entry.trim();
                    if (!trimmed.isEmpty()) {
                        cleaned.add(trimmed);
                    }
                }
            }
            elements = List.copyOf(cleaned);
        }
        if (index < 0 || limitBreak < 0) {
            throw new IllegalArgumentException("成员索引和极限突破数不得为负数");
        }
        Objects.requireNonNull(stats, "stats must not be null");
        Objects.requireNonNull(equipment, "equipment must not be null");
        skills = List.copyOf(Objects.requireNonNull(skills, "skills must not be null"));
        passives = List.copyOf(Objects.requireNonNull(passives, "passives must not be null"));
    }

    /**
     * 兼容旧版 14 参构造器：宝珠强化等级默认全为 0。
     */
    public PartyMember(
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
            int limitBreak,
            int initialSpBonus,
            String team,
            List<String> elements) {
        this(
                index,
                characterLabel,
                styleId,
                role,
                element,
                weaponType,
                stats,
                skills,
                passives,
                equipment,
                limitBreak,
                initialSpBonus,
                team,
                elements,
                OrbEnhancementConfig.NONE);
    }

    /**
     * 兼容旧版 12 参构造器：部队标签默认为空串，元素列表由主属性推导。
     */
    public PartyMember(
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
            int limitBreak,
            int initialSpBonus) {
        this(
                index,
                characterLabel,
                styleId,
                role,
                element,
                weaponType,
                stats,
                skills,
                passives,
                equipment,
                limitBreak,
                initialSpBonus,
                "",
                List.of());
    }

    /**
     * 兼容旧版 11 参构造器：初始 SP 加成固定为 0，部队标签默认为空串。
     */
    public PartyMember(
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
        this(
                index,
                characterLabel,
                styleId,
                role,
                element,
                weaponType,
                stats,
                skills,
                passives,
                equipment,
                limitBreak,
                0,
                "",
                List.of());
    }
}
