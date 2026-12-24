package com.hbr.planner.model.ir;

/**
 * 超越（OverDrive）槽增减类效果的具体模式。
 */
public enum OdModifyMode {

    /** 超越点数增加。 */
    POINT_UP,
    /** 超越点数减少。 */
    POINT_DOWN,
    /** 依据命中数增加超越点数。 */
    POINT_UP_BY_HIT,
    /** 依据 Token 增加超越点数。 */
    POINT_UP_BY_TOKEN,
    /** 超越倍率提升。 */
    RATE_UP,
    /** 超越倍率降低。 */
    RATE_DOWN,
    /** 降低超越消耗。 */
    REDUCE_CONSUME
}
