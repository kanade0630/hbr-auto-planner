package com.hbr.planner.server.battle;

import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.ScoreAttackBattleIr;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.simulator.EnemySetup;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** 高分挑战场次与敌方数值缩放/分类工具。 */
public final class EnemyBattleScaling {

    private EnemyBattleScaling() {
    }

    /** 按场次覆写解析后的敌方 DP/HP 血条、属性边界与攻击倍率。 */
    public record ResolvedBattleEnemy(
            List<EnemyBarIr> dpBars,
            List<EnemyBarIr> hpBars,
            int paramBorder,
            double atkRate) {
    }

    /** 结合编译敌人基础定义与高分挑战场次覆写列表解析真实数值。 */
    public static ResolvedBattleEnemy resolve(CompiledEnemy compiled, ScoreAttackBattleIr battle, int slotIndex) {
        Objects.requireNonNull(compiled, "compiled must not be null");
        Objects.requireNonNull(battle, "battle must not be null");

        EnemySetup base = EnemySetup.fromCompiled(compiled);
        int statIndex = resolveStatIndex(battle, slotIndex);
        long dpOverride = slotValueLong(battle.dpList(), statIndex);
        long hpOverride = slotValueLong(battle.hpList(), statIndex);
        Integer borderOverride = slotValueInt(battle.borderList(), statIndex);
        Double atkRateOverride = slotValueDouble(battle.atkRateList(), statIndex);

        List<EnemyBarIr> dpBars = scaleBars(base.dpBars(), "dp", compiled.label(), dpOverride);
        List<EnemyBarIr> hpBars = scaleBars(base.hpBars(), "hp", compiled.label(), hpOverride);
        int paramBorder = borderOverride != null ? borderOverride : base.paramBorder();
        double atkRate = atkRateOverride != null ? atkRateOverride : base.atkRate();
        return new ResolvedBattleEnemy(dpBars, hpBars, paramBorder, atkRate);
    }

    /**
     * 部分双敌场次使用 3 槽阵型数组 {@code [0, val1, val2]} 表示左右两翼敌人，
     * 首槽全为 0 时需按 {@code slotIndex + 1} 对齐数值索引。
     */
    private static int resolveStatIndex(ScoreAttackBattleIr battle, int slotIndex) {
        if (battle.enemyLabels().size() == 2) {
            boolean slot0Empty = slotValueInt(battle.borderList(), 0) == null
                    && slotValueLong(battle.hpList(), 0) == 0L
                    && slotValueLong(battle.dpList(), 0) == 0L
                    && slotValueDouble(battle.atkRateList(), 0) == null;
            boolean sideOccupied = slotValueInt(battle.borderList(), 1) != null
                    || slotValueLong(battle.hpList(), 1) > 0L
                    || slotValueLong(battle.dpList(), 1) > 0L
                    || slotValueDouble(battle.atkRateList(), 1) != null;
            if (slot0Empty && sideOccupied) {
                return slotIndex + 1;
            }
        }
        return slotIndex;
    }

    /** 判断该场次是否为 EX 战。 */
    public static boolean isExBattle(ScoreAttackBattleIr battle) {
        if (battle == null) {
            return false;
        }
        String diffJa = battle.difficultyName() == null || battle.difficultyName().ja() == null
                ? ""
                : battle.difficultyName().ja().trim();
        if ("EX".equalsIgnoreCase(diffJa)) {
            return true;
        }
        return battle.label().toUpperCase(Locale.ROOT).contains("_EX");
    }

    /** 判断该词条是否为 EX 专属词条。 */
    public static boolean isExRule(ScoreAttackRuleIr rule) {
        return rule != null && rule.label().toUpperCase(Locale.ROOT).contains("_EX_");
    }

    private static List<EnemyBarIr> scaleBars(
            List<EnemyBarIr> baseBars, String kind, String defaultLabel, long overrideValue) {
        if (overrideValue <= 0L) {
            return List.copyOf(baseBars);
        }
        if (baseBars.isEmpty()) {
            return List.of(new EnemyBarIr(kind, overrideValue, defaultLabel, false));
        }
        EnemyBarIr first = baseBars.getFirst();
        if (baseBars.size() == 1) {
            return List.of(new EnemyBarIr(first.kind(), overrideValue, first.groupLabel(), first.inherit()));
        }
        long firstVal = first.value();
        boolean allEqual = baseBars.stream().allMatch(bar -> bar.value() == firstVal);
        List<EnemyBarIr> result = new ArrayList<>(baseBars.size());
        if (allEqual || firstVal <= 0L) {
            for (EnemyBarIr bar : baseBars) {
                result.add(new EnemyBarIr(bar.kind(), overrideValue, bar.groupLabel(), bar.inherit()));
            }
            return List.copyOf(result);
        }
        double ratio = (double) overrideValue / (double) firstVal;
        for (EnemyBarIr bar : baseBars) {
            long scaled = Math.max(1L, Math.round(bar.value() * ratio));
            result.add(new EnemyBarIr(bar.kind(), scaled, bar.groupLabel(), bar.inherit()));
        }
        return List.copyOf(result);
    }

    private static long slotValueLong(List<Long> values, int slotIndex) {
        if (values == null || slotIndex < 0 || slotIndex >= values.size()) {
            return 0L;
        }
        Long value = values.get(slotIndex);
        return value != null && value > 0L ? value : 0L;
    }

    private static Integer slotValueInt(List<Integer> values, int slotIndex) {
        if (values == null || slotIndex < 0 || slotIndex >= values.size()) {
            return null;
        }
        Integer value = values.get(slotIndex);
        return value != null && value > 0 ? value : null;
    }

    private static Double slotValueDouble(List<Double> values, int slotIndex) {
        if (values == null || slotIndex < 0 || slotIndex >= values.size()) {
            return null;
        }
        Double value = values.get(slotIndex);
        return value != null && Double.isFinite(value) && value > 0.0 ? value : null;
    }
}
