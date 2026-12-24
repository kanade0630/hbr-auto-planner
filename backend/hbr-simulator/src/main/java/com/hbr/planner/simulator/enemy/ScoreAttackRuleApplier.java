package com.hbr.planner.simulator.enemy;

import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 高分挑战开场规则应用器。
 *
 * <p>{@code BattleSimulator.initialState(ctx)} 不会自动应用本类规则；需要启用
 * {@code score_attack} 开场规则的调用方应显式调用 {@link #applyBattleStartRules} 或
 * {@link #applyBattleStartRulesWithSummary}。</p>
 */
public final class ScoreAttackRuleApplier {

    private static final String PHASE = "ON_BATTLE_START";

    private ScoreAttackRuleApplier() {
    }

    /** 开场规则应用汇总结果。 */
    public record RuleApplicationResult(
            int appliedPartCount,
            double maxDamageRateOverride,
            int turnLimitOverride,
            int minOdLevelOverride,
            int skillUseLimitOverride,
            int odSpHealCapOverride,
            int refParamUpPercent,
            boolean hasCommandPatternOverride,
            List<TurnEventLog> events) {

        public RuleApplicationResult {
            events = List.copyOf(events == null ? List.of() : events);
        }
    }

    /** 应用全部开场规则并返回事件日志。 */
    public static List<TurnEventLog> applyBattleStartRules(
            BattleContext ctx,
            MutableBattleState st,
            EffectApplier effectApplier) {
        return applyBattleStartRulesWithSummary(ctx, st, effectApplier).events();
    }

    /** 应用全部开场规则并返回结构化汇总。 */
    public static RuleApplicationResult applyBattleStartRulesWithSummary(
            BattleContext ctx,
            MutableBattleState st,
            EffectApplier effectApplier) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        Objects.requireNonNull(effectApplier, "effectApplier must not be null");
        List<TurnEventLog> events = new ArrayList<>();
        int appliedParts = 0;
        double maxDamageRateOverride = 0.0;
        int turnLimitOverride = 0;
        int minOdLevelOverride = 0;
        int skillUseLimitOverride = 0;
        int odSpHealCapOverride = 0;
        int refParamUpPercent = 0;
        boolean hasCommandPatternOverride = false;

        for (ScoreAttackRuleIr rule : ctx.activeRules()) {
            if (rule == null) {
                continue;
            }
            String type = rule.ruleType();
            switch (type) {
                case "MaxDpRate" -> {
                    if (rule.arg() > 0 && st.enemyDp() > 0.0) {
                        st.setEnemyDp(st.enemyDp() * (1.0 + rule.arg() / 100.0));
                        events.add(event(st, "MaxDpRate 将敌方 DP 提升 " + rule.arg() + "%"));
                    }
                }
                case "MaxHpRate" -> {
                    if (rule.arg() > 0 && st.enemyHp() > 0.0) {
                        st.setEnemyHp(st.enemyHp() * (1.0 + rule.arg() / 100.0));
                        events.add(event(st, "MaxHpRate 将敌方 HP 提升 " + rule.arg() + "%"));
                    }
                }
                case "MaxDamageRate" -> {
                    if (rule.arg() > 0) {
                        maxDamageRateOverride = rule.arg();
                    }
                    appliedParts += applyParts(ctx, st, effectApplier, rule, true, events);
                    events.add(event(st, "MaxDamageRate 记录伤害倍率上限 " + rule.arg() + "%"));
                }
                case "SkillPart" -> {
                    if (rule.timings().contains(EffectTiming.ON_BATTLE_START)) {
                        appliedParts += applyParts(ctx, st, effectApplier, rule, false, events);
                        events.add(event(st, "SkillPart 已应用开场技能效果 " + rule.label()));
                    }
                }
                case "LimitTurnCount" -> {
                    if (rule.arg() > 0
                            && (turnLimitOverride == 0 || rule.arg() < turnLimitOverride)) {
                        turnLimitOverride = rule.arg();
                    }
                    events.add(event(st, "LimitTurnCount 限制回合数为 " + turnLimitOverride));
                }
                case "LimitMinOverDriveLv" -> {
                    minOdLevelOverride = Math.max(minOdLevelOverride, rule.arg());
                    events.add(event(st, "LimitMinOverDriveLv 最低超限等级为 " + minOdLevelOverride));
                }
                case "LimitSkillByUsedCount" -> {
                    if (rule.arg() > 0
                            && (skillUseLimitOverride == 0 || rule.arg() < skillUseLimitOverride)) {
                        skillUseLimitOverride = rule.arg();
                    }
                    events.add(event(st, "LimitSkillByUsedCount 限制技能次数为 " + skillUseLimitOverride));
                }
                case "LimitHealSpByOverDrive" -> {
                    odSpHealCapOverride = rule.arg();
                    events.add(event(st, "LimitHealSpByOverDrive 限制超限回复 SP 为 " + odSpHealCapOverride));
                }
                case "RefParamUp" -> {
                    refParamUpPercent += rule.arg();
                    events.add(event(st, "RefParamUp 累计参考参数提升 " + refParamUpPercent + "%"));
                }
                case "CommandPattern" -> {
                    hasCommandPatternOverride = true;
                    events.add(event(st, "CommandPattern 启用指令模式覆盖 " + rule.label()));
                }
                default -> events.add(event(st, "未知开场规则类型，已安全跳过: " + type));
            }
        }
        return new RuleApplicationResult(
                appliedParts,
                maxDamageRateOverride,
                turnLimitOverride,
                minOdLevelOverride,
                skillUseLimitOverride,
                odSpHealCapOverride,
                refParamUpPercent,
                hasCommandPatternOverride,
                events);
    }

    private static int applyParts(
            BattleContext ctx,
            MutableBattleState st,
            EffectApplier effectApplier,
            ScoreAttackRuleIr rule,
            boolean maxDamageOnly,
            List<TurnEventLog> events) {
        int applied = 0;
        for (CompiledSkillPart part : rule.parts()) {
            if (maxDamageOnly
                    && !rule.timings().isEmpty()
                    && !rule.timings().contains(EffectTiming.ON_BATTLE_START)
                    && !rule.timings().contains(EffectTiming.NONE)) {
                continue;
            }
            int targetIndex = "Enemy".equalsIgnoreCase(rule.target())
                    ? BattleRuntimeState.ENEMY_TARGET_INDEX
                    : 0;
            int ownerIndex = targetIndex == BattleRuntimeState.ENEMY_TARGET_INDEX
                    ? BattleRuntimeState.ENEMY_TARGET_INDEX
                    : 0;
            EffectSource source = new EffectSource(
                    ownerIndex,
                    rule.id(),
                    1,
                    targetIndex,
                    EffectTiming.ON_BATTLE_START,
                    true);
            List<TurnLogEntry> partLog = new ArrayList<>();
            effectApplier.applyPart(ctx, st, source, part, partLog);
            for (TurnLogEntry entry : partLog) {
                events.add(entry instanceof TurnEventLog event
                        ? event
                        : new TurnEventLog(
                                "EFFECT",
                                st.turn(),
                                st.subTurn(),
                                st.turnKind(),
                                String.valueOf(entry)));
            }
            applied++;
        }
        return applied;
    }

    private static TurnEventLog event(MutableBattleState st, String message) {
        return new TurnEventLog(
                PHASE,
                st.turn(),
                st.subTurn(),
                st.turnKind(),
                message);
    }
}
