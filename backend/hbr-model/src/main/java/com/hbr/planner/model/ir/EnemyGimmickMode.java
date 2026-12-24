package com.hbr.planner.model.ir;

/**
 * 敌方护盾与召唤类效果的具体模式。
 */
public enum EnemyGimmickMode {

    /** 召唤。 */
    SUMMON,
    /** 复苏属性护盾。 */
    REVIVE_ESHIELD,
    /** 无视属性护盾属性。 */
    IGNORE_ESHIELD_ELEMENT,
    /** 回复属性护盾。 */
    HEAL_ESHIELD,
    /** 倒计时开始。 */
    COUNTDOWN_START
}
