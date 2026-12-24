package com.hbr.planner.model.ir;

/**
 * 领域（Zone）类效果的具体模式。
 */
public enum ZoneModMode {

    /** 设置领域。 */
    SET_ZONE,
    /** 领域等级提升。 */
    ZONE_UP,
    /** 领域等级永久提升。 */
    ZONE_UP_ETERNAL,
    /** 沙暴领域。 */
    SAND_STORM_ZONE,
    /** 稻田领域。 */
    RICE_FIELD_ZONE,
    /** 复苏领土。 */
    REVIVE_TERRITORY,
    /** 终夏领土。 */
    SUMMERS_END_TERRITORY
}
