package com.hbr.planner.simulator.spi;

import java.util.List;
import java.util.Objects;

/** 攻击技能解析视图。 */
public record AttackProfile(
        int skillId,
        String weaponType,
        List<String> elements,
        int hitCount,
        boolean isNormalAttack,
        int targetIndex) {

    public AttackProfile {
        weaponType = weaponType == null ? "" : weaponType;
        elements = List.copyOf(Objects.requireNonNull(elements, "elements must not be null"));
    }
}
