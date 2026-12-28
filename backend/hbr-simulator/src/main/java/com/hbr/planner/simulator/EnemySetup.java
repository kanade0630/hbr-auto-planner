package com.hbr.planner.simulator;

import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyBaseParamIr;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 敌方配置。 */
public record EnemySetup(
        String label,
        int paramBorder,
        double atkRate,
        int paramDef,
        int paramDiffRate,
        double destructionRatePerHit,
        EnemyResistancesIr resistances,
        List<EnemyBarIr> dpBars,
        List<EnemyBarIr> hpBars,
        ElementShieldIr elementShield,
        double baseBreakRate,
        double maxBreakRate,
        int breakDownTurn,
        int odRate,
        List<CompiledSkill> skills,
        List<EnemyPatternEntryIr> pattern) {

    public EnemySetup {
        label = label == null ? "" : label;
        if (!Double.isFinite(destructionRatePerHit) || destructionRatePerHit < 0) {
            throw new IllegalArgumentException("单次破坏率必须为非负有限数");
        }
        if (!Double.isFinite(baseBreakRate) || baseBreakRate < 0) {
            throw new IllegalArgumentException("基础破坏率必须为非负有限数");
        }
        if (!Double.isFinite(maxBreakRate) || maxBreakRate < 0) {
            throw new IllegalArgumentException("最大破坏率必须为非负有限数");
        }
        resistances = resistances == null
                ? EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of())
                : resistances;
        dpBars = List.copyOf(Objects.requireNonNull(dpBars, "dpBars must not be null"));
        hpBars = List.copyOf(Objects.requireNonNull(hpBars, "hpBars must not be null"));
        skills = skills == null ? List.of() : List.copyOf(skills);
        pattern = pattern == null ? List.of() : List.copyOf(pattern);
    }

    /** 兼容既有 14 参数构造器，技能与行动模式默认取空列表。 */
    public EnemySetup(
            String label,
            int paramBorder,
            double atkRate,
            int paramDef,
            int paramDiffRate,
            double destructionRatePerHit,
            EnemyResistancesIr resistances,
            List<EnemyBarIr> dpBars,
            List<EnemyBarIr> hpBars,
            ElementShieldIr elementShield,
            double baseBreakRate,
            double maxBreakRate,
            int breakDownTurn,
            int odRate) {
        this(
                label,
                paramBorder,
                atkRate,
                paramDef,
                paramDiffRate,
                destructionRatePerHit,
                resistances,
                dpBars,
                hpBars,
                elementShield,
                baseBreakRate,
                maxBreakRate,
                breakDownTurn,
                odRate,
                List.of(),
                List.of());
    }

    /** 返回首条 DP 条的初始值。 */
    public double initialDp() {
        return dpBars.isEmpty() ? 0.0 : dpBars.getFirst().value();
    }

    /** 返回首条 HP 条的初始值。 */
    public double initialHp() {
        return hpBars.isEmpty() ? 0.0 : hpBars.getFirst().value();
    }

    /** 返回 DP 条总数。 */
    public int totalDpBars() {
        return dpBars.size();
    }

    /** 返回 HP 条总数。 */
    public int totalHpBars() {
        return hpBars.size();
    }

    /** 从编译敌人数据构造模拟器敌方配置。 */
    public static EnemySetup fromCompiled(CompiledEnemy enemy) {
        Objects.requireNonNull(enemy, "enemy must not be null");
        EnemyBaseParamIr base = enemy.baseParam();
        List<EnemyBarIr> dpBars = new ArrayList<>(enemy.dpBars());
        List<EnemyBarIr> hpBars = new ArrayList<>(enemy.hpBars());
        if (dpBars.isEmpty() && base.dp() > 0) {
            dpBars.add(new EnemyBarIr("dp", base.dp(), enemy.label(), false));
        }
        if (hpBars.isEmpty() && base.hp() > 0) {
            hpBars.add(new EnemyBarIr("hp", base.hp(), enemy.label(), false));
        }
        double baseBreakRate = base.initialDestructionRate() <= 0
                ? 1.0
                : base.initialDestructionRate() / 100.0;
        double maxBreakRate = base.maxDestructionRate() <= 0
                ? 0.0
                : base.maxDestructionRate() / 100.0;
        return new EnemySetup(
                enemy.label(),
                base.paramBorder(),
                base.atkRate(),
                base.paramDef(),
                base.paramDiffRate(),
                base.destructionRatePerHit(),
                enemy.resistances(),
                dpBars,
                hpBars,
                enemy.elementShield(),
                baseBreakRate,
                maxBreakRate,
                base.breakDownTurn(),
                base.odRate(),
                enemy.skills(),
                enemy.pattern());
    }

    /** 构造测试用木桩敌人；构造 {@link EnemyBarIr} 时会按 {@code (long)} 截断小数部分。 */
    public static EnemySetup dummy(double dp, double hp) {
        if (!Double.isFinite(dp) || !Double.isFinite(hp) || dp < 0 || hp < 0) {
            throw new IllegalArgumentException("木桩 DP/HP 必须为非负有限数");
        }
        return new EnemySetup(
                "dummy",
                200,
                1.0,
                0,
                0,
                10.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", (long) dp, "dummy", false)),
                List.of(new EnemyBarIr("hp", (long) hp, "dummy", false)),
                null,
                1.0,
                3.0,
                1,
                100);
    }
}
