package com.hbr.planner.simulator.enemy;

import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MutableBattleState;
import java.util.List;
import java.util.Locale;

/**
 * 敌方多管血条切换与属性盾结算控制器。
 *
 * <p>状态中的 {@code barIndex} 同时索引 {@code dpBars} 与 {@code hpBars}，适用于至多一方为多管的敌人。
 * 该约定覆盖编译敌人数据中的全部 Boss，包括 3 管 DP / 1 管 HP 与 0 管 DP / 6 管 HP 的组合。</p>
 */
public final class EnemyBarController {

    private EnemyBarController() {
    }

    /** 一次攻击结算后的血条变化结果。 */
    public record BarTransition(
            boolean dpBarSwitched,
            boolean hpBarSwitched,
            boolean dpBroken,
            boolean enemyDefeated,
            double remainingDp,
            double remainingHp,
            int barIndex) {
    }

    /** 属性盾对单次伤害的减免结果。 */
    public record ShieldMitigation(
            boolean blocked,
            double damageMultiplier,
            long damageCap,
            boolean ignoredByEffect,
            int remainingLayers,
            String reason) {
    }

    /** 判断敌人是否已被彻底击败。 */
    public static boolean isEnemyDefeated(EnemySetup enemy, MutableBattleState st) {
        return st.enemyHp() <= 0.0 && st.barIndex() >= Math.max(0, enemy.totalHpBars() - 1);
    }

    /** 判断当前索引之后是否还有下一管 DP。 */
    public static boolean hasNextDpBar(EnemySetup enemy, int currentBarIndex) {
        return currentBarIndex + 1 < enemy.totalDpBars();
    }

    /** 判断当前索引之后是否还有下一管 HP。 */
    public static boolean hasNextHpBar(EnemySetup enemy, int currentBarIndex) {
        return currentBarIndex + 1 < enemy.totalHpBars();
    }

    /** 按攻击结算结果推进敌方 DP/HP 血条。 */
    public static BarTransition applyPostAttackBars(
            EnemySetup enemy,
            MutableBattleState st,
            double remainingDp,
            double remainingHp,
            boolean dpBrokenThisHit) {
        double normalizedDp = Math.max(0.0, remainingDp);
        double normalizedHp = Math.max(0.0, remainingHp);
        boolean dpBarSwitched = false;
        boolean hpBarSwitched = false;
        boolean dpBroken = false;
        int originalBarIndex = st.barIndex();

        if (enemy.totalDpBars() > 1
                && dpBrokenThisHit
                && hasNextDpBar(enemy, originalBarIndex)) {
            int nextIndex = originalBarIndex + 1;
            st.setBarIndex(nextIndex);
            st.setEnemyDp(enemy.dpBars().get(nextIndex).value());
            st.setBroken(false);
            dpBarSwitched = true;
            dpBroken = true;
            return new BarTransition(
                    true,
                    false,
                    true,
                    false,
                    st.enemyDp(),
                    st.enemyHp(),
                    nextIndex);
        }

        if (normalizedDp <= 0.0) {
            st.setEnemyDp(0.0);
            if (dpBrokenThisHit || enemy.totalDpBars() > 0) {
                st.setBroken(true);
            }
            dpBroken = dpBrokenThisHit;
        } else {
            st.setEnemyDp(normalizedDp);
        }

        boolean defeated;
        if (enemy.totalHpBars() > 1
                && normalizedHp <= 0.0
                && hasNextHpBar(enemy, originalBarIndex)) {
            int nextIndex = originalBarIndex + 1;
            st.setBarIndex(nextIndex);
            st.setEnemyHp(enemy.hpBars().get(nextIndex).value());
            hpBarSwitched = true;
            defeated = false;
        } else {
            st.setEnemyHp(normalizedHp);
            defeated = isEnemyDefeated(enemy, st);
        }
        return new BarTransition(
                dpBarSwitched,
                hpBarSwitched,
                dpBroken,
                defeated,
                st.enemyDp(),
                st.enemyHp(),
                st.barIndex());
    }

    /** 评估本次攻击是否受到属性盾影响。 */
    public static ShieldMitigation evaluateElementShield(
            EnemySetup enemy,
            MutableBattleState st,
            List<String> attackElements,
            boolean ignoreElementShield) {
        ElementShieldIr shield = enemy.elementShield();
        int remainingLayers = st.elementShieldRemaining();
        if (shield == null || remainingLayers <= 0 || shield.elements().isEmpty()) {
            return new ShieldMitigation(false, 1.0, 0L, false, remainingLayers, "属性盾未生效");
        }
        if (ignoreElementShield) {
            return new ShieldMitigation(false, 1.0, 0L, true, remainingLayers, "效果无视属性盾");
        }
        for (String attackElement : attackElements) {
            if (attackElement == null) {
                continue;
            }
            for (String shieldElement : shield.elements()) {
                if (shieldElement != null && attackElement.equalsIgnoreCase(shieldElement)) {
                    return new ShieldMitigation(
                            false,
                            1.0,
                            shield.damageLimit(),
                            false,
                            remainingLayers,
                            "攻击属性命中属性盾克制属性");
                }
            }
        }
        double multiplier = Math.max(0.0, 1.0 - shield.defUpRate());
        boolean blocked = multiplier <= 0.0;
        String reason = blocked
                ? String.format(Locale.ROOT, "攻击属性未命中属性盾，伤害被完全减免")
                : String.format(Locale.ROOT, "攻击属性未命中属性盾，伤害减免 %.2f%%", shield.defUpRate() * 100.0);
        return new ShieldMitigation(
                blocked,
                multiplier,
                shield.damageLimit(),
                false,
                remainingLayers,
                reason);
    }

    /** 消耗一层属性盾并返回剩余层数。 */
    public static int consumeElementShieldLayer(MutableBattleState st) {
        int remaining = st.elementShieldRemaining();
        if (remaining > 0) {
            int next = remaining - 1;
            st.setElementShieldRemaining(next);
            return next;
        }
        return 0;
    }

    /** 对伤害应用属性盾倍率与单次伤害上限。 */
    public static double applyShieldCap(double damage, ShieldMitigation mitigation) {
        double value = Math.max(0.0, damage * mitigation.damageMultiplier());
        if (mitigation.damageCap() > 0L) {
            value = Math.min(value, mitigation.damageCap());
        }
        return Math.max(0.0, value);
    }
}
