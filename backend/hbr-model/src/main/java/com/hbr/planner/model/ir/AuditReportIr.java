package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 编译期审计报告（零缺口门禁模型）。
 *
 * <p>{@link #gatePassed()} 是唯一门禁判定入口：只有全部 7 个错误列表为空时才视为通过。
 */
public record AuditReportIr(
        int totalSkillTypesCataloged,
        int mappedSkillTypeCount,
        int totalDslExpressionsAudited,
        List<String> unmappedSkillTypes,
        List<String> unknownDslSymbols,
        List<String> dslParseErrors,
        List<String> unknownTimings,
        List<String> unknownExitConds,
        List<String> unknownTargetTypes,
        List<String> unknownConsumeTypes,
        List<StatefulMechanicEntry> statefulMechanics) {

    public AuditReportIr {
        unmappedSkillTypes = IrCollections.copyList(unmappedSkillTypes);
        unknownDslSymbols = IrCollections.copyList(unknownDslSymbols);
        dslParseErrors = IrCollections.copyList(dslParseErrors);
        unknownTimings = IrCollections.copyList(unknownTimings);
        unknownExitConds = IrCollections.copyList(unknownExitConds);
        unknownTargetTypes = IrCollections.copyList(unknownTargetTypes);
        unknownConsumeTypes = IrCollections.copyList(unknownConsumeTypes);
        statefulMechanics = IrCollections.copyList(statefulMechanics);
    }

    /**
     * 判定零缺口门禁是否通过。
     *
     * @return 全部 7 个错误列表均为空时返回 {@code true}；{@code statefulMechanics} 不参与判定
     */
    public boolean gatePassed() {
        return unmappedSkillTypes.isEmpty()
                && unknownDslSymbols.isEmpty()
                && dslParseErrors.isEmpty()
                && unknownTimings.isEmpty()
                && unknownExitConds.isEmpty()
                && unknownTargetTypes.isEmpty()
                && unknownConsumeTypes.isEmpty();
    }
}
