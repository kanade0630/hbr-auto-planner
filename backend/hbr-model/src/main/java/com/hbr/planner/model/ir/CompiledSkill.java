package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 编译后的技能。
 *
 * @param id            技能编号
 * @param label         技能标签
 * @param name          多语言名称
 * @param description   多语言描述
 * @param hitCount      命中数
 * @param targetType    目标类型，为 {@code null} 时取 {@link TargetType#NONE}
 * @param consumeType   消耗类型，为 {@code null} 时取 {@link ConsumeType#SP}
 * @param spCost        SP 消耗
 * @param maxLevel      最大等级
 * @param intervalTurn  间隔回合
 * @param restricted    是否受限
 * @param advSkill      是否为上级技能
 * @param useCountByRank 按稀有度区分的使用次数
 * @param costModifier  消耗修正，允许为 {@code null}
 * @param cond          条件表达式
 * @param iucCond       IUC 条件表达式
 * @param cardForm      卡面形态
 * @param skillHits     技能本体命中列表
 * @param preEffects    前置效果列表
 * @param attackParts   攻击部位列表
 * @param postEffects   后置效果列表
 */
public record CompiledSkill(
        int id,
        String label,
        LocalizedText name,
        LocalizedText description,
        int hitCount,
        TargetType targetType,
        ConsumeType consumeType,
        int spCost,
        int maxLevel,
        int intervalTurn,
        boolean restricted,
        boolean advSkill,
        List<Integer> useCountByRank,
        CostModifierIr costModifier,
        String cond,
        String iucCond,
        String cardForm,
        List<CompiledHit> skillHits,
        List<CompiledSkillPart> preEffects,
        List<CompiledSkillPart> attackParts,
        List<CompiledSkillPart> postEffects) {

    public CompiledSkill {
        label = IrCollections.emptyIfNull(label);
        targetType = targetType == null ? TargetType.NONE : targetType;
        consumeType = consumeType == null ? ConsumeType.SP : consumeType;
        useCountByRank = IrCollections.copyList(useCountByRank);
        cond = IrCollections.emptyIfNull(cond);
        iucCond = IrCollections.emptyIfNull(iucCond);
        cardForm = IrCollections.emptyIfNull(cardForm);
        skillHits = IrCollections.copyList(skillHits);
        preEffects = IrCollections.copyList(preEffects);
        attackParts = IrCollections.copyList(attackParts);
        postEffects = IrCollections.copyList(postEffects);
    }
}
