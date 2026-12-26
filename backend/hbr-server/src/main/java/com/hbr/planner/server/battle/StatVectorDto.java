package com.hbr.planner.server.battle;

import com.hbr.planner.core.stat.SixStats;

/** 六维白值 DTO。 */
public record StatVectorDto(double str, double dex, double vit, double spr, double intel, double luck) {

    public static final StatVectorDto ZERO = new StatVectorDto(0, 0, 0, 0, 0, 0);

    public SixStats toSixStats() {
        return new SixStats(str, dex, vit, spr, intel, luck);
    }

    public static StatVectorDto fromSixStats(SixStats stats) {
        SixStats value = stats == null ? SixStats.ZERO : stats;
        return new StatVectorDto(value.str(), value.dex(), value.vit(), value.spr(), value.intel(), value.luck());
    }
}
