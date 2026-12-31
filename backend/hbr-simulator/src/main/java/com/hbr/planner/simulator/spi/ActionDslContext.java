package com.hbr.planner.simulator.spi;

import java.util.Set;

/**
 * 单次行动期的 DSL 求值上下文补充参数。
 *
 * <p>承载仅在行动结算阶段才可知的瞬态信息（普通攻击标记、消耗 SP、是否命中弱点、
 * 目标弱点属性、目标敌方槽位与征服摩托等级），不写入持久战斗状态。</p>
 */
public record ActionDslContext(
        boolean attackNormal,
        int consumeSp,
        boolean hitWeak,
        Set<String> targetWeakNatureElements,
        int targetEnemySlot,
        int conquestBikeLevel) {

    /** 非行动期默认上下文（全部字段为零值，目标槽位为 -1 表示未指定）。 */
    public static final ActionDslContext NONE = new ActionDslContext(false, 0, false, Set.of(), -1, 0);

    public ActionDslContext {
        targetWeakNatureElements = (targetWeakNatureElements == null || targetWeakNatureElements.isEmpty())
                ? Set.of() : Set.copyOf(targetWeakNatureElements);
    }

    /** 兼容 5 参数构造器，征服摩托等级默认为 0。 */
    public ActionDslContext(
            boolean attackNormal,
            int consumeSp,
            boolean hitWeak,
            Set<String> targetWeakNatureElements,
            int targetEnemySlot) {
        this(attackNormal, consumeSp, hitWeak, targetWeakNatureElements, targetEnemySlot, 0);
    }
}
