package com.hbr.planner.model.ir;

/**
 * DP 回复类效果的具体模式。
 */
public enum HealDpMode {

    /** 固定值回复。 */
    FLAT,
    /** 按比例回复。 */
    RATE,
    /** 复活并固定值回复。 */
    REVIVE_FLAT,
    /** 复活并按比例回复。 */
    REVIVE_RATE,
    /** 依据造成伤害回复。 */
    BY_DAMAGE,
    /** 持续再生回复。 */
    REGENERATION,
    /** 回复量提升。 */
    HEAL_AMOUNT_UP,
    /** 回复量降低。 */
    HEAL_AMOUNT_DOWN,
    /** 腐蚀（反向回复）。 */
    CORROSION,
    /** 海德触手回复。 */
    HYDE_FEELER_HEAL
}
