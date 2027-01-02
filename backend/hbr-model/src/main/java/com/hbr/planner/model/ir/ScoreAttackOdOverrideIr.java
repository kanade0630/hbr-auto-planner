package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 积分挑战超越（OverDrive）覆写编译产物。
 *
 * @param exMode              是否启用 EX 模式
 * @param odDamageMultipliers EX 各档位 OD 伤害倍率
 * @param odSpRecovery        EX 各档位开 OD 回复 SP
 * @param odTurnCounts        EX 各档位 OD 回合数
 * @param maxOdLevel          最大 OD 档位
 * @param perHitBps           各档位每次攻击命中基础 OD 基点（100 = 1.0%）
 * @param perStatusBps        各档位施加增益/减益状态时额外 OD 基点（100 = 1.0%）
 * @param perHitTakenBps      各档位敌方攻击命中我方成员时回复 OD 基点（100 = 1.0%）
 */
public record ScoreAttackOdOverrideIr(
        boolean exMode,
        List<Double> odDamageMultipliers,
        List<Integer> odSpRecovery,
        List<Integer> odTurnCounts,
        int maxOdLevel,
        List<Integer> perHitBps,
        List<Integer> perStatusBps,
        List<Integer> perHitTakenBps) {

    /** 兼容旧版 5 参数构造器，未指定基点列表时默认为空。 */
    public ScoreAttackOdOverrideIr(
            boolean exMode,
            List<Double> odDamageMultipliers,
            List<Integer> odSpRecovery,
            List<Integer> odTurnCounts,
            int maxOdLevel) {
        this(
                exMode,
                odDamageMultipliers,
                odSpRecovery,
                odTurnCounts,
                maxOdLevel,
                List.of(),
                List.of(),
                List.of());
    }

    public ScoreAttackOdOverrideIr {
        odDamageMultipliers = IrCollections.copyList(odDamageMultipliers);
        odSpRecovery = IrCollections.copyList(odSpRecovery);
        odTurnCounts = IrCollections.copyList(odTurnCounts);
        perHitBps = IrCollections.copyList(perHitBps);
        perStatusBps = IrCollections.copyList(perStatusBps);
        perHitTakenBps = IrCollections.copyList(perHitTakenBps);
    }

    /** 按当前 OD 槽量读取每 Hit 基础 OD 百分比；缺失或非正时回退至默认值。 */
    public double perHitPercentForGauge(double odGauge, double defaultPerHitPercent) {
        Integer bps = valueForGauge(perHitBps, odGauge);
        return (bps != null && bps > 0) ? bps / 100.0 : defaultPerHitPercent;
    }

    /** 按当前 OD 槽量读取施加增益/减益状态时额外 OD 百分比；缺失或非正时返回 0。 */
    public double perStatusPercentForGauge(double odGauge) {
        Integer bps = valueForGauge(perStatusBps, odGauge);
        return (bps != null && bps > 0) ? bps / 100.0 : 0.0;
    }

    /** 按当前 OD 槽量读取受击回复 OD 百分比；缺失或非正时返回 0。 */
    public double perHitTakenPercentForGauge(double odGauge) {
        Integer bps = valueForGauge(perHitTakenBps, odGauge);
        return (bps != null && bps > 0) ? bps / 100.0 : 0.0;
    }

    private static Integer valueForGauge(List<Integer> values, double odGauge) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        int index = Math.min(values.size() - 1, Math.max(0, (int) Math.floor(odGauge / 100.0)));
        return values.get(index);
    }
}
