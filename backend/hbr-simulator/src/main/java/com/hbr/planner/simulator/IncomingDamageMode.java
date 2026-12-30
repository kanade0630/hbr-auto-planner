package com.hbr.planner.simulator;

/**
 * 敌方回合对我方承伤的结算口径。
 */
public enum IncomingDamageMode {
    /** 禁用我方承伤结算，仅保留兼容行为。 */
    DISABLED,
    /** 默认按理论均伤结算我方受击伤害。 */
    AVERAGE,
    /** 按上限浮动倍率（1.1× 均伤）保守校验生存能力。 */
    MAX_ROLL
}
