package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 编译后的技能效果部位。
 *
 * @param label               部位标签
 * @param primitive           效果原子，必填非空
 * @param targetType          目标类型，为 {@code null} 时取 {@link TargetType#NONE}
 * @param weaponType          武器类型
 * @param elements            属性列表
 * @param power               威力列表
 * @param value               数值列表
 * @param strval              整数参数列表
 * @param dv                  等级差参数
 * @param diffForMax          最大等级差参数
 * @param multipliers         部位倍率
 * @param statWeights         属性权重
 * @param growth              成长列表
 * @param hits                命中列表
 * @param cond                条件表达式
 * @param hitCondition        命中条件表达式
 * @param targetCondition     目标条件表达式
 * @param specialStatusLabels 特殊状态标签列表
 * @param lifecycle           效果生命周期
 * @param branches            形态切换/条件分支等嵌套子技能列表（向后兼容，缺省为空列表）
 * @param strvalTexts         原始 {@code strval}/{@code sv} 中的字符串参数列表（向后兼容，缺省为空列表）
 * @param extraEffect         是否为额外效果（额外效果不随技能等级提升，缺省为 {@code false}）
 */
public record CompiledSkillPart(
        String label,
        EffectPrimitive primitive,
        TargetType targetType,
        String weaponType,
        List<String> elements,
        List<Double> power,
        List<Double> value,
        List<Integer> strval,
        int dv,
        int diffForMax,
        PartMultipliers multipliers,
        StatWeights statWeights,
        List<Double> growth,
        List<CompiledHit> hits,
        String cond,
        String hitCondition,
        String targetCondition,
        List<String> specialStatusLabels,
        EffectLifecycleIr lifecycle,
        List<CompiledSkill> branches,
        List<String> strvalTexts,
        Boolean extraEffect) {

    /**
     * 兼容旧版 21 参数构造器，{@code extraEffect} 默认取 {@code false}。
     */
    public CompiledSkillPart(
            String label,
            EffectPrimitive primitive,
            TargetType targetType,
            String weaponType,
            List<String> elements,
            List<Double> power,
            List<Double> value,
            List<Integer> strval,
            int dv,
            int diffForMax,
            PartMultipliers multipliers,
            StatWeights statWeights,
            List<Double> growth,
            List<CompiledHit> hits,
            String cond,
            String hitCondition,
            String targetCondition,
            List<String> specialStatusLabels,
            EffectLifecycleIr lifecycle,
            List<CompiledSkill> branches,
            List<String> strvalTexts) {
        this(
                label,
                primitive,
                targetType,
                weaponType,
                elements,
                power,
                value,
                strval,
                dv,
                diffForMax,
                multipliers,
                statWeights,
                growth,
                hits,
                cond,
                hitCondition,
                targetCondition,
                specialStatusLabels,
                lifecycle,
                branches,
                strvalTexts,
                false);
    }

    /**
     * 兼容旧版 19 参数构造器，{@code branches} 与 {@code strvalTexts} 默认取空不可变列表。
     */
    public CompiledSkillPart(
            String label,
            EffectPrimitive primitive,
            TargetType targetType,
            String weaponType,
            List<String> elements,
            List<Double> power,
            List<Double> value,
            List<Integer> strval,
            int dv,
            int diffForMax,
            PartMultipliers multipliers,
            StatWeights statWeights,
            List<Double> growth,
            List<CompiledHit> hits,
            String cond,
            String hitCondition,
            String targetCondition,
            List<String> specialStatusLabels,
            EffectLifecycleIr lifecycle) {
        this(
                label,
                primitive,
                targetType,
                weaponType,
                elements,
                power,
                value,
                strval,
                dv,
                diffForMax,
                multipliers,
                statWeights,
                growth,
                hits,
                cond,
                hitCondition,
                targetCondition,
                specialStatusLabels,
                lifecycle,
                List.of(),
                List.of());
    }

    /**
     * 兼容旧版 20 参数构造器，{@code strvalTexts} 默认取空不可变列表。
     */
    public CompiledSkillPart(
            String label,
            EffectPrimitive primitive,
            TargetType targetType,
            String weaponType,
            List<String> elements,
            List<Double> power,
            List<Double> value,
            List<Integer> strval,
            int dv,
            int diffForMax,
            PartMultipliers multipliers,
            StatWeights statWeights,
            List<Double> growth,
            List<CompiledHit> hits,
            String cond,
            String hitCondition,
            String targetCondition,
            List<String> specialStatusLabels,
            EffectLifecycleIr lifecycle,
            List<CompiledSkill> branches) {
        this(
                label,
                primitive,
                targetType,
                weaponType,
                elements,
                power,
                value,
                strval,
                dv,
                diffForMax,
                multipliers,
                statWeights,
                growth,
                hits,
                cond,
                hitCondition,
                targetCondition,
                specialStatusLabels,
                lifecycle,
                branches,
                List.of());
    }

    /** 返回召唤部位指向的子敌人标签；无字符串参数时返回空串。 */
    public String summonEnemyLabel() {
        for (String text : strvalTexts) {
            if (text != null && !text.isBlank()) {
                return text;
            }
        }
        return "";
    }

    public CompiledSkillPart {
        label = IrCollections.emptyIfNull(label);
        primitive = IrCollections.requireNonNull(primitive, "primitive 不能为空");
        targetType = targetType == null ? TargetType.NONE : targetType;
        weaponType = IrCollections.emptyIfNull(weaponType);
        elements = IrCollections.copyList(elements);
        power = IrCollections.copyList(power);
        value = IrCollections.copyList(value);
        strval = IrCollections.copyList(strval);
        growth = IrCollections.copyList(growth);
        hits = IrCollections.copyList(hits);
        cond = IrCollections.emptyIfNull(cond);
        hitCondition = IrCollections.emptyIfNull(hitCondition);
        targetCondition = IrCollections.emptyIfNull(targetCondition);
        specialStatusLabels = IrCollections.copyList(specialStatusLabels);
        branches = IrCollections.copyList(branches);
        strvalTexts = IrCollections.copyList(strvalTexts);
        extraEffect = Boolean.TRUE.equals(extraEffect);
    }
}
