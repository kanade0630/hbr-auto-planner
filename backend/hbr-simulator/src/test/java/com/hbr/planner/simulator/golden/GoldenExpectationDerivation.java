package com.hbr.planner.simulator.golden;

import com.hbr.planner.core.damage.AttenuationConfig;
import com.hbr.planner.core.damage.BuffSkillInput;
import com.hbr.planner.core.damage.CritDamageConfig;
import com.hbr.planner.core.damage.DamageAttenuation;
import com.hbr.planner.core.damage.DamageCalculator;
import com.hbr.planner.core.damage.DamageInput;
import com.hbr.planner.core.damage.DamageResult;
import com.hbr.planner.core.damage.DebuffSkillInput;
import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.core.damage.SkillInput;
import com.hbr.planner.core.hit.AttackHitResolveInput;
import com.hbr.planner.core.hit.AttackHitResolveResult;
import com.hbr.planner.core.hit.AttackHitResolver;
import com.hbr.planner.core.hit.AttackOdParams;
import com.hbr.planner.core.incoming.DefenseBiasType;
import com.hbr.planner.core.incoming.IncomingDamageCalculator;
import com.hbr.planner.core.incoming.IncomingDamageRequest;
import com.hbr.planner.core.incoming.IncomingDamageResult;
import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.dsl.BattleUnitView;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.AttackVariant;
import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.model.ir.ChargeModMode;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.CostModifierIr;
import com.hbr.planner.model.ir.DefenseUtilityMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyBaseParamIr;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.PartMultipliers;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.BattleRuntimeState;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.DoubleUnaryOperator;

/** 独立依据 V2 战斗规则推导黄金轮转的逐步期望，不依赖模拟器实现包。 */
public final class GoldenExpectationDerivation {

    private static final int PARTY_SLOTS = 6;
    private static final int FRONT_SLOTS = 3;
    private static final int ENEMY_TARGET_INDEX = -1;
    private static final double OD_EPSILON = 1e-9;
    private static final double OD_GAUGE_PER_LEVEL = 100.0;
    private static final int OVERCAP_MAX_SP = 99;
    private static final int MAX_LAYERS = 2;
    // 与状态目录一致的属性位掩码定义，推导器本地实现分桶与匹配规则以保持独立。
    private static final int ELEMENT_NONE = 0;
    private static final int ELEMENT_FIRE = 1 << 0;
    private static final int ELEMENT_ICE = 1 << 1;
    private static final int ELEMENT_THUNDER = 1 << 2;
    private static final int ELEMENT_LIGHT = 1 << 3;
    private static final int ELEMENT_DARK = 1 << 4;
    private static final int ELEMENT_VOID = 1 << 5;
    private static final int ELEMENT_FIVE_MASK =
            ELEMENT_FIRE | ELEMENT_ICE | ELEMENT_THUNDER | ELEMENT_LIGHT | ELEMENT_DARK;
    private static final int ELEMENT_ALL_MASK = ELEMENT_FIVE_MASK | ELEMENT_VOID;
    private static final int BARRIER_STATUS_ID = 244000184;
    private static final int TAKEN_DAMAGE_LIMIT_STATUS_ID = 244000112;
    private static final String FORCED_ONE_MARK = "[单独发动]";
    private static final String LABEL_PREFIX = "SpecialStatus.";
    private static final String BUFF_CATEGORY = "Buff";
    private static final String DEBUFF_CATEGORY = "Debuff";
    private static final String ATTACK_UP_LIMIT = "AttackUp";
    private static final String ATTACK_UP_ONLY_NORMAL = "AttackUpOnlyNormal";
    private static final String ATTACK_UP_INCLUDE_NORMAL = "AttackUpIncludeNormal";
    private static final Set<String> ATTACK_UP_TYPES = Set.of(
            "AttackUp",
            "AttackUpPerToken",
            ATTACK_UP_INCLUDE_NORMAL,
            ATTACK_UP_ONLY_NORMAL,
            "AttackUpByToken",
            "AttackUpRangeByAllDamageRate",
            "PrayingEelFormHornBuff");
    private static final String CRITICAL_DAMAGE_UP = "CriticalDamageUp";
    private static final String CRITICAL_RATE_UP = "CriticalRateUp";
    private static final String FUNNEL = "Funnel";
    private static final String MIND_EYE = "MindEye";
    private static final String BUFF_CHARGE = "BuffCharge";
    private static final String DAMAGE_RATE_UP_LIMIT = "DamageRateUp";
    private static final Set<String> DAMAGE_RATE_UP_TYPES = Set.of("DamageRateUp", "DamageRateUpPerToken");
    private static final String OD_RISE = "OverDrivePointPerHitUp";
    private static final String OD_RISE_INCLUDE_NORMAL = "OverDrivePointPerHitUpIncludeNormal";
    private static final String OD_RISE_LIMIT = "OverDrivePointPerHitUp";
    private static final Set<String> WHITE_BONUS_TYPES = Set.of(
            "PowerUpValue",
            "DexterityUpValue",
            "WisdomUpValue",
            "ToughnessUpValue",
            "SpiritUpValue",
            "LuckUpValue",
            "AllStatusUpValue",
            "FightingSpirit",
            "Morale",
            "Motivation");
    private static final String DEFENSE_DOWN = "DefenseDown";
    private static final String FRAGILE = "Fragile";
    private static final String RESIST_DOWN = "ResistDown";
    private static final String DAMAGE_RATE_RESIST_DOWN = "DamageRateResistDown";
    private static final String DAMAGE_RATE_RESIST_UP = "DamageRateResistUp";
    private static final BattleDslEvaluator DSL_EVALUATOR = new BattleDslEvaluator();

    private GoldenExpectationDerivation() {
    }

    /** 按黄金规格顺序推导每个步骤结算后的核心期望。 */
    public static List<GoldenRotationSpec.StepExpectation> derive(
            GoldenRotationSpec spec,
            CompiledMasterData data) {
        Objects.requireNonNull(spec, "spec must not be null");
        Objects.requireNonNull(data, "data must not be null");
        DerivedContext ctx = DerivedContext.from(spec, data);
        DerivedState state = DerivedState.initial(ctx);
        List<GoldenRotationSpec.StepExpectation> result = new ArrayList<>(spec.steps().size());
        double cumulativeDamage = 0.0;
        for (GoldenRotationSpec.StepSpec step : spec.steps()) {
            DerivedState before = state.copy();
            DerivedTurnKind enteringKind = state.turnKind;
            int enteringExtraTurnMask = state.extraTurnMask;
            DerivedTurnKind currentKind = enteringKind;

            recoverSp(ctx, state, enteringKind);
            triggerTurnStartPassives(ctx, state);

            if (step.preOdLevel() > 0) {
                int odTurns = activateOd(ctx, state, step.preOdLevel());
                if (currentKind == DerivedTurnKind.OD) {
                    state.pendingOdQueue.addLast(step.preOdLevel());
                } else {
                    if (enteringKind == DerivedTurnKind.NORMAL) {
                        state.suspendedNormalTurn = true;
                    }
                    state.activeOdLevel = step.preOdLevel();
                    state.odTurnsRemaining = odTurns;
                    currentKind = DerivedTurnKind.OD;
                    state.turnKind = DerivedTurnKind.OD;
                }
            }

            for (GoldenRotationSpec.SwapSpec swap : step.swaps()) {
                state.swapOrder(swap.posA(), swap.posB());
            }

            int actorMask = 0;
            for (GoldenRotationSpec.ActionSpec action : step.actions()) {
                actorMask |= 1 << action.memberIndex();
                resolveAction(ctx, state, action);
            }

            onPlayerTurnEnd(ctx, state, currentKind, actorMask);

            if (step.postOdLevel() > 0) {
                activateOd(ctx, state, step.postOdLevel());
                state.pendingOdQueue.addLast(step.postOdLevel());
            }

            consumeSubTurnCounters(state, currentKind, enteringExtraTurnMask);
            advanceTurn(ctx, state);

            double turnDamage = state.totalDamage - before.totalDamage;
            cumulativeDamage += turnDamage;
            result.add(new GoldenRotationSpec.StepExpectation(
                    step.stepIndex(),
                    state.turn,
                    state.subTurn,
                    state.turnKind.name(),
                    List.of(
                            state.sp[0],
                            state.sp[1],
                            state.sp[2],
                            state.sp[3],
                            state.sp[4],
                            state.sp[5]),
                    state.odGauge,
                    state.breakRate,
                    turnDamage,
                    cumulativeDamage,
                    new GoldenRotationSpec.OptionalAssertions(
                            state.enemyDp,
                            state.enemyHp,
                            state.barIndex,
                            state.broken,
                            state.activeOdLevel,
                            isEnemyDefeated(ctx, state),
                            state.statuses.size(),
                            "")));
        }
        return List.copyOf(result);
    }

    /** 将推导结果完整序列化，供测试失败时直接回填核对。 */
    public static String toJson(List<GoldenRotationSpec.StepExpectation> expectations) {
        StringBuilder json = new StringBuilder(expectations.size() * 512);
        json.append("[\n");
        for (int index = 0; index < expectations.size(); index++) {
            GoldenRotationSpec.StepExpectation expectation = expectations.get(index);
            if (index > 0) {
                json.append(",\n");
            }
            json.append("  {\n");
            appendJsonInt(json, "stepIndex", expectation.stepIndex(), true);
            appendJsonInt(json, "turn", expectation.turn(), true);
            appendJsonInt(json, "subTurn", expectation.subTurn(), true);
            appendJsonString(json, "nextTurnKind", expectation.nextTurnKind(), true);
            appendJsonIntArray(json, "sp", expectation.sp(), true);
            appendJsonDouble(json, "odGauge", expectation.odGauge(), true);
            appendJsonDouble(json, "breakRate", expectation.breakRate(), true);
            appendJsonDouble(json, "turnDamage", expectation.turnDamage(), true);
            appendJsonDouble(json, "cumulativeDamage", expectation.cumulativeDamage(), true);
            appendOptionalAssertions(json, expectation.optionalAssertions(), true);
            json.append("\n  }");
        }
        if (!expectations.isEmpty()) {
            json.append('\n');
        }
        return json.append(']').toString();
    }

    /** 追加一个整数字段。 */
    private static void appendJsonInt(
            StringBuilder json,
            String name,
            int value,
            boolean leadingComma) {
        appendJsonName(json, name, leadingComma);
        json.append(value);
    }

    /** 追加一个浮点字段。 */
    private static void appendJsonDouble(
            StringBuilder json,
            String name,
            double value,
            boolean leadingComma) {
        appendJsonName(json, name, leadingComma);
        json.append(Double.isFinite(value) ? Double.toString(value) : "null");
    }

