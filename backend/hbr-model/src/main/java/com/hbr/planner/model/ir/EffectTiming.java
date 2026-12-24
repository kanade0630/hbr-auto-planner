package com.hbr.planner.model.ir;

import java.util.Map;
import java.util.Optional;

/**
 * 效果触发时机协议枚举。
 *
 * <p>常量与原始协议字符串一一对应，通过 {@link #rawValue()} 暴露原始值，
 * 通过 {@link #fromRaw(String)} 提供 O(1) 的反查能力。
 */
public enum EffectTiming {

    /** 无触发时机。 */
    NONE("None"),
    /** 我方回合开始时。 */
    ON_PLAYER_TURN_START("OnPlayerTurnStart"),
    /** 每回合触发。 */
    ON_EVERY_TURN("OnEveryTurn"),
    /** 首次战斗开始时。 */
    ON_FIRST_BATTLE_START("OnFirstBattleStart"),
    /** 超越（OverDrive）开始时。 */
    ON_OVERDRIVE_START("OnOverdriveStart"),
    /** 战斗开始时。 */
    ON_BATTLE_START("OnBattleStart"),
    /** 敌方回合开始时。 */
    ON_ENEMY_TURN_START("OnEnemyTurnStart"),
    /** 战斗胜利时。 */
    ON_BATTLE_WIN("OnBattleWin"),
    /** 追加回合开始时。 */
    ON_ADDITIONAL_TURN_START("OnAdditionalTurnStart"),
    /** 每回合触发（含特殊回合）。 */
    ON_EVERY_TURN_INCLUDE_SPECIAL("OnEveryTurnIncludeSpecial");

    private static final Map<String, EffectTiming> BY_RAW =
            IrCollections.indexByRaw(values(), EffectTiming::rawValue);

    private final String rawValue;

    EffectTiming(String rawValue) {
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
    public static Optional<EffectTiming> fromRaw(String raw) {
        return IrCollections.findByRaw(BY_RAW, raw);
    }
}
