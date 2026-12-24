package com.hbr.planner.model.ir;

import java.util.Map;
import java.util.Optional;

/**
 * 效果退出条件协议枚举。
 *
 * <p>常量与原始协议字符串一一对应，通过 {@link #rawValue()} 暴露原始值，
 * 通过 {@link #fromRaw(String)} 提供 O(1) 的反查能力。
 */
public enum EffectExitCond {

    /** 无退出条件。 */
    NONE("None"),
    /** 敌方回合结束时退出。 */
    ENEMY_TURN_END("EnemyTurnEnd"),
    /** 永久生效。 */
    ETERNAL("Eternal"),
    /** 我方回合结束时退出。 */
    PLAYER_TURN_END("PlayerTurnEnd"),
    /** 按次数退出。 */
    COUNT("Count"),
    /** 超越（OverDrive）结束时退出。 */
    OVER_DRIVE_END("OverDriveEnd"),
    /** 敌方回合开始时退出。 */
    ENEMY_TURN_START("EnemyTurnStart"),
    /** 单次生效后退出。 */
    ONE_SHOT("OneShot");

    private static final Map<String, EffectExitCond> BY_RAW =
            IrCollections.indexByRaw(values(), EffectExitCond::rawValue);

    private final String rawValue;

    EffectExitCond(String rawValue) {
        this.rawValue = rawValue;
    }

    /**
     * 返回该常量的原始协议值。
     *
     * @return 原始协议值
     */
    public String rawValue() {
        return rawValue;
    }

    /**
     * 按原始协议值解析枚举常量。
     *
     * @param raw 原始协议值，允许为 {@code null}
     * @return 精确匹配的枚举常量；未匹配时返回 {@link Optional#empty()}
     */
    public static Optional<EffectExitCond> fromRaw(String raw) {
        return IrCollections.findByRaw(BY_RAW, raw);
    }
}