    /** 追加一个字符串字段。 */
    private static void appendJsonString(
            StringBuilder json,
            String name,
            String value,
            boolean leadingComma) {
        appendJsonName(json, name, leadingComma);
        if (value == null) {
            json.append("null");
            return;
        }
        json.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (character < 0x20) {
                        json.append(String.format("\\u%04x", (int) character));
                    } else {
                        json.append(character);
                    }
                }
            }
        }
        json.append('"');
    }

    /** 追加整数数组字段。 */
    private static void appendJsonIntArray(
            StringBuilder json,
            String name,
            List<Integer> values,
            boolean leadingComma) {
        appendJsonName(json, name, leadingComma);
        json.append('[');
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) {
                json.append(", ");
            }
            Integer value = values.get(index);
            json.append(value == null ? "null" : value);
        }
        json.append(']');
    }

    /** 追加可空整数字段。 */
    private static void appendJsonNullableInt(
            StringBuilder json,
            String name,
            Integer value,
            boolean leadingComma) {
        appendJsonName(json, name, leadingComma);
        json.append(value == null ? "null" : value);
    }

    /** 追加可空浮点字段。 */
    private static void appendJsonNullableDouble(
            StringBuilder json,
            String name,
            Double value,
            boolean leadingComma) {
        appendJsonName(json, name, leadingComma);
        if (value == null || !Double.isFinite(value)) {
            json.append("null");
        } else {
            json.append(Double.toString(value));
        }
    }

    /** 追加可空布尔字段。 */
    private static void appendJsonNullableBoolean(
            StringBuilder json,
            String name,
            Boolean value,
            boolean leadingComma) {
        appendJsonName(json, name, leadingComma);
        json.append(value == null ? "null" : value);
    }

    /** 追加可选断言对象。 */
    private static void appendOptionalAssertions(
            StringBuilder json,
            GoldenRotationSpec.OptionalAssertions optional,
            boolean leadingComma) {
        appendJsonName(json, "optionalAssertions", leadingComma);
        if (optional == null) {
            json.append("null");
            return;
        }
        json.append("{\n");
        appendJsonNullableDouble(json, "enemyDp", optional.enemyDp(), true);
        appendJsonNullableDouble(json, "enemyHp", optional.enemyHp(), true);
        appendJsonNullableInt(json, "barIndex", optional.barIndex(), true);
        appendJsonNullableBoolean(json, "broken", optional.broken(), true);
        appendJsonNullableInt(json, "activeOdLevel", optional.activeOdLevel(), true);
        appendJsonNullableBoolean(json, "defeated", optional.defeated(), true);
        appendJsonNullableInt(json, "activeBuffCount", optional.activeBuffCount(), true);
        appendJsonString(json, "notes", optional.notes(), true);
        json.append("\n  }");
    }

    /** 追加字段名并保持统一的 JSON 缩进。 */
    private static void appendJsonName(StringBuilder json, String name, boolean leadingComma) {
        if (leadingComma) {
            json.append(",\n");
        }
        json.append("    \"").append(name).append("\": ");
    }

    /** 仅在进入未挂起的主回合（NORMAL 且 subTurn == 0）时自然回复 SP，并保留已突破自然上限的 SP。 */
    private static void recoverSp(DerivedContext ctx, DerivedState state, DerivedTurnKind enteringKind) {
        int recovery = enteringKind == DerivedTurnKind.NORMAL && state.subTurn == 0
                ? ctx.config.spRecoveryPerTurn() : 0;
        if (recovery > 0) {
            int maxSp = ctx.config.maxSp();
            for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
                int cur = state.sp[memberIndex];
                if (cur < maxSp) {
                    state.sp[memberIndex] = Math.min(maxSp, cur + recovery);
                }
            }
        }
    }

    /** 按队伍顺序触发每个成员的回合开始被动。 */
    private static void triggerTurnStartPassives(DerivedContext ctx, DerivedState state) {
        for (DerivedMember member : ctx.party) {
            for (CompiledPassive passive : member.passives) {
                EffectTiming timing = passive.timing();
                if (timing != EffectTiming.ON_EVERY_TURN && timing != EffectTiming.ON_PLAYER_TURN_START) {
                    continue;
                }
                if (member.limitBreak < passive.requiredLimitBreak()) {
                    continue;
                }
                String condition = passive.condition();
                if (condition != null && !condition.isBlank()
                        && !DSL_EVALUATOR.evaluate(condition, toDslState(ctx, state, member.index))) {
                    continue;
                }
                DerivedSource source = new DerivedSource(
                        member.index, passive.id(), 1, member.index, EffectTiming.NONE, true);
                for (CompiledSkillPart part : passive.parts()) {
                    if (part != null) {
                        applyPart(ctx, state, source, part);
                    }
                }
            }
        }
    }

    /** 开启 OD：先按模式上限截断，再校验余额、扣槽并发放 SP。 */
    private static int activateOd(DerivedContext ctx, DerivedState state, int level) {
        int maxOdLevel = ctx.mode == BattleMode.EX ? 5 : 3;
        if (level < 1 || level > maxOdLevel) {
            throw new IllegalArgumentException("OD 档位越界: " + level);
        }
        List<Integer> spTable = ctx.mode == BattleMode.EX
                ? ctx.config.exOdSpRecovery() : ctx.config.normalOdSpRecovery();
        List<Integer> turnsTable = ctx.mode == BattleMode.EX
                ? ctx.config.exOdTurnCounts() : ctx.config.normalOdTurnCounts();
        if (spTable.size() < level || turnsTable.size() < level) {
            throw new IllegalArgumentException("OD 配置表长度不足: " + level);
        }
        double effectiveGauge = Math.min(state.odGauge, maxOdLevel * OD_GAUGE_PER_LEVEL);
        double cost = level * OD_GAUGE_PER_LEVEL;
        if (effectiveGauge + OD_EPSILON < cost) {
            throw new IllegalArgumentException("OD 槽余额不足: 需要 " + cost + ", 可用 " + effectiveGauge);
        }
        state.odGauge = Math.max(0.0, effectiveGauge - cost);
        Integer spGain = spTable.get(level - 1);
        if (spGain == null) {
            throw new IllegalArgumentException("OD 回复 SP 配置为空: " + level);
        }
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            int cur = state.sp[memberIndex];
            if (spGain > 0 && cur < OVERCAP_MAX_SP) {
                state.sp[memberIndex] = Math.min(OVERCAP_MAX_SP, cur + spGain);
            }
        }
        Integer turns = turnsTable.get(level - 1);
        if (turns == null || turns <= 0) {
            throw new IllegalArgumentException("OD 回合数配置非法: " + level);
        }
        return turns;
    }

    /** 消耗当前 OD 子回合或追加回合进入时记录的掩码。 */
    private static void consumeSubTurnCounters(
            DerivedState state,
            DerivedTurnKind currentKind,
            int enteringExtraTurnMask) {
        if (currentKind == DerivedTurnKind.OD && state.odTurnsRemaining > 0) {
            state.odTurnsRemaining--;
            if (state.odTurnsRemaining == 0) {
                state.activeOdLevel = 0;
            }
        }
        if (currentKind == DerivedTurnKind.EXTRA) {
            state.extraTurnMask &= ~enteringExtraTurnMask;
        }
    }

    /** 按追加回合、剩余 OD、待执行 OD、挂起主回合、敌方回合的优先级决定下一子回合。 */
    private static void advanceTurn(DerivedContext ctx, DerivedState state) {
        if (state.extraTurnMask != 0) {
            state.subTurn++;
            state.turnKind = DerivedTurnKind.EXTRA;
            return;
        }
        if (state.odTurnsRemaining > 0) {
            state.subTurn++;
            state.turnKind = DerivedTurnKind.OD;
            return;
        }
        if (!state.pendingOdQueue.isEmpty()) {
            int level = state.pendingOdQueue.removeFirst();
            int maxOdLevel = ctx.mode == BattleMode.EX ? 5 : 3;
            if (level < 1 || level > maxOdLevel) {
                throw new IllegalArgumentException("待执行 OD 档位非法: " + level);
            }
            List<Integer> turnsTable = ctx.mode == BattleMode.EX
                    ? ctx.config.exOdTurnCounts() : ctx.config.normalOdTurnCounts();
            Integer turns = level <= turnsTable.size() ? turnsTable.get(level - 1) : null;
            if (turns == null || turns <= 0) {
                throw new IllegalArgumentException("OD 回合数配置非法: " + level);
            }
            state.activeOdLevel = level;
            state.odTurnsRemaining = turns;
            state.subTurn++;
            state.turnKind = DerivedTurnKind.OD;
            return;
        }
        if (state.suspendedNormalTurn) {
            state.suspendedNormalTurn = false;
            state.subTurn++;
            state.turnKind = DerivedTurnKind.NORMAL;
            return;
        }
        executeEnemyTurn(ctx, state);
        onEnemyTurnEnd(state);
        state.turn++;
        state.subTurn = 0;
        state.turnKind = DerivedTurnKind.NORMAL;
    }

    /** 独立推导 V2 完整敌方回合（阶段选择、攻击承伤、受击回 OD 与自身/对敌效果）。 */
    private static void executeEnemyTurn(DerivedContext ctx, DerivedState state) {
        for (int index = state.statuses.size() - 1; index >= 0; index--) {
            if (state.statuses.get(index).exitCond == EffectExitCond.ENEMY_TURN_START) {
                decay(state, index);
            }
        }
        DerivedEnemy enemy = ctx.enemy;
        if (state.enemyHp <= 0.0 && state.barIndex >= Math.max(0, enemy.hpBars.size() - 1)) {
            return;
        }
        if (state.enemyBreakDownTurn > 0) {
            state.enemyBreakDownTurn--;
            return;
        }
        List<EnemyPatternEntryIr> pattern = enemy.pattern;
        List<CompiledSkill> skills = enemy.skills;
        if (pattern.isEmpty() || skills.isEmpty()) {
            return;
        }
        String phaseGroup = resolveDerivedPhaseGroup(enemy, state, pattern);
        int selectedIndex = selectDerivedPatternEntry(ctx, state, pattern, phaseGroup);
        if (selectedIndex < 0) {
            return;
        }
        EnemyPatternEntryIr entry = pattern.get(selectedIndex);
        state.enemyPatternCursor = entry.order();
        if (entry.once() && selectedIndex < Long.SIZE) {
            state.enemyOncePatternMask |= 1L << selectedIndex;
        }
        boolean consumeChargeOnAttack = entry.condition() != null
                && entry.condition().contains("IsEnemyCharge");
        for (Integer skillId : entry.skillIds()) {
            if (skillId == null) {
                continue;
            }
            CompiledSkill skill = findEnemySkill(skills, skillId);
            if (skill == null) {
                continue;
            }
            boolean hasAttack = !skill.attackParts().isEmpty();
            int singleTarget = resolveDerivedSingleTarget(ctx, state);
            applyDerivedEnemyEffects(ctx, state, skill.id(), skill.preEffects(), singleTarget);
            if (hasAttack) {
                applyDerivedEnemyAttacks(ctx, state, skill, singleTarget);
            }
            applyDerivedEnemyEffects(ctx, state, skill.id(), skill.postEffects(), singleTarget);
            if (consumeChargeOnAttack && hasAttack) {
                for (int i = state.statuses.size() - 1; i >= 0; i--) {
                    DerivedStatus st = state.statuses.get(i);
                    if (st.targetIndex != ENEMY_TARGET_INDEX) {
                        continue;
                    }
                    SpecialStatusIr ir = ctx.findStatus(st.id);
                    if (ir != null && "Charge".equals(ir.type())) {
                        state.statuses.remove(i);
                    }
                }
            }
        }
        if (state.enemyBreakDownTurn > 0) {
            state.enemyBreakDownTurn--;
        }
    }

    private static String resolveDerivedPhaseGroup(
            DerivedEnemy enemy, DerivedState state, List<EnemyPatternEntryIr> pattern) {
        String candidate = null;
        if (!state.broken && !enemy.dpBars.isEmpty()) {
            int idx = Math.min(Math.max(0, state.barIndex), enemy.dpBars.size() - 1);
            candidate = enemy.dpBars.get(idx).groupLabel();
        } else if (!enemy.hpBars.isEmpty()) {
            int idx = Math.min(Math.max(0, state.barIndex), enemy.hpBars.size() - 1);
            candidate = enemy.hpBars.get(idx).groupLabel();
        }
        if (candidate != null && !candidate.isBlank()) {
            for (EnemyPatternEntryIr entry : pattern) {
                if (entry != null && candidate.equals(entry.phaseGroup())) {
                    return candidate;
                }
            }
        }
        for (EnemyPatternEntryIr entry : pattern) {
            if (entry != null && entry.phaseGroup() != null && !entry.phaseGroup().isBlank()) {
                return entry.phaseGroup();
            }
        }
        return "";
    }

    private static int selectDerivedPatternEntry(
            DerivedContext ctx,
            DerivedState state,
            List<EnemyPatternEntryIr> pattern,
            String phaseGroup) {
        int forwardIndex = -1;
        int forwardOrder = Integer.MAX_VALUE;
        int forwardWeight = Integer.MIN_VALUE;
        int wrapIndex = -1;
        int wrapOrder = Integer.MAX_VALUE;
        int wrapWeight = Integer.MIN_VALUE;
        for (int index = 0; index < pattern.size(); index++) {
            EnemyPatternEntryIr entry = pattern.get(index);
            if (entry == null || entry.preemptive()) {
                continue;
            }
            if (!phaseGroup.isEmpty() && !phaseGroup.equals(entry.phaseGroup())) {
                continue;
            }
            if (entry.once() && index < Long.SIZE
                    && (state.enemyOncePatternMask & (1L << index)) != 0L) {
                continue;
            }
            String cond = entry.condition();
            if (cond != null && !cond.isBlank()
                    && !DSL_EVALUATOR.evaluate(cond, toEnemyDslState(ctx, state))) {
                continue;
            }
            int order = entry.order();
            int weight = entry.weight();
            if (order > state.enemyPatternCursor
                    && (forwardIndex < 0 || order < forwardOrder
                            || (order == forwardOrder && weight > forwardWeight))) {
                forwardIndex = index;
                forwardOrder = order;
                forwardWeight = weight;
            }
            if (wrapIndex < 0 || order < wrapOrder
                    || (order == wrapOrder && weight > wrapWeight)) {
                wrapIndex = index;
                wrapOrder = order;
                wrapWeight = weight;
            }
        }
        return forwardIndex >= 0 ? forwardIndex : wrapIndex;
    }

    private static BattleDslState toEnemyDslState(DerivedContext ctx, DerivedState state) {
        boolean charging = false;
        for (DerivedStatus st : state.statuses) {
            if (st.targetIndex == ENEMY_TARGET_INDEX) {
                SpecialStatusIr ir = ctx.findStatus(st.id);
                if (ir != null && ("Charge".equals(ir.type()) || "BuffCharge".equals(ir.type()))) {
                    charging = true;
                    break;
                }
            }
        }
        BattleDslState base = toDslState(ctx, state, ENEMY_TARGET_INDEX);
        return base.toBuilder()
                .enemyCharge(charging)
                .enemyChargeStep(state.enemyChargeStep)
                .build();
    }

    private static void applyDerivedEnemyEffects(
            DerivedContext ctx,
            DerivedState state,
            int skillId,
            List<CompiledSkillPart> parts,
            int singleTarget) {
        for (CompiledSkillPart part : parts) {
            if (part == null) {
                continue;
            }
            if (!part.cond().isBlank()
                    && !DSL_EVALUATOR.evaluate(part.cond(), toEnemyDslState(ctx, state))) {
                continue;
            }
            EffectPrimitive primitive = part.primitive();
            if (primitive instanceof EffectPrimitive.ChargeModifier chargeMod
                    && chargeMod.mode() == ChargeModMode.CHARGE_STEP) {
                double p = part.power().isEmpty() || part.power().getFirst() == null ? 0.0 : part.power().getFirst();
                state.enemyChargeStep = Math.max(0, (int) Math.round(p));
                continue;
            }
            if (primitive instanceof EffectPrimitive.ModifyOverDrive odMod
                    && odMod.mode() == OdModifyMode.POINT_DOWN) {
                double p = part.power().isEmpty() || part.power().getFirst() == null ? 0.0 : part.power().getFirst();
                if (p > 0.0) {
                    state.odGauge = Math.max(0.0, state.odGauge - p * 100.0);
                }
                continue;
            }
            if (primitive instanceof EffectPrimitive.HealDp healDp) {
                double p = part.power().isEmpty() || part.power().getFirst() == null ? 0.0 : part.power().getFirst();
                if (p > 0.0 && !ctx.enemy.dpBars.isEmpty()) {
                    int idx = Math.min(Math.max(0, state.barIndex), ctx.enemy.dpBars.size() - 1);
                    double maxDp = ctx.enemy.dpBars.get(idx).value();
                    String mode = healDp.mode().name();
                    double delta = ("RATE".equals(mode) || "REVIVE_RATE".equals(mode)) ? maxDp * p : p;
                    state.enemyDp = Math.min(maxDp, state.enemyDp + delta);
                    if (state.enemyDp > 0.0 && state.broken) {
                        state.broken = false;
                    }
                }
                continue;
            }
            TargetType tt = part.targetType();
            if (tt == TargetType.SELF) {
                DerivedSource selfSource = new DerivedSource(
                        ENEMY_TARGET_INDEX, skillId, 1, ENEMY_TARGET_INDEX, EffectTiming.ON_ENEMY_TURN_START, false);
                applyPart(ctx, state, selfSource, part);
            } else if (tt == TargetType.ALL) {
                CompiledSkillPart singlePart = copyPartWithTarget(part, TargetType.ALLY_SINGLE);
                for (int pos = 0; pos < Math.min(FRONT_SLOTS, ctx.partySize()); pos++) {
                    int member = state.order[pos];
                    if (member >= 0 && member < ctx.partySize() && state.hp[member] > 0.0) {
                        if (isDerivedDebuff(part) && tryConsumeDerivedDebuffGuard(ctx, state, member)) {
                            continue;
                        }
                        DerivedSource pSource = new DerivedSource(
                                ENEMY_TARGET_INDEX, skillId, 1, member, EffectTiming.ON_ENEMY_TURN_START, false);
                        applyPart(ctx, state, pSource, singlePart);
                    }
                }
            } else if (tt == TargetType.SINGLE && singleTarget >= 0) {
                if (!(isDerivedDebuff(part) && tryConsumeDerivedDebuffGuard(ctx, state, singleTarget))) {
                    CompiledSkillPart singlePart = copyPartWithTarget(part, TargetType.ALLY_SINGLE);
                    DerivedSource pSource = new DerivedSource(
                            ENEMY_TARGET_INDEX, skillId, 1, singleTarget, EffectTiming.ON_ENEMY_TURN_START, false);
                    applyPart(ctx, state, pSource, singlePart);
                }
            }
        }
    }

    private static boolean isDerivedDebuff(CompiledSkillPart part) {
        EffectPrimitive p = part.primitive();
        if (p instanceof EffectPrimitive.AttackModifier m) {
            return m.mode().name().contains("DOWN");
        }
        if (p instanceof EffectPrimitive.DefenseModifier m) {
            return m.mode().name().contains("DOWN");
        }
        if (p instanceof EffectPrimitive.WeaknessAndResistModifier m) {
            String mode = m.mode().name();
            return "FRAGILE".equals(mode) || mode.startsWith("RESIST_DOWN");
        }
        return p instanceof EffectPrimitive.StatusAilment;
    }

    private static boolean tryConsumeDerivedDebuffGuard(DerivedContext ctx, DerivedState state, int memberIndex) {
        for (int i = 0; i < state.statuses.size(); i++) {
            DerivedStatus st = state.statuses.get(i);
            if (st.targetIndex != memberIndex) {
                continue;
            }
            SpecialStatusIr ir = ctx.findStatus(st.id);
            boolean isGuard = st.id == 244000111 || (ir != null && "DebuffGuard".equals(ir.type()));
            if (isGuard) {
                if (st.exitCond == EffectExitCond.COUNT) {
                    decay(state, i);
                }
                return true;
            }
        }
        return false;
    }

    private static void applyDerivedEnemyAttacks(
            DerivedContext ctx, DerivedState state, CompiledSkill skill, int singleTarget) {
        double enemyPerc = (!Double.isFinite(ctx.enemy.atkRate) || ctx.enemy.atkRate <= 0.0)
                ? 1.0 : (ctx.enemy.atkRate >= 10.0 ? ctx.enemy.atkRate / 100.0 : ctx.enemy.atkRate);
        double baseHitOd = Math.max(0.0, ctx.config.baseHitOdPercent());
        for (CompiledSkillPart part : skill.attackParts()) {
            if (part == null) {
                continue;
            }
            if (!part.cond().isBlank()
                    && !DSL_EVALUATOR.evaluate(part.cond(), toEnemyDslState(ctx, state))) {
                continue;
            }
            boolean isAll = part.targetType() == TargetType.ALL
                    || part.targetType() == TargetType.ALLY_ALL
                    || part.targetType() == TargetType.ALLY_FRONT;
            int hitCount = part.hits().isEmpty() ? 1 : part.hits().size();
            DefenseBiasType bias = (part.statWeights() == null || part.statWeights().con() >= part.statWeights().spr())
                    ? DefenseBiasType.HP : DefenseBiasType.DP;
            double skillMin = part.power().isEmpty() || part.power().getFirst() == null ? 0.0 : part.power().getFirst();
            double skillMax = part.power().size() >= 2 && part.power().get(1) != null ? part.power().get(1) : skillMin;
            double skillDiff = Math.max(0.0, part.diffForMax());
            if (skillDiff == 0.0 && skillMax <= 0.0 && skillMin > 0.0) {
                skillMax = skillMin;
            }
            if (isAll) {
                for (int pos = 0; pos < Math.min(FRONT_SLOTS, ctx.partySize()); pos++) {
                    int m = state.order[pos];
                    if (m >= 0 && m < ctx.partySize() && state.hp[m] > 0.0) {
                        applyDerivedIncomingHits(ctx, state, m, bias, enemyPerc, skillMin, skillMax, skillDiff, hitCount, baseHitOd);
                    }
                }
            } else if (singleTarget >= 0 && state.hp[singleTarget] > 0.0) {
                applyDerivedIncomingHits(ctx, state, singleTarget, bias, enemyPerc, skillMin, skillMax, skillDiff, hitCount, baseHitOd);
            }
        }
    }

    private static void applyDerivedIncomingHits(
            DerivedContext ctx,
            DerivedState state,
            int memberIndex,
            DefenseBiasType bias,
            double enemyPerc,
            double skillMin,
            double skillMax,
            double skillDiff,
            int hitCount,
            double baseHitOd) {
        DerivedMember member = ctx.party.get(memberIndex);
        int landed = 0;
        for (int h = 0; h < hitCount; h++) {
            if (state.hp[memberIndex] <= 0.0) {
                break;
            }
            IncomingDamageRequest req = new IncomingDamageRequest(
                    member.stats.con,
                    member.stats.mnd,
                    bias,
                    ctx.enemy.paramBorder,
                    enemyPerc,
                    skillMin,
                    skillMax,
                    skillDiff,
                    false,
                    member.equipment.silverNecklace(),
                    0.0,
                    List.of());
            IncomingDamageResult calc = IncomingDamageCalculator.calculate(req);
            double damage = hitCount > 1 ? calc.avgDmg() / hitCount : calc.avgDmg();
            if (damage > 0.0) {
                if (state.dp[memberIndex] > 0.0) {
                    state.dp[memberIndex] = Math.max(0.0, state.dp[memberIndex] - damage);
                } else {
                    state.hp[memberIndex] = Math.max(0.0, state.hp[memberIndex] - damage);
                }
            }
            landed++;
        }
        if (landed > 0 && baseHitOd > 0.0) {
            state.odGauge += landed * baseHitOd;
        }
    }

    private static int resolveDerivedSingleTarget(DerivedContext ctx, DerivedState state) {
        for (int pos = 0; pos < Math.min(FRONT_SLOTS, ctx.partySize()); pos++) {
            int m = state.order[pos];
            if (m >= 0 && m < ctx.partySize() && state.hp[m] > 0.0) {
                return m;
            }
        }
        return -1;
    }

    private static CompiledSkill findEnemySkill(List<CompiledSkill> skills, int skillId) {
        for (CompiledSkill sk : skills) {
            if (sk != null && sk.id() == skillId) {
                return sk;
            }
        }
        return null;
    }

    private static CompiledSkillPart copyPartWithTarget(CompiledSkillPart part, TargetType targetType) {
        return new CompiledSkillPart(
                part.label(), part.primitive(), targetType, part.weaponType(), part.elements(),
                part.power(), part.value(), part.strval(), part.dv(), part.diffForMax(),
                part.multipliers(), part.statWeights(), part.growth(), part.hits(),
                part.cond(), part.hitCondition(), part.targetCondition(),
                part.specialStatusLabels(), part.lifecycle(), part.branches(), part.strvalTexts());
    }

    /** 结算一个成员行动，包括普攻与主动技能的消耗、效果、攻击和日志伤害。 */
    private static void resolveAction(
            DerivedContext ctx,
            DerivedState state,
            GoldenRotationSpec.ActionSpec action) {
        DerivedMember member = ctx.party.get(action.memberIndex());
        if (!isFront(ctx, state, member.index)) {
            throw new IllegalArgumentException("行动成员不在前排: " + member.index);
        }
        double actionDamage = 0.0;
        if (action.skillId() == -1) {
            List<String> elements = nonEmpty(member.element);
            DerivedModifiers mods = modifiersFor(
                    ctx, state, member.index, member.weaponType, elements, true, action.targetIndex());
            DerivedShield shield = evaluateElementShield(
                    ctx.enemy, state, elements, false);
            double weaponWeak = ctx.enemy.resistances.elementWeaknessBonus().getOrDefault(
                    normalizedElement(member.weaponType), 0.0);
            double elementWeak = ctx.enemy.resistances.elementWeaknessBonus().getOrDefault(
                    firstElement(elements), 0.0);
            double maxPower = DamageCalculator.spModelMaxPower(0.0, false);
            double baseDiff = DamageCalculator.spModelBaseDiff(0.0);
            double weighted = weightedStat(member.stats, null);
            DerivedBaseDamage base = calculateBaseDamage(
                    ctx, member, maxPower, 1, baseDiff, weighted, weaponWeak, elementWeak,
                    elements, mods, shield, 1.0, 1.0, odMultiplier(ctx, state), false, 0.0);
            actionDamage = resolveAttack(
                    ctx, state, member, new double[] {1.0}, base.dp, base.hp, 0.0, mods, base.resist);
        } else {
            DerivedSkillLoadout loadout = member.findSkill(action.skillId());
            if (loadout == null) {
                throw new IllegalArgumentException("成员未装备技能: " + action.skillId());
            }
            CompiledSkill skill = loadout.skill;
            if (loadout.uses == 0) {
                throw new IllegalArgumentException("技能剩余使用次数不足: " + skill.id());
            }
            if (skill.intervalTurn() > 0 && state.turn < skill.intervalTurn()) {
                throw new IllegalArgumentException("技能尚未到达可用的间隔回合: " + skill.id());
            }
            if (!skill.cond().isBlank()
                    && !DSL_EVALUATOR.evaluate(
                            skill.cond(), toDslState(ctx, state, member.index))) {
                throw new IllegalArgumentException("技能释放条件未满足: " + skill.id());
            }
            int effectiveCost = effectiveCost(ctx, state, member.index, skill);
            if (!hasEnoughResource(state, member.index, skill.consumeType(), effectiveCost, skill.advSkill())) {
                throw new IllegalArgumentException("资源不足，无法支付技能消耗: " + skill.id());
            }
            consumeResource(state, member.index, skill.consumeType(), effectiveCost, skill.advSkill());
            if (loadout.uses > 0) {
                loadout.uses--;
            }

            boolean ignoreElementShield = false;
            DerivedSource preSource = new DerivedSource(
                    member.index, skill.id(), loadout.level, action.targetIndex(),
                    EffectTiming.NONE, false);
            for (CompiledSkillPart part : skill.preEffects()) {
                if (isIgnoreElementShield(ctx, state, member.index, part)) {
                    ignoreElementShield = true;
                }
                applyPart(ctx, state, preSource, part);
            }

            if (!skill.attackParts().isEmpty()) {
                List<String> elements = attackElements(member, skill.attackParts());
                double[] ratios = attackPowerRatios(skill);
                String weapon = weaponType(member, skill);
                DerivedModifiers mods = modifiersFor(
                        ctx, state, member.index, weapon, elements, false, action.targetIndex());
                DerivedShield shield = evaluateElementShield(
                        ctx.enemy, state, elements, ignoreElementShield);
                if (ctx.enemy.elementShield != null
                        && !shield.ignoredByEffect
                        && shield.remainingLayers > 0
                        && shield.damageMultiplier >= 1.0) {
                    if (state.elementShieldRemaining > 0) {
                        state.elementShieldRemaining--;
                    }
                }
                for (CompiledSkillPart part : skill.attackParts()) {
                    actionDamage += resolveAttackPart(
                            ctx, state, member, loadout.level, skill, part, weapon, elements,
                            mods, shield, ratios, effectiveCost);
                }
                onAttackSkillUsed(
                        state, member.index, action.targetIndex(), elementMaskFromNames(elements));
            }

            DerivedSource postSource = new DerivedSource(
                    member.index, skill.id(), loadout.level, action.targetIndex(),
                    EffectTiming.NONE, false);
            for (CompiledSkillPart part : skill.postEffects()) {
                applyPart(ctx, state, postSource, part);
            }
            loadout.castCount++;
        }
        if (actionDamage > 0.0) {
            state.totalDamage += actionDamage;
        }
    }

    /** 计算一个攻击部位的最终伤害并推进命中、血条、破坏率和 OD。 */
    private static double resolveAttackPart(
            DerivedContext ctx,
            DerivedState state,
            DerivedMember member,
            int skillLevel,
            CompiledSkill skill,
            CompiledSkillPart part,
            String weapon,
            List<String> profileElements,
            DerivedModifiers mods,
            DerivedShield shield,
            double[] powerRatios,
            int effectiveCost) {
        double maxPower = attackMaxPower(part, effectiveCost, skill.targetType() == TargetType.ALL);
        double baseDiff = part.diffForMax() > 0
                ? part.diffForMax() : DamageCalculator.spModelBaseDiff(effectiveCost);
        double weighted = weightedStat(member.stats, part.statWeights());
        double weaponWeak = ctx.enemy.resistances.elementWeaknessBonus().getOrDefault(
                normalizedElement(weapon), 0.0);
        String element = part.elements().isEmpty()
                ? firstElement(profileElements) : normalizedElement(part.elements().getFirst());
        double elementWeak = element.isEmpty() ? 0.0
                : ctx.enemy.resistances.elementWeaknessBonus().getOrDefault(element, 0.0);
        PartMultipliers multipliers = part.multipliers();
        double dpMultiplier = multipliers == null ? 1.0 : multipliers.dp();
        double hpMultiplier = multipliers == null ? 1.0 : multipliers.hp();
        double skillDr = multipliers == null ? 1.0 : multipliers.dr();
        // 贯穿暴击：弱点倍率不为负、必定暴击，且弱点倍率存在下限。
        boolean isPenCrit = part.primitive() instanceof EffectPrimitive.SkillAttack attack
                && attack.variant() == AttackVariant.PENETRATION_CRITICAL;
        double effWeaponWeak = isPenCrit ? Math.max(0.0, weaponWeak) : weaponWeak;
        double effElementWeak = isPenCrit ? Math.max(0.0, elementWeak) : elementWeak;
        double penFloor = isPenCrit ? firstPositiveValue(part, 2.0) : 0.0;
        DerivedBaseDamage base = calculateBaseDamage(
                ctx, member, maxPower, Math.max(1, skillLevel), baseDiff, weighted,
                effWeaponWeak, effElementWeak,
                element.isEmpty() ? profileElements : List.of(element),
                mods, shield, dpMultiplier, hpMultiplier,
                odMultiplier(ctx, state), isPenCrit, penFloor);
        return resolveAttack(
                ctx, state, member, powerRatios, base.dp, base.hp, skillDr, mods, base.resist);
    }

    /** 按 hbr-core 伤害管线计算 DP/HP 基础伤害并应用属性盾倍率与上限。 */
    private static DerivedBaseDamage calculateBaseDamage(
            DerivedContext ctx,
            DerivedMember member,
            double maxPower,
            int level,
            double baseDiff,
            double weighted,
            double weaponWeak,
            double elementWeak,
            List<String> attackElements,
            DerivedModifiers mods,
            DerivedShield shield,
            double dpMultiplier,
            double hpMultiplier,
            double odMultiplier,
            boolean penetrationCritical,
            double weaknessFloor) {
        boolean forceCrit = mods.forceCrit || penetrationCritical;
        // 统一弱点/抵抗口径：综合武器倍率 × (1 + 元素弱点/抗性 + 减抗)，贯穿暴击按规则抬升下限。
        double weaknessTotal = DamageCalculator.calcWeaknessTotal(mods.weaknesses, ctx.enemy.paramBorder);
        double rawWeaknessFactor = DamageCalculator.calcWeaknessFactor(weaponWeak, elementWeak, weaknessTotal);
        double effectiveWeaknessFactor = (penetrationCritical && weaknessFloor > 0.0)
                ? Math.max(rawWeaknessFactor, weaknessFloor)
                : rawWeaknessFactor;
        boolean hittingWeakness = effectiveWeaknessFactor > 1.0 + 1e-9;
        boolean resist = effectiveWeaknessFactor < 1.0 - 1e-9;

        // 脆弱归入减防乘区，且仅在命中弱点时生效。
        List<DebuffSkillInput> effectiveDebuffs = mods.debuffs;
        if (hittingWeakness && !mods.fragiles.isEmpty()) {
            List<DebuffSkillInput> merged = new ArrayList<>(mods.debuffs.size() + mods.fragiles.size());
            merged.addAll(mods.debuffs);
            merged.addAll(mods.fragiles);
            effectiveDebuffs = merged;
        }

        // 心眼、充能、场地并入加攻乘区累加，不再作为独立乘区连乘。
        double mindEyeAtkBonus = (mods.mindEye && hittingWeakness && mods.mindEyeBonus > 0.0)
                ? mods.mindEyeBonus
                : 0.0;
        double chargeAtkBonus = (mods.charged && mods.chargeBonus > 0.0)
                ? mods.chargeBonus
                : 0.0;
        double zoneAtkBonus = (mods.zoneMultiplier > 1.0
                && zoneMatchesElements(mods.zoneElement, attackElements))
                ? (mods.zoneMultiplier - 1.0) * 100.0
                : 0.0;
        double effectivePassiveAtk = mods.passiveAtk + mindEyeAtkBonus + chargeAtkBonus + zoneAtkBonus;

        DamageInput input = new DamageInput(
                new SkillInput(
                        maxPower,
                        level,
                        baseDiff,
                        weighted,
                        mods.whiteBonus,
                        ctx.enemy.paramBorder,
                        forceCrit,
                        0,
                        1.0,
                        1.0,
                        1.0),
                mods.buffs,
                effectivePassiveAtk,
                new EquipmentConfig(
                        member.equipment.ring(),
                        member.equipment.silverNecklace(),
                        member.equipment.hpEarring(),
                        member.equipment.hitCount()),
                effectiveDebuffs,
                mods.passiveDef,
                mods.weaknesses,
                weaponWeak,
                elementWeak,
                mods.extraCritDamage == 0.0
                        ? CritDamageConfig.DEFAULT
                        : CritDamageConfig.standard(mods.extraCritDamage),
                1.0,
                1.0,
                odMultiplier,
                1.0,
                ctx.mode,
                attenuationConfig(ctx),
                false,
                List.of());
        DamageResult result = DamageCalculator.calculateAll(input);
        double adjusted = result.preAttenuation();
        if (penetrationCritical
                && result.weaknessFactor() > 0.0
                && result.weaknessFactor() < weaknessFloor) {
            // 贯穿暴击的弱点倍率下限：低于下限时抬升到下限。
            adjusted *= weaknessFloor / result.weaknessFactor();
        }
        return new DerivedBaseDamage(
                applyShieldCap(adjusted * dpMultiplier, shield),
                applyShieldCap(adjusted * hpMultiplier, shield),
                resist);
    }

    /** 返回部位首个正数数值参数，缺失或非正时返回给定缺省值。 */
    private static double firstPositiveValue(CompiledSkillPart part, double fallback) {
        if (!part.value().isEmpty() && part.value().getFirst() != null && part.value().getFirst() > 0.0) {
            return part.value().getFirst();
        }
        return fallback;
    }

    private static boolean zoneMatchesElements(String zoneElement, List<String> attackElements) {
        if (zoneElement == null || zoneElement.isBlank()) {
            return true;
        }
        if (attackElements == null || attackElements.isEmpty()) {
            return false;
        }
        for (String element : attackElements) {
            if (element != null && zoneElement.equalsIgnoreCase(element)) {
                return true;
            }
        }
        return false;
    }

    /** 依次结算本体命中、DP/HP 切换、破坏率、OD 产出与多血条推进。 */
    private static double resolveAttack(
            DerivedContext ctx,
            DerivedState state,
            DerivedMember member,
            double[] ratios,
            double dpBaseDamage,
            double hpBaseDamage,
            double skillDr,
            DerivedModifiers mods,
            boolean resist) {
        AttackHitResolveResult hit = AttackHitResolver.resolve(new AttackHitResolveInput(
                ratios,
                0,
                mods.bigChain,
                0,
                mods.smallChain,
                dpBaseDamage,
                hpBaseDamage,
                state.enemyDp,
                state.enemyHp,
                state.breakRate,
                ctx.enemy.maxBreakRate > 0.0 ? ctx.enemy.maxBreakRate : null,
                ctx.enemy.destructionRatePerHit,
                skillDr,
                member.equipment.hpEarring(),
                false,
                mods.breakRateBonus,
                new AttackOdParams(
                        0.0,
                        1,
                        0.0,
                        ctx.enemy.odRate > 0 ? ctx.enemy.odRate : 100.0,
                        mods.odRiseBonus,
                        0.0,
                        resist),
                attenuationFunction(ctx)));
        state.odGauge += hit.odResult().totalOdPercent();
        state.breakRate = hit.finalBreakRate();
        applyPostAttackBars(ctx.enemy, state, hit.remainingDp(), hit.remainingHp(), hit.dpBroken());
        return hit.totalPostAttenuationDamage();
    }

    /** 推进敌方多管 DP/HP，复现 V1 在 DP 破条时优先切换下一管的顺序。 */
    private static void applyPostAttackBars(
            DerivedEnemy enemy,
            DerivedState state,
            double remainingDp,
            double remainingHp,
            boolean dpBrokenThisHit) {
        double normalizedDp = Math.max(0.0, remainingDp);
        double normalizedHp = Math.max(0.0, remainingHp);
        int originalBarIndex = state.barIndex;
        if (enemy.dpBars.size() > 1 && dpBrokenThisHit
                && originalBarIndex + 1 < enemy.dpBars.size()) {
            int nextIndex = originalBarIndex + 1;
            state.barIndex = nextIndex;
            state.enemyDp = enemy.dpBars.get(nextIndex).value();
            state.broken = false;
            state.enemyPatternCursor = 0;
            return;
        }
        if (normalizedDp <= 0.0) {
            state.enemyDp = 0.0;
            if (dpBrokenThisHit || !enemy.dpBars.isEmpty()) {
                state.broken = true;
            }
            if (dpBrokenThisHit && !enemy.dpBars.isEmpty()) {
                state.enemyPatternCursor = 0;
            }
        } else {
            state.enemyDp = normalizedDp;
        }
        if (enemy.hpBars.size() > 1 && normalizedHp <= 0.0
                && originalBarIndex + 1 < enemy.hpBars.size()) {
            int nextIndex = originalBarIndex + 1;
            state.barIndex = nextIndex;
            state.enemyHp = enemy.hpBars.get(nextIndex).value();
            state.enemyPatternCursor = 0;
        } else {
            state.enemyHp = normalizedHp;
        }
    }

    /** 返回敌方是否已在最后一管 HP 被击败。 */
    private static boolean isEnemyDefeated(DerivedContext ctx, DerivedState state) {
        return state.enemyHp <= 0.0 && state.barIndex >= Math.max(0, ctx.enemy.hpBars.size() - 1);
    }

    /** 判定属性盾是否命中克制属性、被无视或按比例减伤。 */
    private static DerivedShield evaluateElementShield(
            DerivedEnemy enemy,
            DerivedState state,
            List<String> elements,
            boolean ignore) {
        ElementShieldIr shield = enemy.elementShield;
        int remaining = state.elementShieldRemaining;
        if (shield == null || remaining <= 0 || shield.elements().isEmpty()) {
            return new DerivedShield(1.0, 0L, false, remaining);
        }
        if (ignore) {
            return new DerivedShield(1.0, 0L, true, remaining);
        }
        for (String element : elements) {
            if (element == null) {
                continue;
            }
            for (String shieldElement : shield.elements()) {
                if (shieldElement != null && element.equalsIgnoreCase(shieldElement)) {
                    return new DerivedShield(1.0, shield.damageLimit(), false, remaining);
                }
            }
        }
        double multiplier = Math.max(0.0, 1.0 - shield.defUpRate());
        return new DerivedShield(multiplier, shield.damageLimit(), false, remaining);
    }

    /** 对伤害应用属性盾倍率与单次伤害上限。 */
    private static double applyShieldCap(double damage, DerivedShield shield) {
        double value = Math.max(0.0, damage * shield.damageMultiplier);
        if (shield.damageCap > 0L) {
            value = Math.min(value, shield.damageCap);
        }
        return Math.max(0.0, value);
    }

    /** 将攻击动作中的非敌方目标索引归一化为默认敌方主目标索引，与模拟器保持一致。 */
    private static int normalizeEnemyTargetIndex(int targetIndex) {
        return targetIndex < 0 ? targetIndex : BattleRuntimeState.ENEMY_TARGET_INDEX;
    }

    /** 将状态池映射为独立修正快照，保持主动与被动分组和连击归属。 */
    private static DerivedModifiers modifiersFor(
            DerivedContext ctx,
            DerivedState state,
            int attackerIndex,
            String weaponType,
            List<String> elements,
            boolean normalAttack,
            int targetIndex) {
        DerivedModifiers result = new DerivedModifiers();
        if (state.statuses.isEmpty()) {
            return result;
        }
        int enemyTargetIndex = normalizeEnemyTargetIndex(targetIndex);
        DerivedStatus zone = latestZone(ctx, state);
        if (zone != null) {
            result.zone = zone.ir.type().isEmpty() ? zone.ir.label() : zone.ir.type();
            result.zoneMultiplier = zone.value > 0.0 ? zone.value : 1.0;
            result.zoneElement = state.zoneElement;
        }
        // W1 攻击元素匹配：无属性状态匹配全部攻击，虚属性双向桥接常规五元素，其余按位与匹配。
        int attackElementMask = elementMaskFromNames(elements);
        for (DerivedStatus status : selectStatuses(ctx, state, attackerIndex)) {
            if (elementMatchesAttack(status.elementMask, attackElementMask)) {
                mapAttackerStatus(result, status, normalAttack);
            }
        }
        for (DerivedStatus status : selectStatuses(ctx, state, enemyTargetIndex)) {
            if (elementMatchesAttack(status.elementMask, attackElementMask)) {
                mapEnemyStatus(result, status);
            }
        }
        return result;
    }

    /** 按限类、主被动与数值优先级选出本次修正实际生效的状态层。 */
    private static List<DerivedStatus> selectStatuses(
            DerivedContext ctx,
            DerivedState state,
            int targetIndex) {
        Map<String, List<DerivedStatus>> groups = new LinkedHashMap<>();
        List<DerivedStatus> selected = new ArrayList<>();
        for (int index = 0; index < state.statuses.size(); index++) {
            DerivedStatus status = state.statuses.get(index);
            if (status.targetIndex != targetIndex) {
                continue;
            }
            SpecialStatusIr ir = ctx.findStatus(status.id);
            if (ir == null) {
                continue;
            }
            // 承伤上限保护全量参与聚合取最小正值，不受单独发动与两层上限截断。
            if (status.id == TAKEN_DAMAGE_LIMIT_STATUS_ID || "TakenDamageLimit".equals(ir.type())) {
                selected.add(status);
                continue;
            }
            String category = ir.limitCategory();
            String key = (category.isEmpty() ? "ID:" + status.id : "LC:" + category)
                    + (status.passive ? "|passive" : "|active");
            // W1 分桶限类按非零 elementBits 与永续（ETERNAL）独立分组，互不占满双层上限。
            if (isW1BucketedCategory(ir.type(), category)) {
                int elementBits = status.elementMask & ELEMENT_ALL_MASK;
                if (elementBits != 0) {
                    key = key + "|E" + elementBits;
                }
                if (status.exitCond == EffectExitCond.ETERNAL) {
                    key = key + "|ET";
                }
            }
            groups.computeIfAbsent(key, ignored -> new ArrayList<>()).add(status);
        }
        for (List<DerivedStatus> group : groups.values()) {
            if (group.size() == 1) {
                selected.add(group.getFirst());
                continue;
            }
            boolean passive = group.getFirst().passive;
            boolean forcedOne = false;
            boolean criticalDamage = false;
            for (DerivedStatus status : group) {
                SpecialStatusIr ir = ctx.findStatus(status.id);
                if (ir == null) {
                    continue;
                }
                forcedOne |= ir.forcedOne();
                criticalDamage |= isCriticalDamageUp(ir.type(), ir.limitCategory());
            }
            int cap = forcedOne ? 1
                    : (passive && criticalDamage ? Integer.MAX_VALUE : MAX_LAYERS);
            List<DerivedStatus> ordered = new ArrayList<>(group);
            ordered.sort((left, right) -> {
                int comparison = Double.compare(right.value, left.value);
                if (comparison != 0) {
                    return comparison;
                }
                boolean leftEternal = left.exitCond == EffectExitCond.ETERNAL;
                boolean rightEternal = right.exitCond == EffectExitCond.ETERNAL;
                if (leftEternal != rightEternal) {
                    return leftEternal ? -1 : 1;
                }
                comparison = Integer.compare(right.remaining, left.remaining);
                if (comparison != 0) {
                    return comparison;
                }
                return Integer.compare(
                        state.statuses.indexOf(right),
                        state.statuses.indexOf(left));
            });
            for (int cursor = 0; cursor < ordered.size() && cursor < cap; cursor++) {
                selected.add(ordered.get(cursor));
            }
        }
        return selected;
    }

    /** 映射攻击者或敌方目标槽上的状态修正。 */
    private static void mapAttackerStatus(
            DerivedModifiers result,
            DerivedStatus status,
            boolean normalAttack) {
        SpecialStatusIr ir = status.ir;
        String type = ir.type();
        String limitCategory = ir.limitCategory();
        double value = status.value;
        if (isAttackUp(type, limitCategory)) {
            if (!attackUpEffective(type, normalAttack)) {
                return;
            }
            if (status.passive) {
                result.passiveAtk += value;
            } else if (value > 0.0) {
                result.buffs.add(buffRow(displayName(ir, status.id), value));
            }
            return;
        }
        if (isCriticalDamageUp(type, limitCategory)) {
            result.extraCritDamage += value;
            return;
        }
        if (CRITICAL_RATE_UP.equals(type) || CRITICAL_RATE_UP.equals(limitCategory)) {
            result.critRateBonus += value;
            if (result.critRateBonus >= 100.0) {
                result.forceCrit = true;
            }
            return;
        }
        if (FUNNEL.equals(type) || FUNNEL.equals(limitCategory)) {
            int hits = Math.max(0, (int) Math.round(value));
            if (status.passive) {
                result.smallChain += hits;
            } else {
                result.bigChain += hits;
            }
            return;
        }
        if (MIND_EYE.equals(type) || MIND_EYE.equals(limitCategory)) {
            result.mindEye = true;
            result.mindEyeBonus = Math.max(result.mindEyeBonus, value);
            return;
        }
        if (BUFF_CHARGE.equals(type) || "Charge".equals(type)) {
            result.charged = true;
            result.chargeBonus = Math.max(result.chargeBonus, value);
            result.critRateBonus += 20.0;
            if (result.critRateBonus >= 100.0) {
                result.forceCrit = true;
            }
            return;
        }
        if (DAMAGE_RATE_UP_TYPES.contains(type) || DAMAGE_RATE_UP_LIMIT.equals(limitCategory)) {
            result.breakRateBonus += value;
            return;
        }
        if (OD_RISE.equals(type)
                || OD_RISE_INCLUDE_NORMAL.equals(type)
                || OD_RISE_LIMIT.equals(limitCategory)) {
            if (odRiseEffective(type, normalAttack)) {
                result.odRiseBonus += value;
            }
            return;
        }
        if (WHITE_BONUS_TYPES.contains(type)) {
            result.whiteBonus += value;
        }
    }

    /** 映射敌方目标槽上的减防与弱点状态。 */
    private static void mapEnemyStatus(DerivedModifiers result, DerivedStatus status) {
        SpecialStatusIr ir = status.ir;
        String type = ir.type();
        String limitCategory = ir.limitCategory();
        double value = status.value;
        if (DEFENSE_DOWN.equals(type) || DEFENSE_DOWN.equals(limitCategory)) {
            if (status.passive) {
                result.passiveDef += value;
            } else if (value > 0.0) {
                result.debuffs.add(debuffRow(displayName(ir, status.id), value));
            }
            return;
        }
        if (FRAGILE.equals(type) || FRAGILE.equals(limitCategory)) {
            if (value > 0.0) {
                result.fragiles.add(debuffRow(displayName(ir, status.id), value));
            }
            return;
        }
        if (RESIST_DOWN.equals(type) || RESIST_DOWN.equals(limitCategory)) {
            if (value > 0.0) {
                result.weaknesses.add(debuffRow(displayName(ir, status.id), value));
            }
            return;
        }
        if (DAMAGE_RATE_RESIST_DOWN.equals(type)) {
            result.breakRateBonus += value;
        } else if (DAMAGE_RATE_RESIST_UP.equals(type)) {
            result.breakRateBonus -= value;
        }
    }

    /** 返回状态池中最后一条领域槽。 */
    private static DerivedStatus latestZone(DerivedContext ctx, DerivedState state) {
        DerivedStatus latest = null;
        for (DerivedStatus status : state.statuses) {
            if (isZone(ctx.findStatus(status.id))) {
                latest = status;
            }
        }
        return latest;
    }

    /** 应用一个编译效果部位。 */
    private static void applyPart(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part) {
        if (!part.cond().isBlank()
                && !DSL_EVALUATOR.evaluate(part.cond(), toDslState(ctx, state, source.ownerIndex))) {
            return;
        }
        EffectPrimitive primitive = part.primitive();
        if (primitive instanceof EffectPrimitive.SkillAttack
                || primitive instanceof EffectPrimitive.NormalAttack) {
            return;
        }
        if (primitive instanceof EffectPrimitive.ModifySp modifySp) {
            applyModifySp(ctx, state, source, part, modifySp);
        } else if (primitive instanceof EffectPrimitive.ModifyOverDrive modifyOd) {
            applyModifyOverDrive(ctx, state, source, part, modifyOd);
        } else if (primitive instanceof EffectPrimitive.AttackModifier modifier) {
            applyModifier(ctx, state, source, part, attackType(modifier), true);
        } else if (primitive instanceof EffectPrimitive.DefenseModifier modifier) {
            applyModifier(ctx, state, source, part,
                    "Defense" + direction(modifier.mode().name()),
                    !"BORDER_REF_PARAM_DOWN".equals(modifier.mode().name()));
        } else if (primitive instanceof EffectPrimitive.CriticalModifier modifier) {
            applyModifier(ctx, state, source, part, criticalType(modifier.mode().name()), true);
        } else if (primitive instanceof EffectPrimitive.MindEyeModifier) {
            applyModifier(ctx, state, source, part, "MindEye", true);
        } else if (primitive instanceof EffectPrimitive.ChargeModifier modifier) {
            applyModifier(ctx, state, source, part,
                    "CHARGE".equals(modifier.mode().name()) ? "Charge" : "BuffCharge", true);
        } else if (primitive instanceof EffectPrimitive.ZoneEffect modifier) {
            String type = zoneType(modifier.mode().name());
            String element = part.elements() != null && !part.elements().isEmpty()
                    ? part.elements().getFirst()
                    : ("Zone".equals(type) ? "" : type);
            applyModifier(ctx, state, source, part, type, false);
            state.zoneElement = element;
        } else if (primitive instanceof EffectPrimitive.BuffDebuffAmplifier amplifier) {
            String type = title(amplifier.mode().name());
            applyModifier(ctx, state, source, part, type, false);
        } else if (primitive instanceof EffectPrimitive.WeaknessAndResistModifier modifier) {
            applyModifier(ctx, state, source, part, resistType(modifier.mode().name()), true);
        } else if (primitive instanceof EffectPrimitive.DestructionRateModifier modifier) {
            applyDestructionRate(ctx, state, source, part, modifier);
        } else if (primitive instanceof EffectPrimitive.AdditionalTurnEffect) {
            applyAdditionalTurn(ctx, state, source, part);
        } else if (primitive instanceof EffectPrimitive.TokenEffect tokenEffect) {
            applyTokenEffect(ctx, state, source, part, tokenEffect);
        } else if (primitive instanceof EffectPrimitive.HealDp healDp) {
            applyHealDp(ctx, state, source, part, healDp);
        } else if (primitive instanceof EffectPrimitive.StatParamModifier statModifier) {
            applyStatParam(ctx, state, source, part, statModifier);
        } else if (primitive instanceof EffectPrimitive.DispelEffect dispelEffect) {
            applyDispel(ctx, state, source, part, dispelEffect);
        } else if (primitive instanceof EffectPrimitive.SkillCountModifier countModifier) {
            applySkillCount(ctx, state, source, part, countModifier);
        } else if (primitive instanceof EffectPrimitive.DefenseUtility utility) {
            applyDerivedDefenseUtility(ctx, state, source, part, utility);
        } else if (primitive instanceof EffectPrimitive.StatusAilment ailment) {
            applyStatusAilment(ctx, state, source, part, ailment);
        }
    }

    /**
     * 异常状态入池：与运行时一致按悲观口径放行敌方确定性与概率异常，并按部位生命周期与元素掩码写入。
     * 敌方 ALL/SINGLE 的减益守护已在敌方效果循环中统一消费，此处不再重复扣减。
     */
    private static void applyStatusAilment(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            EffectPrimitive.StatusAilment ailment) {
        double prob = interpolatedPower(part, source);
        boolean deterministic = !ailment.random() || (!part.power().isEmpty() && prob >= 1.0);
        boolean fromEnemy = BattleRuntimeState.isEnemyTarget(source.ownerIndex);
        // 黄金轴使用默认悲观口径：乐观口径跳过的敌方概率异常在悲观口径下必写入，我方概率异常则不写入。
        if (!deterministic && !fromEnemy) {
            return;
        }
        String type = ailment.ailmentKey().isBlank() ? ailment.sourceSkillType() : ailment.ailmentKey();
        for (int target : resolveTargets(ctx, state, source, part)) {
            applyStatus(ctx, state, buildApplication(ctx, source, part, target, type, type, false));
        }
    }

    /** 独立推导防御辅助效果状态入池（匹配 Wave 1 的 15 种 DefenseUtilityMode）。 */
    private static void applyDerivedDefenseUtility(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            EffectPrimitive.DefenseUtility utility) {
        DefenseUtilityMode mode = utility.mode();
        String type = switch (mode) {
            case PROVOKE -> "Provoke";
            case INVINCIBLE -> "Invincible";
            case SUPER_ILLUSION -> "SuperIllusion";
            case SUPER_AVOIDANCE -> "SuperAvoidance";
            case IMMORTALITY -> "Immortality";
            case COVER -> "Cover";
            case IMMORTALITY_DP -> "ImmortalityDp";
            case SUPER_COVER -> "SuperCover";
            case DEBUFF_GUARD -> "DebuffGuard";
            case BREAK_GUARD -> "BreakGuard";
            case DODGE -> "Dodge";
            case BARRIER -> "Barrier";
            case EA_GUARD -> "EAGuard";
            case TAKEN_DAMAGE_LIMIT -> "TakenDamageLimit";
            case FORCE_ONE_DAMAGE_BY_HIT -> "ForceOneDamageByHit";
        };
        EffectExitCond exitCond = part.lifecycle() == null ? EffectExitCond.NONE : part.lifecycle().exitCond();
        int remaining = remainingFromLifecycle(part);
        if (mode == DefenseUtilityMode.FORCE_ONE_DAMAGE_BY_HIT) {
            exitCond = EffectExitCond.ETERNAL;
            remaining = 0;
        } else if (exitCond != EffectExitCond.ETERNAL && exitCond != EffectExitCond.NONE && remaining <= 0) {
            remaining = 1;
        }
        double value = interpolatedPower(part, source);
        if (mode == DefenseUtilityMode.BARRIER) {
            if (value <= 0.0 && part.value() != null && !part.value().isEmpty() && part.value().getFirst() != null) {
                value = part.value().getFirst();
            }
        } else if (value == 0.0) {
            value = 1.0;
        }
        SpecialStatusIr status = resolveStatus(ctx, part, type);
        int id = status == null ? fallbackStatusId(type) : status.id();
        String label = status == null ? LABEL_PREFIX + type : status.label();
        String category = status == null ? type : status.limitCategory();
        for (int target : resolveTargets(ctx, state, source, part)) {
            applyStatus(ctx, state, new DerivedApplication(
                    id, label, value, remaining, source.ownerIndex, target,
                    source.fromPassive, exitCond, category, partElementMask(part)));
        }
    }

    /** 结算 SP 直接增减或转换为状态。 */
    private static void applyModifySp(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            EffectPrimitive.ModifySp primitive) {
        for (int target : resolveTargets(ctx, state, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            String mode = primitive.mode().name();
            switch (mode) {
                case "HEAL", "HEAL_ON_PRE_TURN", "HEAL_BY_TOKEN" -> {
                    double amount = interpolatedPower(part, source);
                    if ("HEAL_BY_TOKEN".equals(mode)) {
                        amount *= Math.max(0, state.token[target]);
                    }
                    // 部位自带的上限值大于全局上限时以部位值为准，用于突破 maxSp 的回复。
                    int maxSp = ctx.config.maxSp();
                    int spCap = (part.value() != null && !part.value().isEmpty()
                            && part.value().getFirst() != null && part.value().getFirst() > maxSp)
                            ? (int) Math.round(part.value().getFirst()) : maxSp;
                    int delta = (int) Math.round(amount);
                    int cur = state.sp[target];
                    // 仅在未达上限且回复量为正时回复：负 SP 不向上夹紧到 0，已超上限的 SP 也不被截断。
                    if (delta > 0 && cur < spCap) {
                        state.sp[target] = Math.min(spCap, cur + delta);
                    }
                }
                case "DAMAGE", "SPECIFY_DAMAGE" -> {
                    double amount = interpolatedPower(part, source);
                    state.sp[target] = clampInt(
                            state.sp[target] - (int) Math.round(amount), 0, ctx.config.maxSp());
                }
                case "SPECIFY", "OVERWRITE" -> {
                    int value = (int) Math.round(interpolatedPower(part, source));
                    state.sp[target] = clampInt(value, 0, ctx.config.maxSp());
                }
                default -> applyStatus(ctx, state, buildApplication(
                        ctx, source, part, target, "Sp" + title(mode), "Sp" + title(mode), false));
            }
        }
    }

    /** 结算 OD 槽直接增减或转换为状态。 */
    private static void applyModifyOverDrive(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            EffectPrimitive.ModifyOverDrive primitive) {
        for (int target : resolveTargets(ctx, state, source, part)) {
            String mode = primitive.mode().name();
            double value = interpolatedPower(part, source);
            if ("POINT_UP".equals(mode) || "POINT_UP_BY_TOKEN".equals(mode)) {
                double delta = value * 100.0;
                if ("POINT_UP_BY_TOKEN".equals(mode) && target >= 0 && target < ctx.partySize()) {
                    delta *= Math.max(0, state.token[target]);
                }
                state.odGauge += delta;
            } else if ("POINT_DOWN".equals(mode)) {
                state.odGauge = Math.max(0.0, state.odGauge - value * 100.0);
            } else {
                applyStatus(ctx, state, buildApplication(
                        ctx, source, part, target,
                        "OverDrive" + title(mode), "OverDrive" + title(mode), true));
            }
        }
    }

    /** 按目标结算一个属性修正状态，并在施加攻击增益/减益时应用并消耗 COUNT 放大器。 */
    private static void applyModifier(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            String type,
            boolean scalePercent) {
        boolean isAttackBuff = !source.fromPassive && type.startsWith("AttackUp");
        boolean isDefenseDebuff = "DefenseDown".equals(type);
        boolean isAnyDebuff = isDefenseDebuff || "Fragile".equals(type) || type.startsWith("ResistDown");
        double passiveAmpBonus = 0.0;
        double maxActiveAmpBonus = 0.0;
        int bestActiveAmpIndex = -1;
        int extraTurns = 0;
        if ((isAttackBuff || isAnyDebuff) && source.ownerIndex >= 0) {
            List<Integer> consumed = new ArrayList<>();
            for (int index = 0; index < state.statuses.size(); index++) {
                DerivedStatus st = state.statuses.get(index);
                if (st.targetIndex != source.ownerIndex || st.ir == null) {
                    continue;
                }
                String stType = st.ir.type();
                boolean matchedBonus = false;
                boolean matchedTurn = false;
                if (isAttackBuff && ("GiveAttackBuffUp".equals(stType) || "GiveAttackBuffUpFront".equals(stType))) {
                    matchedBonus = true;
                } else if (isDefenseDebuff && "GiveDefenseDebuffUp".equals(stType)) {
                    matchedBonus = true;
                } else if (isAnyDebuff && "GiveDebuffUp".equals(stType)) {
                    matchedBonus = true;
                } else if (isAnyDebuff && "GiveDebuffTurnUp".equals(stType)) {
                    extraTurns += Math.max(0, (int) Math.round(st.value));
                    matchedTurn = true;
                }
                if (matchedTurn && st.exitCond == EffectExitCond.COUNT) {
                    consumed.add(index);
                } else if (matchedBonus) {
                    if (st.passive) {
                        passiveAmpBonus += st.value;
                        if (st.exitCond == EffectExitCond.COUNT) {
                            consumed.add(index);
                        }
                    } else if (bestActiveAmpIndex < 0 || st.value > maxActiveAmpBonus) {
                        maxActiveAmpBonus = st.value;
                        bestActiveAmpIndex = index;
                    }
                }
            }
            if (bestActiveAmpIndex >= 0 && state.statuses.get(bestActiveAmpIndex).exitCond == EffectExitCond.COUNT) {
                consumed.add(bestActiveAmpIndex);
            }
            consumed.sort(Integer::compareTo);
            for (int cursor = consumed.size() - 1; cursor >= 0; cursor--) {
                int idx = consumed.get(cursor);
                DerivedStatus st = state.statuses.get(idx);
                st.remaining--;
                if (st.remaining <= 0) {
                    state.statuses.remove(idx);
                }
            }
        }
        double ampBonus = passiveAmpBonus + maxActiveAmpBonus;
        double multiplier = 1.0 + Math.max(0.0, ampBonus);
        for (int target : resolveTargets(ctx, state, source, part)) {
            DerivedApplication app = buildApplication(
                    ctx, source, part, target, type, type, scalePercent);
            if (!source.fromPassive && scalePercent && (isAttackBuff || isAnyDebuff)
                    && part.diffForMax() > 0 && source.ownerIndex >= 0 && source.ownerIndex < ctx.partySize()) {
                DerivedMember caster = ctx.party.get(source.ownerIndex);
                List<Double> power = part.power();
                double minPct = (!power.isEmpty() && power.getFirst() != null ? power.getFirst() : 0.0) * 100.0;
                double maxPct = (power.size() >= 2 && power.get(1) != null && power.get(1) > 0.0
                        ? power.get(1) : (minPct / 100.0)) * 100.0;
                if (maxPct > 0.0) {
                    double computed;
                    if (isAttackBuff) {
                        computed = DamageCalculator.calcBuffPowerDetail(
                                new BuffSkillInput(
                                        type, maxPct, part.diffForMax(), caster.stats.wis, 0.0,
                                        0, source.skillLevel, 1.0, 1, false))
                                .finalPower();
                    } else {
                        double weighted = "Fragile".equals(type)
                                ? (caster.stats.wis + 2.0 * caster.stats.luk) / 3.0
                                : (2.0 * caster.stats.wis + caster.stats.luk) / 3.0;
                        computed = DamageCalculator.calcDebuffPowerDetail(
                                new DebuffSkillInput(
                                        type, maxPct, minPct, part.diffForMax(), weighted, 0.0,
                                        0, source.skillLevel, 1.0, 1),
                                ctx.enemy.paramBorder)
                                .finalPower();
                    }
                    app = new DerivedApplication(
                            app.id, app.label, computed, app.remaining,
                            app.ownerIndex, app.targetIndex, app.passive, app.exitCond, app.limitCategory,
                            app.elementMask);
                }
            }
            if (multiplier != 1.0 || extraTurns != 0) {
                int nextRemaining = app.exitCond == EffectExitCond.ETERNAL
                        ? app.remaining : app.remaining + extraTurns;
                app = new DerivedApplication(
                        app.id, app.label, app.value * multiplier, nextRemaining,
                        app.ownerIndex, app.targetIndex, app.passive, app.exitCond, app.limitCategory,
                        app.elementMask);
            }
            applyStatus(ctx, state, app);
        }
    }

    /** 结算破坏率特殊效果，其余模式转为状态。 */
    private static void applyDestructionRate(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            EffectPrimitive.DestructionRateModifier primitive) {
        String mode = primitive.mode().name();
        if ("DP_BREAK".equals(mode)) {
            if (state.enemyDp > 0.0) {
                state.enemyDp = 0.0;
                state.broken = true;
            }
            return;
        }
        if ("FIXED_HP_DAMAGE_RATE".equals(mode)) {
            double rate = interpolatedPower(part, source);
            state.enemyHp = Math.max(0.0, state.enemyHp * (1.0 - Math.max(0.0, rate)));
            return;
        }
        String type = destructionType(mode);
        for (int target : resolveTargets(ctx, state, source, part)) {
            applyStatus(ctx, state, buildApplication(
                    ctx, source, part, target, type, type, true));
        }
    }

    /** 发放追加回合掩码并写入对应状态槽。 */
    private static void applyAdditionalTurn(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part) {
        for (int target : resolveTargets(ctx, state, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            state.extraTurnMask |= 1 << target;
            SpecialStatusIr status = findStatus(ctx, "AdditionalTurn", List.of("AdditionalTurn"));
            int id = status == null ? 244000020 : status.id();
            String label = status == null ? "SpecialStatus.AdditionalTurn" : status.label();
            String category = status == null ? "AdditionalTurn" : status.limitCategory();
            EffectExitCond exitCond = part.lifecycle() == null
                    ? EffectExitCond.NONE : part.lifecycle().exitCond();
            if (exitCond == EffectExitCond.NONE) {
                exitCond = EffectExitCond.PLAYER_TURN_END;
            }
            applyStatus(ctx, state, new DerivedApplication(
                    id,
                    label,
                    interpolatedPower(part, source),
                    remainingFromLifecycle(part),
                    source.ownerIndex,
                    target,
                    source.fromPassive,
                    exitCond,
                    category,
                    partElementMask(part)));
        }
    }

    /** 结算 Token 的增减与状态化模式。 */
    private static void applyTokenEffect(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            EffectPrimitive.TokenEffect primitive) {
        String mode = primitive.mode().name();
        for (int target : resolveTargets(ctx, state, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            int current = state.token[target];
            if ("SET".equals(mode)) {
                int delta = Math.max(1, (int) Math.round(interpolatedPower(part, source)));
                state.token[target] = clampInt(current + delta, 0, ctx.config.maxToken());
            } else if ("DOWN".equals(mode)) {
                int delta = Math.max(1, (int) Math.round(interpolatedPower(part, source)));
                state.token[target] = Math.max(0, current - delta);
            } else {
                applyStatus(ctx, state, buildApplication(
                        ctx, source, part, target,
                        "Token" + title(mode), "Token" + title(mode), false));
            }
        }
    }

    /** 结算我方 DP 回复或转换为状态。 */
    private static void applyHealDp(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            EffectPrimitive.HealDp primitive) {
        String mode = primitive.mode().name();
        for (int target : resolveTargets(ctx, state, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            DerivedMember member = ctx.party.get(target);
            if ("FLAT".equals(mode) || "REVIVE_FLAT".equals(mode)) {
                // 与运行时保持一致：优先取插值 power，仅在 <=0 时回退 value（编译数据中 value 常为 [0.0, 0.0]）。
                double value = interpolatedPower(part, source);
                if (value <= 0.0 && part.value() != null && !part.value().isEmpty() && part.value().getFirst() != null) {
                    value = part.value().getFirst();
                }
                state.dp[target] = Math.min(member.stats.maxDp, state.dp[target] + value);
                if ("REVIVE_FLAT".equals(mode) && state.hp[target] <= 0.0) {
                    state.hp[target] = 1.0;
                }
            } else if ("RATE".equals(mode) || "REVIVE_RATE".equals(mode)) {
                double value = member.stats.maxDp * interpolatedPower(part, source);
                state.dp[target] = Math.min(member.stats.maxDp, state.dp[target] + value);
                if ("REVIVE_RATE".equals(mode) && state.hp[target] <= 0.0) {
                    state.hp[target] = Math.max(1.0, member.stats.maxHp * 0.1);
                }
            } else if (!"BY_DAMAGE".equals(mode) && !"HYDE_FEELER_HEAL".equals(mode)) {
                applyStatus(ctx, state, buildApplication(
                        ctx, source, part, target,
                        "HealDp" + title(mode), "HealDp" + title(mode), false));
            }
        }
    }

    /** 结算能力参数修正状态。 */
    private static void applyStatParam(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            EffectPrimitive.StatParamModifier primitive) {
        String type = statType(primitive.stat(), primitive.increase(), primitive.percentage());
        for (int target : resolveTargets(ctx, state, source, part)) {
            applyStatus(ctx, state, buildApplication(
                    ctx, source, part, target, type, type, primitive.percentage()));
        }
    }

    /** 按从后向前的顺序驱散主动状态。 */
    private static void applyDispel(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            EffectPrimitive.DispelEffect primitive) {
        boolean buffs;
        boolean debuffs;
        switch (primitive.mode().name()) {
            case "REMOVE_BUFF" -> {
                buffs = true;
                debuffs = false;
            }
            case "REMOVE_DEBUFF" -> {
                buffs = false;
                debuffs = true;
            }
            default -> {
                buffs = true;
                debuffs = true;
            }
        }
        int maxCount = Integer.MAX_VALUE;
        if (!part.strval().isEmpty() && part.strval().getFirst() != null) {
            maxCount = part.strval().getFirst();
        } else if (!part.value().isEmpty() && part.value().getFirst() != null) {
            maxCount = (int) Math.round(part.value().getFirst());
        }
        for (int target : resolveTargets(ctx, state, source, part)) {
            dispel(ctx, state, target, buffs, debuffs, Math.max(0, maxCount));
        }
    }

    /** 结算技能次数修正或转为状态。 */
    private static void applySkillCount(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part,
            EffectPrimitive.SkillCountModifier primitive) {
        String mode = primitive.mode().name();
        for (int target : resolveTargets(ctx, state, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            if ("HEAL_USED_COUNT".equals(mode) || "CONSUME_USED_COUNT".equals(mode)) {
                for (DerivedSkillLoadout loadout : ctx.party.get(target).skills) {
                    if (loadout.uses < 0) {
                        continue;
                    }
                    if ("HEAL_USED_COUNT".equals(mode)) {
                        loadout.uses = Math.min(Math.max(0, loadout.initialUses), loadout.uses + 1);
                    } else {
                        loadout.uses = Math.max(0, loadout.uses - 1);
                    }
                }
            } else {
                applyStatus(ctx, state, buildApplication(
                        ctx, source, part, target,
                        "SkillCount" + title(mode), "SkillCount" + title(mode), false));
            }
        }
    }

    /** 构造一条状态申请，并按需将编译小数转换为百分点。 */
    private static DerivedApplication buildApplication(
            DerivedContext ctx,
            DerivedSource source,
            CompiledSkillPart part,
            int target,
            String type,
            String fallbackType,
            boolean scalePercent) {
        SpecialStatusIr status = resolveStatus(ctx, part, type);
        String label = status == null ? "SpecialStatus." + fallbackType : status.label();
        int id = status == null ? fallbackStatusId(fallbackType) : status.id();
        String category = status == null ? fallbackType : status.limitCategory();
        double value = interpolatedPower(part, source);
        if (scalePercent) {
            value *= 100.0;
        }
        return new DerivedApplication(
                id,
                label,
                value,
                remainingFromLifecycle(part),
                source.ownerIndex,
                target,
                source.fromPassive,
                exitCondFromLifecycle(part),
                category,
                partElementMask(part));
    }

    /** 将状态申请写入状态池，并执行领域、单独发动与两层上限规则。 */
    private static void applyStatus(
            DerivedContext ctx,
            DerivedState state,
            DerivedApplication application) {
        if (application.remaining <= 0 && application.exitCond != EffectExitCond.ETERNAL) {
            return;
        }
        SpecialStatusIr ir = resolveStatus(ctx, application.id, application.label);
        int effectiveId = application.id > 0
                ? application.id : (ir == null ? 0 : ir.id());
        String effectiveLimit = !application.limitCategory.isEmpty()
                ? application.limitCategory : (ir == null ? "" : ir.limitCategory());
        boolean forcedOne = (ir != null && ir.forcedOne())
                || application.label.contains(FORCED_ONE_MARK)
                || application.limitCategory.contains(FORCED_ONE_MARK);
        if (isZone(ir, effectiveLimit)) {
            applyZone(ctx, state, application, effectiveId);
            return;
        }
        if (forcedOne) {
            applyForcedOne(ctx, state, application, effectiveId, effectiveLimit);
            return;
        }
        int elementMask = application.elementMask & ELEMENT_ALL_MASK;
        state.statuses.add(new DerivedStatus(
                effectiveId,
                application.value,
                application.remaining,
                application.ownerIndex,
                application.targetIndex,
                application.passive,
                application.exitCond,
                ir,
                elementMask));
        String effectiveType = ir != null ? ir.type() : application.label;
        boolean barrier = effectiveId == BARRIER_STATUS_ID
                || (ir != null && "Barrier".equals(ir.type()))
                || "Barrier".equals(application.label)
                || (LABEL_PREFIX + "Barrier").equals(application.label);
        if (!barrier
                && (!effectiveLimit.isEmpty() || isW1BucketedCategory(effectiveType, effectiveLimit))
                && !(application.passive
                        && isCriticalDamageUp(effectiveType, effectiveLimit))) {
            enforceLayerLimit(
                    ctx, state, application.targetIndex, effectiveLimit, effectiveId,
                    application.passive, elementMask, application.exitCond);
        }
    }

    /** 领域槽全局唯一，新领域覆盖旧领域，但不可覆盖领域会直接拒绝。 */
    private static void applyZone(
            DerivedContext ctx,
            DerivedState state,
            DerivedApplication application,
            int effectiveId) {
        List<Integer> existing = new ArrayList<>();
        for (int index = 0; index < state.statuses.size(); index++) {
            if (isZone(ctx.findStatus(state.statuses.get(index).id))) {
                existing.add(index);
            }
        }
        for (int index : existing) {
            SpecialStatusIr existingIr = ctx.findStatus(state.statuses.get(index).id);
            if (existingIr != null && isUnoverwritable(existingIr)) {
                return;
            }
        }
        for (int cursor = existing.size() - 1; cursor >= 0; cursor--) {
            state.statuses.remove((int) existing.get(cursor));
        }
        state.statuses.add(new DerivedStatus(
                effectiveId,
                application.value,
                application.remaining,
                application.ownerIndex,
                application.targetIndex,
                application.passive,
                application.exitCond,
                ctx.findStatus(effectiveId),
                application.elementMask & ELEMENT_ALL_MASK));
    }

    /** 单独发动组只保留一层，高值覆盖、同值刷新持续时间。 */
    private static void applyForcedOne(
            DerivedContext ctx,
            DerivedState state,
            DerivedApplication application,
            int effectiveId,
            String limitCategory) {
        int elementMask = application.elementMask & ELEMENT_ALL_MASK;
        while (true) {
            List<Integer> matches = matchingSlots(
                    ctx, state, application.targetIndex, limitCategory, effectiveId,
                    application.passive, elementMask, application.exitCond);
            if (matches.size() <= 1) {
                break;
            }
            int keep = bestSlot(state, matches);
            int victim = -1;
            for (int cursor = matches.size() - 1; cursor >= 0; cursor--) {
                int candidate = matches.get(cursor);
                if (candidate != keep) {
                    victim = candidate;
                    break;
                }
            }
            state.statuses.remove(victim);
        }
        List<Integer> matches = matchingSlots(
                ctx, state, application.targetIndex, limitCategory, effectiveId,
                application.passive, elementMask, application.exitCond);
        if (matches.isEmpty()) {
            state.statuses.add(new DerivedStatus(
                    effectiveId,
                    application.value,
                    application.remaining,
                    application.ownerIndex,
                    application.targetIndex,
                    application.passive,
                    application.exitCond,
                    ctx.findStatus(effectiveId),
                    elementMask));
            return;
        }
        DerivedStatus existing = state.statuses.get(matches.getFirst());
        int comparison = Double.compare(application.value, existing.value);
        if (comparison < 0) {
            return;
        }
        int nextRemaining = application.remaining;
        EffectExitCond nextExit = application.exitCond;
        if (comparison == 0) {
            nextExit = existing.exitCond;
            if (existing.exitCond == EffectExitCond.ETERNAL || application.exitCond == EffectExitCond.ETERNAL) {
                nextExit = EffectExitCond.ETERNAL;
            }
            nextRemaining = Math.max(existing.remaining, application.remaining);
        }
        existing.value = application.value;
        existing.remaining = nextRemaining;
        existing.id = effectiveId;
        existing.ownerIndex = application.ownerIndex;
        existing.exitCond = nextExit;
        existing.ir = ctx.findStatus(effectiveId);
    }

    /** 常规限类最多保留两层；W1 分桶限类只在同元素桶与同一永久/非永久组内淘汰。 */
    private static void enforceLayerLimit(
            DerivedContext ctx,
            DerivedState state,
            int targetIndex,
            String limitCategory,
            int statusId,
            boolean passive,
            int elementMask,
            EffectExitCond exitCond) {
        List<Integer> group = matchingSlots(
                ctx, state, targetIndex, limitCategory, statusId, passive, elementMask, exitCond);
        if (group.size() <= MAX_LAYERS) {
            return;
        }
        List<Integer> ordered = new ArrayList<>(group);
        ordered.sort((left, right) -> {
            if (isBetter(state, left, right)) {
                return -1;
            }
            if (isBetter(state, right, left)) {
                return 1;
            }
            return 0;
        });
        List<Integer> victims = new ArrayList<>(ordered.subList(MAX_LAYERS, ordered.size()));
        victims.sort(Integer::compareTo);
        for (int cursor = victims.size() - 1; cursor >= 0; cursor--) {
            state.statuses.remove((int) victims.get(cursor));
        }
    }

    /** 查找同目标、同主被动、同限类的状态索引；W1 分桶限类额外要求同元素掩码与同永久属性。 */
    private static List<Integer> matchingSlots(
            DerivedContext ctx,
            DerivedState state,
            int targetIndex,
            String limitCategory,
            int statusId,
            boolean passive,
            int elementMask,
            EffectExitCond exitCond) {
        List<Integer> matches = new ArrayList<>();
        SpecialStatusIr incomingIr = ctx.findStatus(statusId);
        String incomingType = incomingIr != null ? incomingIr.type() : "";
        boolean incomingIsBarrier = statusId == BARRIER_STATUS_ID || "Barrier".equals(incomingType);
        for (int index = 0; index < state.statuses.size(); index++) {
            DerivedStatus status = state.statuses.get(index);
            if (status.targetIndex != targetIndex || status.passive != passive) {
                continue;
            }
            SpecialStatusIr existingIr = ctx.findStatus(status.id);
            String existingLimit = existingIr != null ? existingIr.limitCategory() : "";
            String existingType = existingIr != null ? existingIr.type() : "";
            if ("DefenseUp".equals(limitCategory)
                    || status.id == BARRIER_STATUS_ID || statusId == BARRIER_STATUS_ID) {
                boolean existingIsBarrier = status.id == BARRIER_STATUS_ID || "Barrier".equals(existingType);
                if (existingIsBarrier != incomingIsBarrier) {
                    continue;
                }
            }
            boolean baseMatch = limitCategory.isEmpty()
                    ? status.id == statusId
                    : (limitCategory.equals(existingLimit) || status.id == statusId);
            if (!baseMatch) {
                continue;
            }
            if (isW1BucketedCategory(incomingType, limitCategory)) {
                if (!isW1BucketedCategory(existingType, existingLimit)) {
                    continue;
                }
                if ((status.elementMask & ELEMENT_ALL_MASK) != (elementMask & ELEMENT_ALL_MASK)) {
                    continue;
                }
                if ((status.exitCond == EffectExitCond.ETERNAL)
                        != (exitCond == EffectExitCond.ETERNAL)) {
                    continue;
                }
            }
            matches.add(index);
        }
        return matches;
    }

    /** 返回组内优先级最高的状态索引。 */
    private static int bestSlot(DerivedState state, List<Integer> slots) {
        int best = slots.getFirst();
        for (int cursor = 1; cursor < slots.size(); cursor++) {
            int candidate = slots.get(cursor);
            if (isBetter(state, candidate, best)) {
                best = candidate;
            }
        }
        return best;
    }

    /** 比较两个状态槽的保留优先级。 */
    private static boolean isBetter(DerivedState state, int left, int right) {
        DerivedStatus leftStatus = state.statuses.get(left);
        DerivedStatus rightStatus = state.statuses.get(right);
        int result = Double.compare(leftStatus.value, rightStatus.value);
        if (result != 0) {
            return result > 0;
        }
        boolean leftEternal = leftStatus.exitCond == EffectExitCond.ETERNAL;
        boolean rightEternal = rightStatus.exitCond == EffectExitCond.ETERNAL;
        if (leftEternal != rightEternal) {
            return leftEternal;
        }
        result = Integer.compare(leftStatus.remaining, rightStatus.remaining);
        if (result != 0) {
            return result > 0;
        }
        return left > right;
    }

    /** 对指定目标执行驱散。 */
    private static void dispel(
            DerivedContext ctx,
            DerivedState state,
            int targetIndex,
            boolean buffs,
            boolean debuffs,
            int maxCount) {
        if (maxCount == 0 || (!buffs && !debuffs)) {
            return;
        }
        int removed = 0;
        for (int index = state.statuses.size() - 1; index >= 0 && removed < maxCount; index--) {
            DerivedStatus status = state.statuses.get(index);
            if (status.targetIndex != targetIndex || status.passive) {
                continue;
            }
            SpecialStatusIr ir = ctx.findStatus(status.id);
            if (ir == null) {
                continue;
            }
            boolean isBuff = ir.removeBuff()
                    || BUFF_CATEGORY.equalsIgnoreCase(ir.category())
                    || BUFF_CATEGORY.equalsIgnoreCase(ir.positiveType());
            boolean isDebuff = ir.removeDebuff()
                    || DEBUFF_CATEGORY.equalsIgnoreCase(ir.category())
                    || DEBUFF_CATEGORY.equalsIgnoreCase(ir.positiveType());
            if ((buffs && isBuff) || (debuffs && isDebuff)) {
                state.statuses.remove(index);
                removed++;
            }
        }
    }

    /** 消耗子回合行动状态上的计数类状态。 */
    private static void onAttackSkillUsed(
            DerivedState state,
            int attackerIndex,
            int targetIndex,
            int attackElementMask) {
        int enemyTargetIndex = normalizeEnemyTargetIndex(targetIndex);
        for (int index = state.statuses.size() - 1; index >= 0; index--) {
            DerivedStatus status = state.statuses.get(index);
            if (status.exitCond != EffectExitCond.COUNT) {
                continue;
            }
            if (status.targetIndex != attackerIndex && status.targetIndex != enemyTargetIndex) {
                continue;
            }
            if (!elementMatchesAttack(status.elementMask, attackElementMask)) {
                continue;
            }
            if (status.id == TAKEN_DAMAGE_LIMIT_STATUS_ID
                    || (status.ir != null && "TakenDamageLimit".equals(status.ir.type()))) {
                continue;
            }
            decay(state, index);
        }
    }

    /** 结算我方回合结束时的全量或追加回合掩码状态衰减。 */
    private static void onPlayerTurnEnd(
            DerivedContext ctx,
            DerivedState state,
            DerivedTurnKind turnKind,
            int actorMask) {
        for (int index = state.statuses.size() - 1; index >= 0; index--) {
            DerivedStatus status = state.statuses.get(index);
            if (status.exitCond != EffectExitCond.PLAYER_TURN_END) {
                continue;
            }
            if (turnKind == DerivedTurnKind.EXTRA) {
                int target = status.targetIndex;
                if (target < 0 || target >= 32 || (actorMask & (1 << target)) == 0) {
                    continue;
                }
                if (isZone(ctx.findStatus(status.id))) {
                    continue;
                }
            }
            decay(state, index);
        }
    }

    /** 结算敌方回合结束时的指定退出条件状态衰减。 */
    private static void onEnemyTurnEnd(DerivedState state) {
        for (int index = state.statuses.size() - 1; index >= 0; index--) {
            if (state.statuses.get(index).exitCond == EffectExitCond.ENEMY_TURN_END) {
                decay(state, index);
            }
        }
    }

    /** 递减状态持续时间，归零时移除。 */
    private static void decay(DerivedState state, int index) {
        DerivedStatus status = state.statuses.get(index);
        int next = status.remaining - 1;
        if (next <= 0) {
            state.statuses.remove(index);
        } else {
            status.remaining = next;
        }
    }

    /** 解析技能覆盖条件后的实际消耗。 */
    private static int effectiveCost(
            DerivedContext ctx,
            DerivedState state,
            int memberIndex,
            CompiledSkill skill) {
        CostModifierIr modifier = skill.costModifier();
        if (modifier != null && !modifier.overwriteCond().isBlank()) {
            try {
                if (DSL_EVALUATOR.evaluate(
                        modifier.overwriteCond(), toDslState(ctx, state, memberIndex))) {
                    return Math.max(0, modifier.overwriteCost());
                }
            } catch (RuntimeException ignored) {
                return Math.max(0, skill.spCost());
            }
        }
        return Math.max(0, skill.spCost());
    }

    /** 扣除技能资源消耗；上级技能允许扣除后 SP 为负数。 */
    private static void consumeResource(
            DerivedState state,
            int memberIndex,
            ConsumeType type,
            int cost,
            boolean advSkill) {
        if (type == ConsumeType.SP) {
            state.sp[memberIndex] = advSkill
                    ? state.sp[memberIndex] - cost
                    : Math.max(0, state.sp[memberIndex] - cost);
        } else if (type == ConsumeType.TOKEN) {
            state.token[memberIndex] = Math.max(0, state.token[memberIndex] - cost);
        } else if (type == ConsumeType.EP) {
            state.ep[memberIndex] = Math.max(0, state.ep[memberIndex] - cost);
        }
    }

    /** 判断成员是否位于前排站位。 */
    private static boolean isFront(DerivedContext ctx, DerivedState state, int memberIndex) {
        int limit = Math.min(FRONT_SLOTS, ctx.partySize());
        for (int position = 0; position < limit; position++) {
            if (state.order[position] == memberIndex) {
                return true;
            }
        }
        return false;
    }

    /** 判断成员是否拥有支付技能消耗所需的资源；上级技能只需当前 SP 非负即可透支。 */
    private static boolean hasEnoughResource(
            DerivedState state,
            int memberIndex,
            ConsumeType type,
            int cost,
            boolean advSkill) {
        if (type == ConsumeType.SP) {
            return advSkill ? state.sp[memberIndex] >= 0 : state.sp[memberIndex] >= cost;
        }
        if (type == ConsumeType.TOKEN) {
            return state.token[memberIndex] >= cost;
        }
        return state.ep[memberIndex] >= cost;
    }

    /** 判断前置效果是否令本次技能无视属性盾。 */
    private static boolean isIgnoreElementShield(
            DerivedContext ctx,
            DerivedState state,
            int memberIndex,
            CompiledSkillPart part) {
        if (!(part.primitive() instanceof EffectPrimitive.EnemyShieldAndSummon gimmick)
                || !"IGNORE_ESHIELD_ELEMENT".equals(gimmick.mode().name())) {
            return false;
        }
        if (part.cond().isBlank()) {
            return true;
        }
        try {
            return DSL_EVALUATOR.evaluate(part.cond(), toDslState(ctx, state, memberIndex));
        } catch (RuntimeException exception) {
            return false;
        }
    }

    /** 返回技能攻击使用的全部元素，缺省回退成员元素。 */
    private static List<String> attackElements(
            DerivedMember member,
            List<CompiledSkillPart> attackParts) {
        List<String> result = new ArrayList<>();
        for (CompiledSkillPart part : attackParts) {
            if (part.elements() != null) {
                result.addAll(part.elements());
            }
        }
        return result.isEmpty() ? nonEmpty(member.element) : result;
    }

    /** 返回技能攻击使用的武器类型。 */
    private static String weaponType(DerivedMember member, CompiledSkill skill) {
        for (CompiledSkillPart part : skill.attackParts()) {
            if (part.weaponType() != null && !part.weaponType().isBlank()) {
                return part.weaponType();
            }
        }
        return member.weaponType;
    }

    /** 返回技能每次本体命中的伤害占比。 */
    private static double[] attackPowerRatios(CompiledSkill skill) {
        if (!skill.skillHits().isEmpty()) {
            double[] result = new double[skill.skillHits().size()];
            for (int index = 0; index < result.length; index++) {
                result[index] = skill.skillHits().get(index).powerRatio();
            }
            return result;
        }
        int hitCount = Math.max(1, skill.hitCount());
        double[] result = new double[hitCount];
        for (int index = 0; index < result.length; index++) {
            result[index] = 1.0 / hitCount;
        }
        return result;
    }

    /** 返回攻击部位的最大威力，缺失时使用 SP 模型。 */
    private static double attackMaxPower(
            CompiledSkillPart part,
            int effectiveCost,
            boolean group) {
        if (part.power().size() >= 2 && part.power().get(1) != null && part.power().get(1) > 0.0) {
            return part.power().get(1);
        }
        if (!part.power().isEmpty() && part.power().getFirst() != null) {
            return part.power().getFirst();
        }
        return DamageCalculator.spModelMaxPower(effectiveCost, group);
    }

    /** 计算六维属性加权值。 */
    private static double weightedStat(DerivedStats stats, StatWeights weights) {
        if (weights == null) {
            return (stats.str + stats.dex) / 2.0;
        }
        int total = weights.str() + weights.wis() + weights.dex()
                + weights.spr() + weights.luk() + weights.con();
        if (total <= 0) {
            return (stats.str + stats.dex) / 2.0;
        }
        return (stats.str * weights.str()
                + stats.dex * weights.dex()
                + stats.wis * weights.wis()
                + stats.mnd * weights.spr()
                + stats.luk * weights.luk()
                + stats.con * weights.con()) / (double) total;
    }

    /** 返回当前激活 OD 档位的伤害倍率。 */
    private static double odMultiplier(DerivedContext ctx, DerivedState state) {
        if (state.activeOdLevel <= 0) {
            return 1.0;
        }
        List<Double> multipliers = ctx.mode == BattleMode.EX
                ? ctx.config.exOdDamageMultipliers()
                : ctx.config.normalOdDamageMultipliers();
        if (multipliers.isEmpty()) {
            return 1.0;
        }
        int index = Math.min(
                multipliers.size() - 1, Math.max(0, state.activeOdLevel - 1));
        return multipliers.get(index);
    }

    /** 构造当前战斗的衰减参数。 */
    private static AttenuationConfig attenuationConfig(DerivedContext ctx) {
        return new AttenuationConfig(
                ctx.config.normalAttenuationThreshold(),
                ctx.config.normalAttenuationCap(),
                ctx.config.normalAttenuationDecay(),
                ctx.config.exAttenuationThreshold(),
                ctx.config.exAttenuationA(),
                ctx.config.exAttenuationB());
    }

    /** 返回按模式选择的伤害衰减函数。 */
    private static DoubleUnaryOperator attenuationFunction(DerivedContext ctx) {
        AttenuationConfig config = attenuationConfig(ctx);
        if (ctx.mode == BattleMode.EX) {
            return damage -> DamageAttenuation.applyEx(damage, 1.0, config);
        }
        return damage -> DamageAttenuation.applyNormal(damage, 1.0, config);
    }

    /** 解析效果目标集合并按部位 targetCondition 过滤。 */
    private static List<Integer> resolveTargets(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part) {
        List<Integer> candidates = resolveTargetCandidates(ctx, state, source, part);
        String targetCondition = part.targetCondition();
        if (targetCondition == null || targetCondition.isBlank()) {
            return candidates;
        }
        List<Integer> filtered = new ArrayList<>(candidates.size());
        for (int target : candidates) {
            if (DSL_EVALUATOR.evaluate(targetCondition, toDslState(ctx, state, target))) {
                filtered.add(target);
            }
        }
        return filtered;
    }

    /** 解析效果候选目标集合，顺序与 V1 实现一致。 */
    private static List<Integer> resolveTargetCandidates(
            DerivedContext ctx,
            DerivedState state,
            DerivedSource source,
            CompiledSkillPart part) {
        TargetType targetType = part.targetType();
        if (targetType == TargetType.SELF) {
            return List.of(source.ownerIndex >= 0 && source.ownerIndex < ctx.partySize()
                    ? source.ownerIndex : ENEMY_TARGET_INDEX);
        }
        if (targetType == TargetType.ALLY_SINGLE || targetType == TargetType.ALLY_SINGLE_WITHOUT_SELF) {
            if (source.targetIndex >= 0 && source.targetIndex < ctx.partySize()) {
                return List.of(source.targetIndex);
            }
            return List.of(source.ownerIndex);
        }
        if (targetType == TargetType.ALLY_FRONT || targetType == TargetType.ALLY_FRONT_WITHOUT_SELF) {
            return frontMembers(
                    ctx, state, targetType == TargetType.ALLY_FRONT_WITHOUT_SELF ? source.ownerIndex : -1);
        }
        if (targetType == TargetType.ALLY_SUB) {
            return subMembers(ctx, state);
        }
        if (targetType == TargetType.ALLY_ALL
                || targetType == TargetType.ALLY_ALL_WITHOUT_SELF
                || targetType == TargetType.BOTH_FRONT_AND_SUB
                || targetType == TargetType.FIELD) {
            return allMembers(ctx, targetType == TargetType.ALLY_ALL_WITHOUT_SELF ? source.ownerIndex : -1);
        }
        if (targetType == TargetType.MINIMUM_DP || targetType == TargetType.MAXIMUM_DP) {
            return List.of(extremeDpMember(ctx, state, targetType == TargetType.MINIMUM_DP));
        }
        if (targetType == TargetType.SINGLE
                || targetType == TargetType.ALL
                || targetType == TargetType.NONE) {
            if (isDebuff(part) || source.ownerIndex == ENEMY_TARGET_INDEX) {
                return List.of(ENEMY_TARGET_INDEX);
            }
            if (targetType == TargetType.ALL) {
                return List.of();
            }
            if (targetType == TargetType.SINGLE) {
                if (source.targetIndex >= 0 && source.targetIndex < ctx.partySize()) {
                    return List.of(source.targetIndex);
                }
                if (source.ownerIndex >= 0 && source.ownerIndex < ctx.partySize()) {
                    return List.of(source.ownerIndex);
                }
            }
            return List.of();
        }
        return List.of(ENEMY_TARGET_INDEX);
    }

    /** 判断效果是否为敌方减益。 */
    private static boolean isDebuff(CompiledSkillPart part) {
        EffectPrimitive primitive = part.primitive();
        if (primitive instanceof EffectPrimitive.AttackModifier modifier) {
            return modifier.mode().name().contains("DOWN");
        }
        if (primitive instanceof EffectPrimitive.DefenseModifier modifier) {
            return modifier.mode().name().contains("DOWN");
        }
        if (primitive instanceof EffectPrimitive.WeaknessAndResistModifier modifier) {
            String mode = modifier.mode().name();
            return "FRAGILE".equals(mode) || mode.startsWith("RESIST_DOWN");
        }
        if (primitive instanceof EffectPrimitive.DestructionRateModifier modifier) {
            String mode = modifier.mode().name();
            return mode.startsWith("RESIST_")
                    || mode.startsWith("SUPER_BREAK")
                    || "DP_BREAK".equals(mode)
                    || "FIXED_HP_DAMAGE_RATE".equals(mode);
        }
        return primitive instanceof EffectPrimitive.StatusAilment;
    }

    /** 返回前排成员，按站位顺序排列。 */
    private static List<Integer> frontMembers(
            DerivedContext ctx,
            DerivedState state,
            int exclude) {
        int limit = Math.min(FRONT_SLOTS, ctx.partySize());
        List<Integer> result = new ArrayList<>(limit);
        for (int position = 0; position < limit; position++) {
            int member = state.order[position];
            if (member >= 0 && member < ctx.partySize() && member != exclude) {
                result.add(member);
            }
        }
        return result;
    }

    /** 返回后排成员，按站位顺序排列。 */
    private static List<Integer> subMembers(DerivedContext ctx, DerivedState state) {
        int limit = Math.min(PARTY_SLOTS, ctx.partySize());
        List<Integer> result = new ArrayList<>();
        for (int position = FRONT_SLOTS; position < limit; position++) {
            int member = state.order[position];
            if (member >= 0 && member < ctx.partySize()) {
                result.add(member);
            }
        }
        return result;
    }

    /** 返回我方全部成员，按成员索引排列。 */
    private static List<Integer> allMembers(DerivedContext ctx, int exclude) {
        List<Integer> result = new ArrayList<>();
        for (int member = 0; member < ctx.partySize(); member++) {
            if (member != exclude) {
                result.add(member);
            }
        }
        return result;
    }

    /** 返回当前 DP 最低或最高的成员。 */
    private static int extremeDpMember(
            DerivedContext ctx,
            DerivedState state,
            boolean minimum) {
        int best = 0;
        double bestValue = state.dp[0];
        for (int member = 1; member < ctx.partySize(); member++) {
            double value = state.dp[member];
            if ((minimum && value < bestValue) || (!minimum && value > bestValue)) {
                best = member;
                bestValue = value;
            }
        }
        return best;
    }

    /** 按等级在首尾威力之间线性插值，并处理边界参考参数。 */
    private static double interpolatedPower(CompiledSkillPart part, DerivedSource source) {
        List<Double> power = part.power();
        if (power.isEmpty()) {
            if (!part.value().isEmpty() && part.value().getFirst() != null) {
                return part.value().getFirst();
            }
            return 0.0;
        }
        if (part.primitive() instanceof EffectPrimitive.DefenseModifier defense
                && "BORDER_REF_PARAM_DOWN".equals(defense.mode().name())
                && allZeroPower(power)) {
            return part.dv();
        }
        double first = power.getFirst() == null ? 0.0 : power.getFirst();
        if (power.size() >= 2 && power.get(1) != null && power.get(1) > 0.0) {
            double ratio = Math.min(1.0, (Math.max(1, source.skillLevel) - 1) / 9.0);
            return first + (power.get(1) - first) * ratio;
        }
        return first;
    }

    /** 判断威力列表是否全部为零。 */
    private static boolean allZeroPower(List<Double> power) {
        for (Double value : power) {
            if (value != null && value != 0.0) {
                return false;
            }
        }
        return true;
    }

    /** 返回效果退出条件。 */
    private static EffectExitCond exitCondFromLifecycle(CompiledSkillPart part) {
        return part.lifecycle() == null ? EffectExitCond.NONE : part.lifecycle().exitCond();
    }

    /** 返回效果初始持续时间。 */
    private static int remainingFromLifecycle(CompiledSkillPart part) {
        if (part.lifecycle() == null) {
            return 1;
        }
        EffectExitCond exit = part.lifecycle().exitCond();
        if (exit == EffectExitCond.ETERNAL || exit == EffectExitCond.NONE) {
            return 0;
        }
        if (part.lifecycle().exitVal() != null && !part.lifecycle().exitVal().isEmpty()) {
            return Math.max(1, part.lifecycle().exitVal().getFirst());
        }
        return 1;
    }

    /** 解析状态元数据，顺序为 ID、标签、类型、去前缀类型。 */
    private static SpecialStatusIr resolveStatus(
            DerivedContext ctx,
            int statusId,
            String statusLabel) {
        if (statusId > 0) {
            SpecialStatusIr byId = ctx.findStatus(statusId);
            if (byId != null) {
                return byId;
            }
        }
        if (statusLabel == null || statusLabel.isEmpty()) {
            return null;
        }
        SpecialStatusIr byLabel = ctx.findStatusByLabel(statusLabel);
        if (byLabel != null) {
            return byLabel;
        }
        SpecialStatusIr byType = ctx.findStatusByType(statusLabel);
        if (byType != null) {
            return byType;
        }
        if (statusLabel.startsWith(LABEL_PREFIX)) {
            return ctx.findStatusByType(statusLabel.substring(LABEL_PREFIX.length()));
        }
        return null;
    }

    /** 按标签、类型或去前缀类型查找状态元数据。 */
    private static SpecialStatusIr resolveStatus(
            DerivedContext ctx,
            CompiledSkillPart part,
            String type) {
        for (String label : part.specialStatusLabels()) {
            SpecialStatusIr byLabel = ctx.findStatusByLabel(label);
            if (byLabel != null) {
                return byLabel;
            }
            SpecialStatusIr byType = ctx.findStatusByType(label);
            if (byType != null) {
                return byType;
            }
        }
        SpecialStatusIr byLabel = ctx.findStatusByLabel("SpecialStatus." + type);
        if (byLabel != null) {
            return byLabel;
        }
        return ctx.findStatusByType(type);
    }

    /** 查找追加回合等固定用途状态。 */
    private static SpecialStatusIr findStatus(
            DerivedContext ctx,
            String type,
            List<String> labels) {
        for (String label : labels) {
            SpecialStatusIr byLabel = ctx.findStatusByLabel(label);
            if (byLabel != null) {
                return byLabel;
            }
            SpecialStatusIr byType = ctx.findStatusByType(label);
            if (byType != null) {
                return byType;
            }
        }
        SpecialStatusIr byLabel = ctx.findStatusByLabel("SpecialStatus." + type);
        return byLabel != null ? byLabel : ctx.findStatusByType(type);
    }

    /** 返回无法解析目录时的稳定回退状态 ID。 */
    private static int fallbackStatusId(String type) {
        return Math.abs(type.hashCode()) % 100_000 + 900_000;
    }

    /** 判断类型或限类是否属于攻击增益。 */
    private static boolean isAttackUp(String type, String limitCategory) {
        return ATTACK_UP_LIMIT.equals(limitCategory) || ATTACK_UP_TYPES.contains(type);
    }

    /** W1 独立双层分桶限类：加攻、暴击率、爆伤、减防、属性减抗与脆弱。 */
    private static boolean isW1BucketedCategory(String type, String limitCategory) {
        String safeType = type == null ? "" : type;
        String safeLimit = limitCategory == null ? "" : limitCategory;
        return isAttackUp(safeType, safeLimit)
                || CRITICAL_RATE_UP.equals(safeType)
                || CRITICAL_RATE_UP.equals(safeLimit)
                || isCriticalDamageUp(safeType, safeLimit)
                || DEFENSE_DOWN.equals(safeType)
                || DEFENSE_DOWN.equals(safeLimit)
                || RESIST_DOWN.equals(safeType)
                || RESIST_DOWN.equals(safeLimit)
                || FRAGILE.equals(safeType)
                || FRAGILE.equals(safeLimit);
    }

    /** 从部位显式属性列表推导属性位掩码（与运行时一致，不从 iconElement 文本猜测属性）。 */
    private static int partElementMask(CompiledSkillPart part) {
        return elementMaskFromNames(part.elements());
    }

    /** 将单个元素名称转换为属性位掩码，忽略大小写；未知名称、None 与武器类型返回 0。 */
    private static int elementMaskFromName(String element) {
        if (element == null) {
            return ELEMENT_NONE;
        }
        return switch (element.trim().toLowerCase(Locale.ROOT)) {
            case "fire" -> ELEMENT_FIRE;
            case "ice" -> ELEMENT_ICE;
            case "thunder" -> ELEMENT_THUNDER;
            case "light" -> ELEMENT_LIGHT;
            case "dark" -> ELEMENT_DARK;
            case "void" -> ELEMENT_VOID;
            default -> ELEMENT_NONE;
        };
    }

    /** 将元素名称列表按位或合并为属性掩码。 */
    private static int elementMaskFromNames(List<String> elements) {
        if (elements == null || elements.isEmpty()) {
            return ELEMENT_NONE;
        }
        int mask = ELEMENT_NONE;
        for (String element : elements) {
            mask |= elementMaskFromName(element);
        }
        return mask;
    }

    /** 无属性状态匹配所有攻击；虚属性与常规五元素双向桥接；其余按位与判断交集。 */
    private static boolean elementMatchesAttack(int statusElementMask, int attackElementMask) {
        int statusMask = statusElementMask & ELEMENT_ALL_MASK;
        int attackMask = attackElementMask & ELEMENT_ALL_MASK;
        if (statusMask == ELEMENT_NONE) {
            return true;
        }
        if ((attackMask & ELEMENT_VOID) != 0 && (statusMask & ELEMENT_FIVE_MASK) != 0) {
            return true;
        }
        if ((statusMask & ELEMENT_VOID) != 0 && (attackMask & ELEMENT_FIVE_MASK) != 0) {
            return true;
        }
        return (statusMask & attackMask) != 0;
    }

    /** 判断攻击增益是否作用于本次普通或主动攻击。 */
    private static boolean attackUpEffective(String type, boolean normalAttack) {
        if (ATTACK_UP_ONLY_NORMAL.equals(type)) {
            return normalAttack;
        }
        if (ATTACK_UP_INCLUDE_NORMAL.equals(type)) {
            return true;
        }
        return !normalAttack;
    }

    /** 判断 OD 增益是否作用于本次普通或主动攻击。 */
    private static boolean odRiseEffective(String type, boolean normalAttack) {
        return OD_RISE_INCLUDE_NORMAL.equals(type) || !normalAttack;
    }

    /** 判断类型或限类是否属于暴击伤害增益。 */
    private static boolean isCriticalDamageUp(String type, String limitCategory) {
        return CRITICAL_DAMAGE_UP.equals(type) || CRITICAL_DAMAGE_UP.equals(limitCategory);
    }

    /** 判断目录状态是否属于领域槽。 */
    private static boolean isZone(SpecialStatusIr ir) {
        if (ir == null) {
            return false;
        }
        return isZone(ir, ir.limitCategory());
    }

    /** 判断状态元数据与限类是否属于领域槽。 */
    private static boolean isZone(SpecialStatusIr ir, String limitCategory) {
        if (ir != null && ir.category().isEmpty()) {
            String type = ir.type();
            if ("Zone".equals(type) || type.endsWith("Zone") || type.endsWith("Territory")) {
                return true;
            }
        }
        return "Zone".equals(limitCategory) || "Territory".equals(limitCategory);
    }

    /** 判断领域是否带不可覆盖标记。 */
    private static boolean isUnoverwritable(SpecialStatusIr ir) {
        return ir.type().contains("Unoverwritable")
                || ir.type().contains("Immutable")
                || ir.label().contains("Unoverwritable")
                || ir.label().contains("Immutable");
    }

    /** 返回状态用于伤害行的显示名称。 */
    private static String displayName(SpecialStatusIr ir, int statusId) {
        if (!ir.label().isEmpty()) {
            return ir.label();
        }
        if (!ir.type().isEmpty()) {
            return ir.type();
        }
        return "status-" + statusId;
    }

    /** 构造攻击增益行。 */
    private static BuffSkillInput buffRow(String name, double value) {
        return new BuffSkillInput(name, value, 0.0, 0.0, 0.0, 0, 1, 1.0, 1, false);
    }

    /** 构造减防或脆弱行。 */
    private static DebuffSkillInput debuffRow(String name, double value) {
        return new DebuffSkillInput(name, value, value, 0.0, 0.0, 0.0, 0, 1, 1.0, 1);
    }

    /** 将战斗状态转换为 hbr-dsl 所需快照。 */
    private static BattleDslState toDslState(
            DerivedContext ctx,
            DerivedState state,
            int subjectMemberIndex) {
        List<BattleUnitView> units = new ArrayList<>(ctx.partySize() + 1);
        BattleUnitView subject = null;
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            DerivedMember member = ctx.party.get(memberIndex);
            boolean front = false;
            for (int position = 0; position < FRONT_SLOTS; position++) {
                if (state.order[position] == memberIndex) {
                    front = true;
                    break;
                }
            }
            Set<String> elements = new LinkedHashSet<>();
            if ("Void".equalsIgnoreCase(member.element)) {
                // Void 属性视为同时具备全部元素属性，与 DslStateAdapter 保持一致。
                elements.add("Void");
                elements.add("Fire");
                elements.add("Ice");
                elements.add("Thunder");
                elements.add("Light");
                elements.add("Dark");
            } else if (!member.element.isEmpty()) {
                elements.add(member.element);
            }
            if (!member.weaponType.isEmpty()) {
                elements.add(member.weaponType);
            }
            Set<String> skills = new LinkedHashSet<>();
            Map<String, Integer> playedSkillCounts = new LinkedHashMap<>();
            for (DerivedSkillLoadout loadout : member.skills) {
                if (!loadout.skill.label().isEmpty()) {
                    skills.add(loadout.skill.label());
                    if (loadout.castCount > 0) {
                        playedSkillCounts.put(loadout.skill.label(), loadout.castCount);
                    }
                }
                String idKey = String.valueOf(loadout.skill.id());
                skills.add(idKey);
                if (loadout.castCount > 0) {
                    playedSkillCounts.put(idKey, loadout.castCount);
                }
            }
            BattleUnitView view = BattleUnitView.builder()
                    .player(true)
                    .characterId(member.characterLabel)
                    .role(member.role)
                    .front(front)
                    .dead(state.hp[memberIndex] <= 0.0)
                    .dpRate(ratio(state.dp[memberIndex], member.stats.maxDp))
                    .hpIndex(ratio(state.hp[memberIndex], member.stats.maxHp))
                    .sp(state.sp[memberIndex])
                    .ep(state.ep[memberIndex])
                    .token(state.token[memberIndex])
                    .natureElements(elements)
                    .skills(skills)
                    .playedSkillCounts(playedSkillCounts)
                    .specialStatusCounts(statusCounts(ctx, state, memberIndex))
                    .build();
            units.add(view);
            if (memberIndex == subjectMemberIndex) {
                subject = view;
            }
        }
        Set<String> weakElements = new LinkedHashSet<>();
        for (Map.Entry<String, Double> entry : ctx.enemy.resistances.elementWeaknessBonus().entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0.0) {
                // elementWeaknessBonus 的键可能是小写（如 dark），归一化为 TitleCase 以匹配 IsWeakElement(Dark)。
                String weakElement = normalizeWeakElementName(entry.getKey());
                if (!weakElement.isEmpty()) {
                    weakElements.add(weakElement);
                }
            }
        }
        boolean defeated = isEnemyDefeated(ctx, state);
        BattleUnitView enemyUnit = BattleUnitView.builder()
                .player(false)
                .characterId(ctx.enemy.label)
                .dead(defeated)
                .broken(state.broken)
                .damageRate(state.breakRate)
                .dpRate(ratio(state.enemyDp, ctx.enemy.initialDp()))
                .weakElements(weakElements)
                .specialStatusCounts(statusCounts(ctx, state, ENEMY_TARGET_INDEX))
                .build();
        units.add(enemyUnit);
        if (subject == null) {
            subject = enemyUnit;
        }
        return BattleDslState.builder()
                .subject(subject)
                .allUnits(units)
                .turn(state.turn)
                .overDriveGauge(state.odGauge)
                .overDrive(state.activeOdLevel > 0)
                .enemyCount(defeated ? 0 : 1)
                .zone(BattleDslState.NO_ZONE)
                .build();
    }

    /** 按类型 ID 聚合指定目标的状态数量。 */
    private static Map<Integer, Integer> statusCounts(
            DerivedContext ctx,
            DerivedState state,
            int targetIndex) {
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (DerivedStatus status : state.statuses) {
            if (status.targetIndex != targetIndex) {
                continue;
            }
            SpecialStatusIr ir = ctx.findStatus(status.id);
            int typeId = ir == null ? status.id : ir.typeId();
            counts.merge(typeId, 1, Integer::sum);
        }
        return counts;
    }

    /** 返回安全比值。 */
    private static double ratio(double value, double maximum) {
        return maximum <= 0.0 ? 0.0 : value / maximum;
    }

    /** 将非空字符串包装为单元素列表。 */
    private static List<String> nonEmpty(String element) {
        return element == null || element.isBlank() ? List.of() : List.of(element);
    }

    /** 规范化属性名称。 */
    private static String normalizedElement(String value) {
        return value == null ? "" : value.trim().toLowerCase();
    }

    /** 将弱点属性键归一化为 DSL 弱点集合使用的 TitleCase 名称。 */
    private static String normalizeWeakElementName(String element) {
        if (element == null || element.isBlank()) {
            return "";
        }
        String trimmed = element.trim();
        return switch (trimmed.toLowerCase(Locale.ROOT)) {
            case "fire" -> "Fire";
            case "ice" -> "Ice";
            case "thunder" -> "Thunder";
            case "light" -> "Light";
            case "dark" -> "Dark";
            case "void" -> "Void";
            case "slash" -> "Slash";
            case "pierce" -> "Pierce";
            case "crush" -> "Crush";
            case "stab" -> "Stab";
            default -> trimmed;
        };
    }

    /** 返回元素列表的首个规范化值。 */
    private static String firstElement(List<String> elements) {
        return elements.isEmpty() ? "" : normalizedElement(elements.getFirst());
    }

    /** 将数值限制到闭区间。 */
    private static int clampInt(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    /** 返回效果方向后缀。 */
    private static String direction(String mode) {
        return mode.contains("DOWN") ? "Down" : "Up";
    }

    /** 将攻击模式映射为状态类型。 */
    private static String attackType(EffectPrimitive.AttackModifier modifier) {
        return switch (modifier.mode()) {
            case ATTACK_UP_INCLUDE_NORMAL -> "AttackUpIncludeNormal";
            case ATTACK_UP_ONLY_NORMAL -> "AttackUpOnlyNormal";
            default -> "Attack" + direction(modifier.mode().name());
        };
    }

    /** 将暴击模式映射为状态类型。 */
    private static String criticalType(String mode) {
        return switch (mode) {
            case "RATE_UP" -> "CriticalRateUp";
            case "RATE_DOWN" -> "CriticalRateDown";
            case "DAMAGE_UP" -> "CriticalDamageUp";
            case "DAMAGE_DOWN" -> "CriticalDamageDown";
            default -> "CriticalRateUp";
        };
    }

    /** 将领域模式映射为状态类型。 */
    private static String zoneType(String mode) {
        return switch (mode) {
            case "SAND_STORM_ZONE" -> "SandStormZone";
            case "RICE_FIELD_ZONE" -> "RiceFieldZone";
            case "REVIVE_TERRITORY" -> "ReviveTerritory";
            case "SUMMERS_END_TERRITORY" -> "SummersEndTerritory";
            default -> "Zone";
        };
    }

    /** 将弱点模式映射为状态类型。 */
    private static String resistType(String mode) {
        return switch (mode) {
            case "FRAGILE" -> "Fragile";
            case "RESIST_UP" -> "ResistUp";
            case "RESIST_DOWN" -> "ResistDown";
            case "RESIST_DOWN_OVERWRITE" -> "ResistDownOverwrite";
            case "RESIST_DOWN_GIMMICK" -> "ResistDownGimmick";
            default -> title(mode);
        };
    }

    /** 将破坏率模式映射为状态类型。 */
    private static String destructionType(String mode) {
        return switch (mode) {
            case "RATE_UP", "RATE_UP_BY_HIT", "RATE_UP_PER_TOKEN" -> "DamageRateUp";
            case "RESIST_UP" -> "DamageRateResistUp";
            case "RESIST_DOWN" -> "DamageRateResistDown";
            case "SUPER_BREAK" -> "SuperBreak";
            case "SUPER_BREAK_DOWN" -> "SuperBreakDown";
            case "LIMIT_UP" -> "DamageRateLimitUp";
            default -> title(mode);
        };
    }

    /** 将能力参数模式映射为状态类型。 */
    private static String statType(
            com.hbr.planner.model.ir.StatTarget stat,
            boolean increase,
            boolean percentage) {
        String base = switch (stat) {
            case POWER -> "Power";
            case DEXTERITY -> "Dexterity";
            case WISDOM -> "Wisdom";
            case TOUGHNESS -> "Toughness";
            case SPIRIT -> "Spirit";
            case LUCK -> "Luck";
            case ALL -> "AllParam";
        };
        return base + (increase ? "Up" : "Down") + (percentage ? "Rate" : "Value");
    }

    /** 将下划线命名转换为首字母大写的驼峰名称。 */
    private static String title(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        String[] parts = value.toLowerCase().split("_");
        StringBuilder builder = new StringBuilder();
        for (String part : parts) {
            if (!part.isEmpty()) {
                builder.append(Character.toUpperCase(part.charAt(0))).append(part.substring(1));
            }
        }
        return builder.toString();
    }

    private enum DerivedTurnKind {
        NORMAL,
        OD,
        EXTRA
    }

    private record DerivedStats(
            int str,
            int dex,
            int con,
            int mnd,
            int wis,
            int luk,
            long maxDp,
            long maxHp) {
        private static DerivedStats from(GoldenRotationSpec.StatsSpec stats) {
            return new DerivedStats(
                    stats.str(), stats.dex(), stats.con(), stats.mnd(),
                    stats.wis(), stats.luk(), stats.maxDp(), stats.maxHp());
        }
    }

    private static final class DerivedSkillLoadout {
        private final CompiledSkill skill;
        private final int level;
        private final int initialUses;
        private int uses;
        private int castCount;

        private DerivedSkillLoadout(CompiledSkill skill, int level, int uses) {
            this.skill = skill;
            this.level = level;
            this.initialUses = uses;
            this.uses = uses;
        }
    }

    private static final class DerivedMember {
        private final int index;
        private final String characterLabel;
        private final String role;
        private final String element;
        private final String weaponType;
        private final DerivedStats stats;
        private final List<DerivedSkillLoadout> skills;
        private final List<CompiledPassive> passives;
        private final EquipmentConfig equipment;
        private final int limitBreak;

        private DerivedMember(
                GoldenRotationSpec.PartyMemberSpec spec,
                List<CompiledSkill> skillList,
                List<CompiledPassive> passiveList) {
            this.index = spec.memberIndex();
            this.characterLabel = spec.characterLabel() == null ? "" : spec.characterLabel();
            this.role = spec.role() == null ? "" : spec.role();
            this.element = spec.element() == null ? "" : spec.element();
            this.weaponType = spec.weaponType() == null ? "" : spec.weaponType();
            this.stats = DerivedStats.from(spec.stats());
            List<DerivedSkillLoadout> loadouts = new ArrayList<>(skillList.size());
            for (int position = 0; position < skillList.size(); position++) {
                GoldenRotationSpec.SkillSpec skillSpec = spec.skills().get(position);
                loadouts.add(new DerivedSkillLoadout(
                        skillList.get(position), skillSpec.level(), skillSpec.useCount()));
            }
            this.skills = loadouts;
            this.passives = passiveList;
            GoldenRotationSpec.EquipmentSpec equipmentSpec = spec.equipment();
            this.equipment = new EquipmentConfig(
                    equipmentSpec.ring(),
                    equipmentSpec.silverNecklace(),
                    equipmentSpec.hpEarring(),
                    equipmentSpec.hitCount());
            this.limitBreak = spec.limitBreak();
        }

        private DerivedSkillLoadout findSkill(int skillId) {
            for (DerivedSkillLoadout loadout : skills) {
                if (loadout.skill.id() == skillId) {
                    return loadout;
                }
            }
            return null;
        }
    }

    private static final class DerivedEnemy {
        private final String label;
        private final int paramBorder;
        private final double atkRate;
        private final double destructionRatePerHit;
        private final EnemyResistancesIr resistances;
        private final List<EnemyBarIr> dpBars;
        private final List<EnemyBarIr> hpBars;
        private final ElementShieldIr elementShield;
        private final double initialBreakRate;
        private final double maxBreakRate;
        private final int odRate;
        private final List<CompiledSkill> skills;
        private final List<EnemyPatternEntryIr> pattern;

        private DerivedEnemy(GoldenRotationSpec spec, CompiledEnemy compiled) {
            EnemySetupData setup = EnemySetupData.from(compiled);
            if (!spec.useScoreAttackOverrides() || spec.enemy().useRawBars()) {
                this.label = setup.label;
                this.paramBorder = setup.paramBorder;
                this.atkRate = setup.atkRate;
                this.destructionRatePerHit = setup.destructionRatePerHit;
                this.resistances = setup.resistances;
                this.dpBars = setup.dpBars;
                this.hpBars = setup.hpBars;
                this.elementShield = setup.elementShield;
                this.initialBreakRate = setup.initialBreakRate;
                this.maxBreakRate = setup.maxBreakRate;
                this.odRate = setup.odRate;
            } else {
                GoldenRotationSpec.EnemySpec enemySpec = spec.enemy();
                this.label = setup.label;
                this.paramBorder = enemySpec.overrideBorder() == null
                        ? setup.paramBorder : enemySpec.overrideBorder();
                this.atkRate = enemySpec.overrideAtkRate() == null
                        ? setup.atkRate : enemySpec.overrideAtkRate();
                this.destructionRatePerHit = setup.destructionRatePerHit;
                this.resistances = setup.resistances;
                this.dpBars = enemySpec.overrideDp() == null
                        ? setup.dpBars
                        : List.of(new EnemyBarIr("dp", enemySpec.overrideDp(), compiled.label(), false));
                this.hpBars = enemySpec.overrideHp() == null
                        ? setup.hpBars
                        : List.of(new EnemyBarIr("hp", enemySpec.overrideHp(), compiled.label(), false));
                this.elementShield = setup.elementShield;
                this.initialBreakRate = setup.initialBreakRate;
                this.maxBreakRate = setup.maxBreakRate;
                this.odRate = setup.odRate;
            }
            this.skills = setup.skills;
            this.pattern = setup.pattern;
        }

        private double initialDp() {
            return dpBars.isEmpty() ? 0.0 : dpBars.getFirst().value();
        }

        private double initialHp() {
            return hpBars.isEmpty() ? 0.0 : hpBars.getFirst().value();
        }

        /** 返回编译配置中的初始破坏率。 */
        private double initialBreakRate() {
            return initialBreakRate;
        }
    }

    /** 复现 EnemySetup.fromCompiled 的缺省血条补全规则。 */
    private record EnemySetupData(
            String label,
            int paramBorder,
            double atkRate,
            double destructionRatePerHit,
            EnemyResistancesIr resistances,
            List<EnemyBarIr> dpBars,
            List<EnemyBarIr> hpBars,
            ElementShieldIr elementShield,
            double initialBreakRate,
            double maxBreakRate,
            int odRate,
            List<CompiledSkill> skills,
            List<EnemyPatternEntryIr> pattern) {
        private static EnemySetupData from(CompiledEnemy enemy) {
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
                    ? 1.0 : base.initialDestructionRate() / 100.0;
            double maxBreakRate = base.maxDestructionRate() <= 0
                    ? 0.0 : base.maxDestructionRate() / 100.0;
            return new EnemySetupData(
                    enemy.label(),
                    base.paramBorder(),
                    base.atkRate(),
                    base.destructionRatePerHit(),
                    enemy.resistances(),
                    dpBars,
                    hpBars,
                    enemy.elementShield(),
                    baseBreakRate,
                    maxBreakRate,
                    base.odRate(),
                    enemy.skills(),
                    enemy.pattern());
        }
    }

    private static final class DerivedContext {
        private final BattleMode mode;
        private final BattleConfigIr config;
        private final List<DerivedMember> party;
        private final DerivedEnemy enemy;
        private final Map<Integer, SpecialStatusIr> statusesById;
        private final Map<String, SpecialStatusIr> statusesByLabel;
        private final Map<String, List<SpecialStatusIr>> statusesByType;

        private DerivedContext(
                BattleMode mode,
                BattleConfigIr config,
                List<DerivedMember> party,
                DerivedEnemy enemy,
                Map<Integer, SpecialStatusIr> statusesById,
                Map<String, SpecialStatusIr> statusesByLabel,
                Map<String, List<SpecialStatusIr>> statusesByType) {
            this.mode = mode;
            this.config = config;
            this.party = party;
            this.enemy = enemy;
            this.statusesById = statusesById;
            this.statusesByLabel = statusesByLabel;
            this.statusesByType = statusesByType;
        }

        private static DerivedContext from(GoldenRotationSpec spec, CompiledMasterData data) {
            Map<Integer, CompiledSkill> skillsById = new LinkedHashMap<>();
            for (CompiledSkill skill : data.skills()) {
                skillsById.putIfAbsent(skill.id(), skill);
            }
            Map<Integer, CompiledPassive> passivesById = new LinkedHashMap<>();
            for (CompiledPassive passive : data.passives()) {
                passivesById.putIfAbsent(passive.id(), passive);
            }
            List<GoldenRotationSpec.PartyMemberSpec> memberSpecs = new ArrayList<>(spec.party());
            memberSpecs.sort(Comparator.comparingInt(GoldenRotationSpec.PartyMemberSpec::memberIndex));
            List<DerivedMember> party = new ArrayList<>(memberSpecs.size());
            for (GoldenRotationSpec.PartyMemberSpec memberSpec : memberSpecs) {
                List<CompiledSkill> skillList = new ArrayList<>();
                for (GoldenRotationSpec.SkillSpec skillSpec : memberSpec.skills()) {
                    CompiledSkill skill = skillsById.get(skillSpec.skillId());
                    if (skill == null) {
                        throw new IllegalArgumentException("找不到技能: " + skillSpec.skillId());
                    }
                    skillList.add(skill);
                }
                List<CompiledPassive> passiveList = new ArrayList<>();
                for (Integer passiveId : memberSpec.passiveIds()) {
                    CompiledPassive passive = passivesById.get(passiveId);
                    if (passive == null) {
                        throw new IllegalArgumentException("找不到被动: " + passiveId);
                    }
                    passiveList.add(passive);
                }
                party.add(new DerivedMember(memberSpec, skillList, passiveList));
            }
            CompiledEnemy compiledEnemy = data.enemies().stream()
                    .filter(enemy -> Objects.equals(enemy.label(), spec.enemy().enemyLabel()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException(
                            "找不到敌人: " + spec.enemy().enemyLabel()));
            Map<Integer, SpecialStatusIr> byId = new LinkedHashMap<>();
            Map<String, SpecialStatusIr> byLabel = new LinkedHashMap<>();
            Map<String, List<SpecialStatusIr>> byType = new LinkedHashMap<>();
            for (SpecialStatusIr status : data.specialStatuses()) {
                byId.putIfAbsent(status.id(), status);
                if (!status.label().isEmpty()) {
                    byLabel.putIfAbsent(status.label(), status);
                }
                if (!status.type().isEmpty()) {
                    byType.computeIfAbsent(status.type(), ignored -> new ArrayList<>()).add(status);
                }
            }
            return new DerivedContext(
                    BattleMode.valueOf(spec.mode()),
                    data.battleConfig(),
                    party,
                    new DerivedEnemy(spec, compiledEnemy),
                    byId,
                    byLabel,
                    byType);
        }

        private int partySize() {
            return party.size();
        }

        private SpecialStatusIr findStatus(int id) {
            return statusesById.get(id);
        }

        private SpecialStatusIr findStatusByLabel(String label) {
            return statusesByLabel.get(label);
        }

        private SpecialStatusIr findStatusByType(String type) {
            List<SpecialStatusIr> matches = statusesByType.get(type);
            return matches == null || matches.isEmpty() ? null : matches.getFirst();
        }
    }

    private static final class DerivedState {
        private int turn;
        private int subTurn;
        private DerivedTurnKind turnKind;
        private final int[] sp;
        private final int[] ep;
        private final double[] dp;
        private final double[] hp;
        private final int[] token;
        private final int[] order;
        private double odGauge;
        private int activeOdLevel;
        private int odTurnsRemaining;
        private final Deque<Integer> pendingOdQueue;
        private int extraTurnMask;
        private boolean suspendedNormalTurn;
        private int barIndex;
        private double enemyDp;
        private double enemyHp;
        private double breakRate;
        private boolean broken;
        private int elementShieldRemaining;
        private int enemyBreakDownTurn;
        private int enemyChargeStep;
        private int enemyPatternCursor;
        private long enemyOncePatternMask;
        private String zoneElement;
        private final List<DerivedStatus> statuses;
        private double totalDamage;

        private DerivedState(DerivedContext ctx) {
            int partySize = ctx.partySize();
            this.turn = 0;
            this.subTurn = 0;
            this.turnKind = DerivedTurnKind.NORMAL;
            this.sp = new int[PARTY_SLOTS];
            this.ep = new int[PARTY_SLOTS];
            this.dp = new double[PARTY_SLOTS];
            this.hp = new double[PARTY_SLOTS];
            this.token = new int[PARTY_SLOTS];
            this.order = new int[PARTY_SLOTS];
            for (int memberIndex = 0; memberIndex < partySize; memberIndex++) {
                DerivedMember member = ctx.party.get(memberIndex);
                sp[memberIndex] = ctx.config.initialSp();
                dp[memberIndex] = canonical(member.stats.maxDp);
                hp[memberIndex] = canonical(member.stats.maxHp);
                order[memberIndex] = memberIndex;
            }
            for (int memberIndex = partySize; memberIndex < PARTY_SLOTS; memberIndex++) {
                order[memberIndex] = -1;
            }
            this.pendingOdQueue = new ArrayDeque<>();
            this.enemyDp = canonical(ctx.enemy.initialDp());
            this.enemyHp = canonical(ctx.enemy.initialHp());
            this.breakRate = canonical(ctx.enemy.initialBreakRate());
            this.elementShieldRemaining = ctx.enemy.elementShield == null
                    ? 0 : ctx.enemy.elementShield.elements().size();
            this.zoneElement = "";
            this.statuses = new ArrayList<>();
        }

        private DerivedState(DerivedState source) {
            this.turn = source.turn;
            this.subTurn = source.subTurn;
            this.turnKind = source.turnKind;
            this.sp = source.sp.clone();
            this.ep = source.ep.clone();
            this.dp = source.dp.clone();
            this.hp = source.hp.clone();
            this.token = source.token.clone();
            this.order = source.order.clone();
            this.odGauge = source.odGauge;
            this.activeOdLevel = source.activeOdLevel;
            this.odTurnsRemaining = source.odTurnsRemaining;
            this.pendingOdQueue = new ArrayDeque<>(source.pendingOdQueue);
            this.extraTurnMask = source.extraTurnMask;
            this.suspendedNormalTurn = source.suspendedNormalTurn;
            this.barIndex = source.barIndex;
            this.enemyDp = source.enemyDp;
            this.enemyHp = source.enemyHp;
            this.breakRate = source.breakRate;
            this.broken = source.broken;
            this.elementShieldRemaining = source.elementShieldRemaining;
            this.enemyBreakDownTurn = source.enemyBreakDownTurn;
            this.enemyChargeStep = source.enemyChargeStep;
            this.enemyPatternCursor = source.enemyPatternCursor;
            this.enemyOncePatternMask = source.enemyOncePatternMask;
            this.zoneElement = source.zoneElement;
            this.statuses = new ArrayList<>(source.statuses.size());
            for (DerivedStatus status : source.statuses) {
                this.statuses.add(new DerivedStatus(status));
            }
            this.totalDamage = source.totalDamage;
        }

        private static DerivedState initial(DerivedContext ctx) {
            return new DerivedState(ctx);
        }

        private DerivedState copy() {
            return new DerivedState(this);
        }

        private void swapOrder(int posA, int posB) {
            int value = order[posA];
            order[posA] = order[posB];
            order[posB] = value;
        }

        private static double canonical(double value) {
            return value == 0.0 ? 0.0 : value;
        }
    }

    private static final class DerivedSource {
        private final int ownerIndex;
        private final int skillId;
        private final int skillLevel;
        private final int targetIndex;
        private final EffectTiming timing;
        private final boolean fromPassive;

        private DerivedSource(
                int ownerIndex,
                int skillId,
                int skillLevel,
                int targetIndex,
                EffectTiming timing,
                boolean fromPassive) {
            this.ownerIndex = ownerIndex;
            this.skillId = skillId;
            this.skillLevel = skillLevel;
            this.targetIndex = targetIndex;
            this.timing = timing;
            this.fromPassive = fromPassive;
        }
    }

    private static final class DerivedModifiers {
        private final List<BuffSkillInput> buffs = new ArrayList<>();
        private double passiveAtk;
        private final List<DebuffSkillInput> debuffs = new ArrayList<>();
        private double passiveDef;
        private final List<DebuffSkillInput> weaknesses = new ArrayList<>();
        private final List<DebuffSkillInput> fragiles = new ArrayList<>();
        private double extraCritDamage;
        private boolean forceCrit;
        private double critRateBonus;
        private int bigChain;
        private int smallChain;
        private boolean mindEye;
        private double mindEyeBonus;
        private boolean charged;
        private double chargeBonus;
        private double breakRateBonus;
        private double whiteBonus;
        private double odRiseBonus;
        private String zone = BattleDslState.NO_ZONE;
        private double zoneMultiplier = 1.0;
        private String zoneElement = "";
    }

    private static final class DerivedStatus {
        private int id;
        private double value;
        private int remaining;
        private int ownerIndex;
        private final int targetIndex;
        private final boolean passive;
        private EffectExitCond exitCond;
        private SpecialStatusIr ir;
        private final int elementMask;

        private DerivedStatus(
                int id,
                double value,
                int remaining,
                int ownerIndex,
                int targetIndex,
                boolean passive,
                EffectExitCond exitCond,
                SpecialStatusIr ir,
                int elementMask) {
            this.id = id;
            this.value = value;
            this.remaining = remaining;
            this.ownerIndex = ownerIndex;
            this.targetIndex = targetIndex;
            this.passive = passive;
            this.exitCond = exitCond;
            this.ir = ir;
            this.elementMask = elementMask & ELEMENT_ALL_MASK;
        }

        private DerivedStatus(DerivedStatus source) {
            this(
                    source.id,
                    source.value,
                    source.remaining,
                    source.ownerIndex,
                    source.targetIndex,
                    source.passive,
                    source.exitCond,
                    source.ir,
                    source.elementMask);
        }
    }

    private record DerivedApplication(
            int id,
            String label,
            double value,
            int remaining,
            int ownerIndex,
            int targetIndex,
            boolean passive,
            EffectExitCond exitCond,
            String limitCategory,
            int elementMask) {
    }

    private record DerivedShield(
            double damageMultiplier,
            long damageCap,
            boolean ignoredByEffect,
            int remainingLayers) {
    }

    private record DerivedBaseDamage(double dp, double hp, boolean resist) {
    }
}
