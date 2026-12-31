package com.hbr.planner.simulator.enemy;

import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.simulator.BattleRuntimeState;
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

    /** 返回指定 {@code barIndex} 对应的当前 DP 条上限；无 DP 条时返回 {@code 0.0}。 */
    public static double currentDpBarMax(EnemySetup enemy, int barIndex) {
        if (enemy == null || enemy.totalDpBars() == 0) {
            return 0.0;
        }
        int clamped = Math.min(Math.max(0, barIndex), enemy.totalDpBars() - 1);
        return Math.max(0.0, enemy.dpBars().get(clamped).value());
    }

    /**
     * 解析指定敌方槽位当前生效的 AI 阶段分组名（{@code phaseGroup}）。
     *
     * <p>优先级：未破盾且有 DP 条取当前 DP 条标签；已破盾且有 HP 条取当前 HP 条标签；
     * 无 DP 条但有 HP 条时取当前 HP 条标签；仍为空时回退至行动模式首个非空 {@code phaseGroup}。</p>
     */
    public static String resolvePhaseGroup(EnemySetup enemy, MutableBattleState st, int slot) {
        if (enemy == null) {
            return "";
        }
        int barIndex = st.enemyBarIndex(slot);
        String label = null;
        if (!st.enemyBroken(slot) && enemy.totalDpBars() > 0) {
            int clamped = Math.min(Math.max(0, barIndex), enemy.totalDpBars() - 1);
            EnemyBarIr bar = enemy.dpBars().get(clamped);
            label = bar.groupLabel();
        } else if (enemy.totalHpBars() > 0) {
            int clamped = Math.min(Math.max(0, barIndex), enemy.totalHpBars() - 1);
            EnemyBarIr bar = enemy.hpBars().get(clamped);
            label = bar.groupLabel();
        }
        if (label != null && !label.isBlank()) {
            return label;
        }
        for (EnemyPatternEntryIr entry : enemy.pattern()) {
            if (entry != null && entry.phaseGroup() != null && !entry.phaseGroup().isBlank()) {
                return entry.phaseGroup();
            }
        }
        return "";
    }

    /** 判断主 Boss（槽位 0）是否已被彻底击败。 */
    public static boolean isEnemyDefeated(EnemySetup enemy, MutableBattleState st) {
        return isEnemyDefeated(enemy, st, 0);
    }

    /** 判断指定敌方槽位是否已被彻底击败。 */
    public static boolean isEnemyDefeated(EnemySetup enemy, MutableBattleState st, int slot) {
        return st.enemyHp(slot) <= 0.0 && st.enemyBarIndex(slot) >= Math.max(0, enemy.totalHpBars() - 1);
    }

    /** 判断当前索引之后是否还有下一管 DP。 */
    public static boolean hasNextDpBar(EnemySetup enemy, int currentBarIndex) {
        return currentBarIndex + 1 < enemy.totalDpBars();
    }

    /** 判断当前索引之后是否还有下一管 HP。 */
    public static boolean hasNextHpBar(EnemySetup enemy, int currentBarIndex) {
        return currentBarIndex + 1 < enemy.totalHpBars();
    }

    /** 按攻击结算结果推进主 Boss（槽位 0）的 DP/HP 血条。 */
    public static BarTransition applyPostAttackBars(
            EnemySetup enemy,
            MutableBattleState st,
            double remainingDp,
            double remainingHp,
            boolean dpBrokenThisHit) {
        return applyPostAttackBars(enemy, st, 0, remainingDp, remainingHp, dpBrokenThisHit);
    }

    /** 按攻击结算结果推进指定敌方槽位的 DP/HP 血条，并在彻底击败时标记该槽位阵亡。 */
    public static BarTransition applyPostAttackBars(
            EnemySetup enemy,
            MutableBattleState st,
            int slot,
            double remainingDp,
            double remainingHp,
            boolean dpBrokenThisHit) {
        double normalizedDp = Math.max(0.0, remainingDp);
        double normalizedHp = Math.max(0.0, remainingHp);
        boolean dpBarSwitched = false;
        boolean hpBarSwitched = false;
        boolean dpBroken = false;
        int originalBarIndex = st.enemyBarIndex(slot);

        if (enemy.totalDpBars() > 1
                && dpBrokenThisHit
                && hasNextDpBar(enemy, originalBarIndex)) {
            int nextIndex = originalBarIndex + 1;
            st.setEnemyBarIndex(slot, nextIndex);
            st.setEnemyDp(slot, enemy.dpBars().get(nextIndex).value());
            st.setEnemyBroken(slot, false);
            st.setEnemyPatternCursor(slot, 0);
            dpBarSwitched = true;
            dpBroken = true;
            return new BarTransition(
                    true,
                    false,
                    true,
                    false,
                    st.enemyDp(slot),
                    st.enemyHp(slot),
                    nextIndex);
        }

        if (normalizedDp <= 0.0) {
            st.setEnemyDp(slot, 0.0);
            if (dpBrokenThisHit || enemy.totalDpBars() > 0) {
                st.setEnemyBroken(slot, true);
            }
            dpBroken = dpBrokenThisHit;
            // 仅在最终破盾（未切换到下一管 DP）且配置了倒地回合数时写入倒地计数。
            if (dpBroken && enemy.breakDownTurn() > 0) {
                st.setEnemyBreakDownTurn(slot, enemy.breakDownTurn());
            }
            if (dpBroken && enemy.totalDpBars() > 0) {
                st.setEnemyPatternCursor(slot, 0);
            }
        } else {
            st.setEnemyDp(slot, normalizedDp);
        }

        boolean defeated;
        if (enemy.totalHpBars() > 1
                && normalizedHp <= 0.0
                && hasNextHpBar(enemy, originalBarIndex)) {
            int nextIndex = originalBarIndex + 1;
            st.setEnemyBarIndex(slot, nextIndex);
            st.setEnemyHp(slot, enemy.hpBars().get(nextIndex).value());
            st.setEnemyPatternCursor(slot, 0);
            hpBarSwitched = true;
            defeated = false;
        } else {
            st.setEnemyHp(slot, normalizedHp);
            defeated = isEnemyDefeated(enemy, st, slot);
            if (defeated) {
                st.setEnemyAlive(slot, false);
                if (slot > 0) {
                    // 仅清理召唤槽位（1/2）的状态，保留主 Boss（槽位 0）终局状态以兼容既有单 Boss 断言。
                    st.removeStatusesForTarget(BattleRuntimeState.targetIndexForEnemySlot(slot));
                }
            }
        }
        return new BarTransition(
                dpBarSwitched,
                hpBarSwitched,
                dpBroken,
                defeated,
                st.enemyDp(slot),
                st.enemyHp(slot),
                st.enemyBarIndex(slot));
    }

    /** 评估本次攻击是否受到主 Boss（槽位 0）属性盾影响。 */
    public static ShieldMitigation evaluateElementShield(
            EnemySetup enemy,
            MutableBattleState st,
            List<String> attackElements,
            boolean ignoreElementShield) {
        return evaluateElementShield(enemy, st, 0, attackElements, ignoreElementShield);
    }

    /** 评估本次攻击是否受到指定敌方槽位属性盾影响。 */
    private static final ShieldMitigation SHIELD_INACTIVE_ZERO =
            new ShieldMitigation(false, 1.0, 0L, false, 0, "属性盾未生效");
    private static final ThreadLocal<java.lang.ref.WeakReference<ShieldEvalCache>[]> SHIELD_CACHE =
            ThreadLocal.withInitial(() -> {
                @SuppressWarnings("unchecked")
                java.lang.ref.WeakReference<ShieldEvalCache>[] table =
                        new java.lang.ref.WeakReference[16];
                return table;
            });

    /** 按不可变 ElementShieldIr 身份缓存预计算的文案与常见层数结果，避免每次评估 String.format 与对象分配。 */
    private static final class ShieldEvalCache {
        private final ElementShieldIr shield;
        private final double multiplier;
        private final boolean blocked;
        private final String unmatchedReason;
        private final ShieldMitigation[] matchedByLayers = new ShieldMitigation[16];
        private final ShieldMitigation[] unmatchedByLayers = new ShieldMitigation[16];
        private final ShieldMitigation[] ignoredByLayers = new ShieldMitigation[16];

        ShieldEvalCache(ElementShieldIr shield) {
            this.shield = shield;
            this.multiplier = Math.max(0.0, 1.0 - shield.defUpRate());
            this.blocked = multiplier <= 0.0;
            this.unmatchedReason = blocked
                    ? "攻击属性未命中属性盾，伤害被完全减免"
                    : String.format(Locale.ROOT, "攻击属性未命中属性盾，伤害减免 %.2f%%", shield.defUpRate() * 100.0);
        }
    }

    private static ShieldEvalCache shieldCache(ElementShieldIr shield) {
        java.lang.ref.WeakReference<ShieldEvalCache>[] table = SHIELD_CACHE.get();
        int index = System.identityHashCode(shield) & 15;
        java.lang.ref.WeakReference<ShieldEvalCache> ref = table[index];
        ShieldEvalCache cached = ref != null ? ref.get() : null;
        if (cached != null && cached.shield == shield) {
            return cached;
        }
        ShieldEvalCache created = new ShieldEvalCache(shield);
        table[index] = new java.lang.ref.WeakReference<>(created);
        return created;
    }

    public static ShieldMitigation evaluateElementShield(
            EnemySetup enemy,
            MutableBattleState st,
            int slot,
            List<String> attackElements,
            boolean ignoreElementShield) {
        ElementShieldIr shield = enemy.elementShield();
        int remainingLayers = st.enemyElementShieldRemaining(slot);
        if (shield == null || remainingLayers <= 0 || shield.elements().isEmpty()) {
            return remainingLayers == 0
                    ? SHIELD_INACTIVE_ZERO
                    : new ShieldMitigation(false, 1.0, 0L, false, remainingLayers, "属性盾未生效");
        }
        ShieldEvalCache cache = shieldCache(shield);
        boolean cachedLayers = remainingLayers < 16;
        if (ignoreElementShield) {
            if (cachedLayers) {
                ShieldMitigation hit = cache.ignoredByLayers[remainingLayers];
                if (hit != null) {
                    return hit;
                }
            }
            ShieldMitigation created =
                    new ShieldMitigation(false, 1.0, 0L, true, remainingLayers, "效果无视属性盾");
            if (cachedLayers) {
                cache.ignoredByLayers[remainingLayers] = created;
            }
            return created;
        }
        List<String> shieldElements = shield.elements();
        for (int i = 0; i < attackElements.size(); i++) {
            String attackElement = attackElements.get(i);
            if (attackElement == null) {
                continue;
            }
            for (int j = 0; j < shieldElements.size(); j++) {
                String shieldElement = shieldElements.get(j);
                if (shieldElement != null && attackElement.equalsIgnoreCase(shieldElement)) {
                    if (cachedLayers) {
                        ShieldMitigation hit = cache.matchedByLayers[remainingLayers];
                        if (hit != null) {
                            return hit;
                        }
                    }
                    ShieldMitigation created = new ShieldMitigation(
                            false,
                            1.0,
                            shield.damageLimit(),
                            false,
                            remainingLayers,
                            "攻击属性命中属性盾克制属性");
                    if (cachedLayers) {
                        cache.matchedByLayers[remainingLayers] = created;
                    }
                    return created;
                }
            }
        }
        if (cachedLayers) {
            ShieldMitigation hit = cache.unmatchedByLayers[remainingLayers];
            if (hit != null) {
                return hit;
            }
        }
        ShieldMitigation created = new ShieldMitigation(
                cache.blocked,
                cache.multiplier,
                shield.damageLimit(),
                false,
                remainingLayers,
                cache.unmatchedReason);
        if (cachedLayers) {
            cache.unmatchedByLayers[remainingLayers] = created;
        }
        return created;
    }

    /** 消耗主 Boss（槽位 0）一层属性盾并返回剩余层数。 */
    public static int consumeElementShieldLayer(MutableBattleState st) {
        return consumeElementShieldLayer(st, 0);
    }

    /** 消耗指定敌方槽位一层属性盾并返回剩余层数。 */
    public static int consumeElementShieldLayer(MutableBattleState st, int slot) {
        int remaining = st.enemyElementShieldRemaining(slot);
        if (remaining > 0) {
            int next = remaining - 1;
            st.setEnemyElementShieldRemaining(slot, next);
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
