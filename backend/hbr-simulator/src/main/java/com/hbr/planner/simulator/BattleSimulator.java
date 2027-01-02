package com.hbr.planner.simulator;

import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.model.ir.ChargeModMode;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.action.DefaultActionResolver;
import com.hbr.planner.simulator.action.DefaultEffectApplier;
import com.hbr.planner.simulator.enemy.ScoreAttackRuleApplier;
import com.hbr.planner.simulator.spi.ActionResolver;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.StatusEngine;
import com.hbr.planner.simulator.spi.TurnFlow;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import com.hbr.planner.simulator.turn.DefaultTurnFlow;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 模拟器组装根。 */
public final class BattleSimulator {

    private static final BattleDslEvaluator DSL_EVALUATOR = new BattleDslEvaluator();

    private final StatusEngine statusEngine;
    private final EffectApplier effectApplier;
    private final ActionResolver actionResolver;
    private final TurnFlow turnFlow;
    // 缓存默认实现引用，消除多层 SPI 在多实现测试后的多态分派与内联失效开销。
    private final DefaultTurnFlow defaultTurnFlow;

    /** 使用 Phase 3 默认桩实现构造模拟器。 */
    public BattleSimulator() {
        StatusEngine status = new DefaultStatusEngine();
        this.statusEngine = status;
        this.effectApplier = new DefaultEffectApplier(status);
        this.actionResolver = new DefaultActionResolver(status, effectApplier);
        this.turnFlow = new DefaultTurnFlow(status, actionResolver, effectApplier);
        this.defaultTurnFlow = (DefaultTurnFlow) this.turnFlow;
    }

    /** 使用自定义 SPI 实现构造模拟器。 */
    public BattleSimulator(
            StatusEngine statusEngine,
            EffectApplier effectApplier,
            ActionResolver actionResolver,
            TurnFlow turnFlow) {
        this.statusEngine = Objects.requireNonNull(statusEngine, "statusEngine must not be null");
        this.effectApplier = Objects.requireNonNull(effectApplier, "effectApplier must not be null");
        this.actionResolver = Objects.requireNonNull(actionResolver, "actionResolver must not be null");
        this.turnFlow = Objects.requireNonNull(turnFlow, "turnFlow must not be null");
        this.defaultTurnFlow = turnFlow instanceof DefaultTurnFlow concrete ? concrete : null;
    }

    public StatusEngine statusEngine() {
        return statusEngine;
    }

    public EffectApplier effectApplier() {
        return effectApplier;
    }

    public ActionResolver actionResolver() {
        return actionResolver;
    }

    public TurnFlow turnFlow() {
        return turnFlow;
    }

