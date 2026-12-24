package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 属性护盾编译产物。
 */
public record ElementShieldIr(double defUpRate, long damageLimit, List<String> elements) {

    public ElementShieldIr {
        elements = IrCollections.copyList(elements);
    }
}
