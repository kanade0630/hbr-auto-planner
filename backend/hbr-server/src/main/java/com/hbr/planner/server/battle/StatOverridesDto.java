package com.hbr.planner.server.battle;

import com.hbr.planner.core.stat.StatOverrides;

/** 白值覆盖 DTO。 */
public record StatOverridesDto(Double str, Double dex, Double vit, Double spr, Double intel, Double luck,
        Double dp, Double hp) {

    public StatOverrides toStatOverrides() {
        return new StatOverrides(str, dex, vit, spr, intel, luck, dp, hp);
    }
}