    public BattleRuntimeState initialState(BattleContext ctx) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        MutableBattleState st = new MutableBattleState(ctx);
        if (!ctx.activeRules().isEmpty()) {
            ScoreAttackRuleApplier.RuleApplicationResult rules =
                    ScoreAttackRuleApplier.applyBattleStartRulesWithSummary(ctx, st, effectApplier);
            st.setParamBorderBonus(rules.refParamUpPercent());
            st.setMaxBreakRateOverride(rules.maxDamageRateOverride() > 0.0
                    ? rules.maxDamageRateOverride() / 100.0
                    : 0.0);
            st.setMinOdLevel(rules.minOdLevelOverride());
            st.setSkillUseLimit(rules.skillUseLimitOverride());
            st.setOdSpHealReductionBps(rules.odSpHealCapOverride());
            st.setTurnLimitOverride(rules.turnLimitOverride());
            if (rules.skillUseLimitOverride() > 0) {
                int limit = rules.skillUseLimitOverride();
                int total = st.skillUseOffset(ctx.partySize());
                for (int index = 0; index < total; index++) {
                    int current = st.skillUse(index);
                    if (current < 0 || current > limit) {
                        st.setSkillUse(index, limit);
                    }
                }
            }
        }
        triggerBattleStartPassives(ctx, st);
        triggerEnemyPreemptive(ctx, st);
        return st.freeze();
    }

    private void triggerBattleStartPassives(BattleContext ctx, MutableBattleState st) {
        // 仅在真正命中开局被动时才懒分配日志列表，无被动队伍零分配。
        List<TurnLogEntry> log = null;
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            PartyMember member = ctx.party().get(memberIndex);
            List<CompiledPassive> passives = PassiveTriggerSupport.activePassives(member);
            if (passives.isEmpty()) {
                continue;
            }
            for (CompiledPassive passive : passives) {
                EffectTiming timing = passive.timing();
                if (timing != EffectTiming.ON_FIRST_BATTLE_START && timing != EffectTiming.ON_BATTLE_START) {
                    continue;
                }
                String condition = passive.condition();
                if (condition != null && !condition.isBlank()) {
                    BattleDslState dslState = DslStateAdapter.toDslState(ctx, st, member.index());
                    if (!DSL_EVALUATOR.evaluate(condition, dslState)) {
                        continue;
                    }
                }
                if (log == null) {
                    log = new ArrayList<>();
                }
                PassiveTriggerSupport.applyPassiveParts(
                        ctx, st, effectApplier, member, passive, timing, log);
            }
        }
    }

    /**
     * 结算敌方先制行动模式中目标类型为 {@link TargetType#SELF} 的前置与后置效果部位。
     *
     * <p>不结算攻击部位，也不结算任何非自身目标部位。</p>
     */
    private void triggerEnemyPreemptive(BattleContext ctx, MutableBattleState st) {
        List<TurnLogEntry> log = null;
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (!st.enemyAlive(slot)) {
                continue;
            }
            EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(slot));
            List<EnemyPatternEntryIr> pattern = enemySetup.pattern();
            if (pattern.isEmpty() || enemySetup.skills().isEmpty()) {
                continue;
            }
            int enemyTargetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
            if (log == null) {
                log = new ArrayList<>();
            }
            for (int index = 0; index < pattern.size(); index++) {
                EnemyPatternEntryIr entry = pattern.get(index);
                if (entry == null || !entry.preemptive()) {
                    continue;
                }
                if (entry.once() && index < Long.SIZE
                        && (st.enemyOncePatternMask(slot) & (1L << index)) != 0L) {
                    continue;
                }
                String condition = entry.condition();
                if (condition != null && !condition.isBlank()) {
                    BattleDslState dslState = DslStateAdapter.toDslState(ctx, st, enemyTargetIndex);
                    if (!DSL_EVALUATOR.evaluate(condition, dslState)) {
                        continue;
                    }
                }
                for (Integer skillId : entry.skillIds()) {
                    if (skillId == null) {
                        continue;
                    }
                    CompiledSkill skill = findEnemySkill(enemySetup.skills(), skillId);
                    if (skill == null) {
                        continue;
                    }
                    EffectSource source = new EffectSource(
                            enemyTargetIndex,
                            skill.id(),
                            1,
                            enemyTargetIndex,
                            EffectTiming.ON_BATTLE_START,
                            false);
                    applySelfParts(ctx, st, slot, enemySetup, source, skill.preEffects(), log);
                    applySelfParts(ctx, st, slot, enemySetup, source, skill.postEffects(), log);
                }
                if (entry.once() && index < Long.SIZE) {
                    st.setEnemyOncePatternMask(slot, st.enemyOncePatternMask(slot) | (1L << index));
                }
            }
        }
    }

    private static CompiledSkill findEnemySkill(List<CompiledSkill> skills, int skillId) {
        for (CompiledSkill skill : skills) {
            if (skill != null && skill.id() == skillId) {
                return skill;
            }
        }
        return null;
    }

    private void applySelfParts(
            BattleContext ctx,
            MutableBattleState st,
            int slot,
            EnemySetup enemySetup,
            EffectSource source,
            List<CompiledSkillPart> parts,
            List<TurnLogEntry> log) {
        for (CompiledSkillPart part : parts) {
            if (part == null) {
                continue;
            }
            if (part.primitive() instanceof EffectPrimitive.ChargeModifier chargeMod
                    && chargeMod.mode() == ChargeModMode.CHARGE_STEP) {
                double power = (part.power().isEmpty() || part.power().getFirst() == null)
                        ? 0.0 : part.power().getFirst();
                st.setEnemyChargeStep(slot, Math.max(0, (int) Math.round(power)));
                continue;
            }
            if (part.primitive() instanceof EffectPrimitive.EnemyShieldAndSummon gimmick
                    && gimmick.mode() == EnemyGimmickMode.REVIVE_ESHIELD) {
                if (enemySetup.elementShield() != null) {
                    st.setEnemyElementShieldRemaining(slot, enemySetup.elementShield().elements().size());
                }
                continue;
            }
            boolean isSummon = part.primitive() instanceof EffectPrimitive.EnemyShieldAndSummon gimmick
                    && gimmick.mode() == EnemyGimmickMode.SUMMON;
            if (part.targetType() == TargetType.SELF || isSummon) {
                effectApplier.applyPart(ctx, st, source, part, log);
            }
        }
    }

    public TurnResult stepTurn(BattleContext ctx, BattleRuntimeState state, TurnDecision decision) {
        return defaultTurnFlow != null
                ? defaultTurnFlow.step(ctx, state, decision)
                : turnFlow.step(ctx, state, decision);
    }

    public TurnResult stepTurn(BattleContext ctx, BattleRuntimeState state) {
        return stepTurn(ctx, state, TurnDecision.empty());
    }
}
