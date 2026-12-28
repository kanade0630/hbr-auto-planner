package com.hbr.planner.model.ir;

/**
 * 饰品等实体的随机/条件属性加成条目。
 *
 * @param type      属性类型（如 {@code Sp}、{@code Luck}）
 * @param value     属性加成数值
 * @param condition DSL 条件表达式，无条件时为空串
 */
public record ConditionalStatBonus(String type, double value, String condition) {

    public ConditionalStatBonus {
        type = IrCollections.emptyIfNull(type);
        condition = IrCollections.emptyIfNull(condition);
    }
}
