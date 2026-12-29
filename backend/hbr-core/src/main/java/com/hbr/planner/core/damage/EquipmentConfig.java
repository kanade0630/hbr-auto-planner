package com.hbr.planner.core.damage;

/**
 * 装备加成配置。
 *
 * @param ring             属性戒指，+10%
 * @param silverNecklace   星战 / 银冰项链，+10%
 * @param hpEarring        HP/DP 耳环，按 {@link com.hbr.planner.core.BattleMath#earringRate(int)} 计算
 * @param hitCount         驱动耳环倍率的 hit 数；装备 HP/DP 耳环时必须为正数
 * @param odEarringPercent 快捷 OD 耳环上限百分比（非负有限数，例如 15.0 表示 10 hit 时 +15%，1 hit 时 +5%）
 * @param breakNecklace    破坏项链开关，开启后额外 +10% 破坏率
 */
public record EquipmentConfig(
        boolean ring,
        boolean silverNecklace,
        boolean hpEarring,
        int hitCount,
        double odEarringPercent,
        boolean breakNecklace) {

    /** 兼容旧版 4 参构造器，快捷 OD 耳环与破坏项链默认关闭。 */
    public EquipmentConfig(boolean ring, boolean silverNecklace, boolean hpEarring, int hitCount) {
        this(ring, silverNecklace, hpEarring, hitCount, 0.0, false);
    }

    public EquipmentConfig {
        DamageValidation.requireNonNegative(hitCount, "hitCount");
        DamageValidation.requireFinite(odEarringPercent, "odEarringPercent");
        DamageValidation.requireNonNegative(odEarringPercent, "odEarringPercent");
        if (hpEarring && hitCount <= 0) {
            throw new IllegalArgumentException("hitCount must be positive when the HP/DP earring is equipped: "
                    + hitCount);
        }
    }
}
