package com.hbr.planner.simulator.action;

import com.hbr.planner.core.damage.AttenuationConfig;
import com.hbr.planner.core.damage.DamageCalculator;
import com.hbr.planner.core.damage.DamageInput;
import com.hbr.planner.core.damage.DamageResult;
import com.hbr.planner.core.damage.DebuffSkillInput;
import com.hbr.planner.core.damage.SkillInput;
import com.hbr.planner.core.hit.AttackHitResolveInput;
import com.hbr.planner.core.hit.AttackHitResolveResult;
import com.hbr.planner.core.hit.AttackHitResolver;
import com.hbr.planner.core.hit.AttackOdParams;
import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.AttackVariant;
import com.hbr.planner.model.ir.CompiledHit;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.CostModifierIr;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.PartMultipliers;
import com.hbr.planner.model.ir.SkillFormMode;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.ElementTranscendenceConfig;
import com.hbr.planner.simulator.SynchroConfig;
import com.hbr.planner.simulator.TurnEventLog;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.enemy.EnemyBarController;
import com.hbr.planner.simulator.spi.ActionDslContext;
import com.hbr.planner.simulator.spi.ActionOutcome;
import com.hbr.planner.simulator.spi.ActionResolver;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusEngine;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.DoubleUnaryOperator;

/** 行动合法性与结算流程默认解析器。 */
public final class DefaultActionResolver implements ActionResolver {

    /** DSL 求值器无状态，可作为类级常量复用。 */
    private static final BattleDslEvaluator DSL_EVALUATOR = new BattleDslEvaluator();

    /** 神威状态下替换普通攻击的技能编号。 */
    private static final int DIVINE_MIGHT_NORMAL_ATTACK_SKILL_ID = 46004218;

    /** 伤害值限制能力的兜底状态编号。 */
    private static final int FORCE_ONE_DAMAGE_STATUS_ID = 244000209;

    /** 敌方刻印状态编号。 */
    private static final int INSCRIPTION_STATUS_ID = 244000223;

    /** 敌方刻印伤害累计上限。 */
    private static final double INSCRIPTION_MAX_DAMAGE = 2_000_000_000.0;

    /** 敌方刻印命中数累计上限。 */
    private static final int INSCRIPTION_MAX_HITS = 100;

    /** 技能消耗 SP 减少状态编号（SpecialStatus.ReduceSp）。 */
    private static final int REDUCE_SP_STATUS_ID = 244000118;

    /** 圣歌的祝福状态编号（SpecialStatus.HymnBlessing，普通 SP 技能消耗 -3）。 */
    private static final int HYMN_BLESSING_STATUS_ID = 244000228;

    /** 圣歌的祝福默认 SP 减耗量。 */
    private static final int HYMN_BLESSING_DEFAULT_SP_REDUCTION = 3;

    /** 魔界骑兵启动（BIYamawakiSkill55b / 46003117）6-hit 伤害比例分配。 */
    private static final double[] MACHINA_DEMON_HIT_RATIOS = {0.1, 0.1, 0.1, 0.1, 0.1, 0.5};

    /** 魔界骑兵启动（BIYamawakiSkill55b）前置魔王恐惧状态编号（SpecialStatus.FearOfDevil）。 */
    private static final int FEAR_OF_DEVIL_STATUS_ID = 244000185;

    /** 魔界骑兵启动（BIYamawakiSkill55b）最大技能倍率。 */
    private static final double MACHINA_DEMON_MAX_POWER = 41250.0;

    /** 魔界骑兵启动（BIYamawakiSkill55b）能力值差上限。 */
    private static final double MACHINA_DEMON_DIFF_FOR_MAX = 195.0;

    /** 魔界骑兵启动（BIYamawakiSkill55b）破坏率系数。 */
    private static final double MACHINA_DEMON_DR = 6.0;

    /** 魔界骑兵启动（BIYamawakiSkill55b）贯通暴击弱点保底倍率。 */
    private static final double MACHINA_DEMON_WEAKNESS_FLOOR = 3.0;

    /** 魔界骑兵启动（BIYamawakiSkill55b）参考属性权重（力 1、灵巧 1）。 */
    private static final StatWeights MACHINA_DEMON_STAT_WEIGHTS = new StatWeights(1, 0, 1, 0, 0, 0);

    /** 神威状态下普通攻击替换技能的内置兜底定义。 */
    private static final CompiledSkill DIVINE_MIGHT_FALLBACK_SKILL = buildDivineMightFallbackSkill();

    /** 普通攻击固定单段伤害占比数组。 */
    private static final double[] SINGLE_HIT_RATIO = {1.0};

    /** 限制行动异常状态 ID 快筛缓存目录，避免热路径重复扫描目录。 */
    private static volatile StatusCatalog actionRestrictCacheCatalog;

    /** 开放寻址哈希表形式的限制行动异常状态 ID（0 为空槽哨兵，仅目录变更时重建）。 */
    private static volatile int[] actionRestrictHashTable = new int[0];

    private final StatusEngine statusEngine;
    private final EffectApplier effectApplier;
    // 缓存默认实现引用，避免测试加载多个 SPI 实现后退化为多态分派影响 C2 内联。
    private final DefaultStatusEngine defaultStatusEngine;
    private final DefaultEffectApplier defaultEffectApplier;

    public DefaultActionResolver(StatusEngine statusEngine, EffectApplier effectApplier) {
        this.statusEngine = Objects.requireNonNull(statusEngine, "statusEngine must not be null");
        this.effectApplier = Objects.requireNonNull(effectApplier, "effectApplier must not be null");
        this.defaultStatusEngine = statusEngine instanceof DefaultStatusEngine concrete ? concrete : null;
        this.defaultEffectApplier = effectApplier instanceof DefaultEffectApplier concrete ? concrete : null;
    }

    private ModifierSnapshot modifiersFor(
            BattleContext ctx, MutableBattleState st, int attackerIndex, AttackProfile profile) {
        ModifierSnapshot mods = defaultStatusEngine != null
                ? defaultStatusEngine.modifiersFor(ctx, st, attackerIndex, profile)
                : statusEngine.modifiersFor(ctx, st, attackerIndex, profile);
        return applyOgreModeSoloModifiers(ctx, st, attackerIndex, profile, mods);
    }

    /** 鬼神状态单独发动：主动连击不足 0.75 时替换为 3 段大伤害连击，心眼不足 +120% 时补足。 */
    private static ModifierSnapshot applyOgreModeSoloModifiers(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            AttackProfile profile,
            ModifierSnapshot mods) {
        if (!st.ogreMode(memberIndex)) {
            return mods;
        }
        List<String> profileElements = profile == null ? null : profile.elements();
        int attackElementMask = profileElements == null || profileElements.isEmpty()
                ? StatusCatalog.ELEMENT_NONE
                : StatusCatalog.elementMaskFromNames(profileElements);
        int activeSuper = 0;
        int activeBig = 0;
        int activeMid = 0;
        int activeSmall = 0;
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) != memberIndex || st.statusPassive(index)) {
                continue;
            }
            if (!StatusCatalog.elementMatchesAttack(st.statusElementMask(index), attackElementMask)) {
                continue;
            }
            SpecialStatusIr ir = ctx.statusCatalog().rawById(st.statusId(index));
            if (ir == null || (!"Funnel".equals(ir.type()) && !"Funnel".equals(ir.limitCategory()))) {
                continue;
            }
            double value = st.statusValue(index);
            int hits = Math.max(0, (int) Math.floor(value + 1e-9));
            double frac = value - hits;
            if (frac < 0.01 || (frac >= 0.20 && frac < 0.40)) {
                activeBig += hits;
            } else if (frac >= 0.40) {
                activeSuper += hits;
            } else if (frac >= 0.09) {
                activeMid += hits;
            } else {
                activeSmall += hits;
            }
        }

        int superChain = mods.superChain();
        int bigChain = mods.bigChain();
        int midChain = mods.midChain();
        int smallChain = mods.smallChain();
        double activeScore = activeSuper * 0.50 + activeBig * 0.25 + activeMid * 0.12 + activeSmall * 0.06;
        if (activeScore < 0.75 - 1e-9) {
            superChain -= activeSuper;
            bigChain = bigChain - activeBig + 3;
            midChain -= activeMid;
            smallChain -= activeSmall;
        }

        boolean mindEye = mods.mindEye();
        double mindEyeBonus = mods.mindEyeBonus();
        if (!mindEye || mindEyeBonus < 120.0) {
            mindEye = true;
            mindEyeBonus = 120.0;
        }

        if (superChain == mods.superChain()
                && bigChain == mods.bigChain()
                && midChain == mods.midChain()
                && smallChain == mods.smallChain()
                && mindEye == mods.mindEye()
                && Double.compare(mindEyeBonus, mods.mindEyeBonus()) == 0) {
            return mods;
        }
        return new ModifierSnapshot(
                mods.buffs(),
                mods.passiveAtk(),
                mods.debuffs(),
                mods.passiveDef(),
                mods.weaknesses(),
                mods.critDamage(),
                mods.forceCrit(),
                mods.critRateBonus(),
                superChain,
                bigChain,
                midChain,
                smallChain,
                mindEye,
                mods.charged(),
                mods.breakRateBonus(),
                mods.tokenMultiplier(),
                mods.specialMultiplier(),
                mods.whiteBonus(),
                mods.odRiseBonus(),
                mods.zone(),
                mindEyeBonus,
                mods.chargeBonus(),
                mods.zoneMultiplier(),
                mods.zoneElement(),
                mods.takenDamageLimit());
    }

    private void onAttackSkillUsed(
            BattleContext ctx, MutableBattleState st, int attackerIndex, AttackProfile profile) {
        if (defaultStatusEngine != null) {
            defaultStatusEngine.onAttackSkillUsed(ctx, st, attackerIndex, profile);
        } else {
            statusEngine.onAttackSkillUsed(ctx, st, attackerIndex, profile);
        }
    }

    private void onAdditionalEnemyHit(BattleContext ctx, MutableBattleState st, int enemyTargetIndex) {
        if (defaultStatusEngine != null) {
            defaultStatusEngine.onAdditionalEnemyHit(ctx, st, enemyTargetIndex);
        } else {
            statusEngine.onAdditionalEnemyHit(ctx, st, enemyTargetIndex);
        }
    }

    private void consumeTakenDamageLimit(BattleContext ctx, MutableBattleState st, int enemyTargetIndex) {
        if (defaultStatusEngine != null) {
            defaultStatusEngine.consumeTakenDamageLimit(ctx, st, enemyTargetIndex);
        } else {
            statusEngine.consumeTakenDamageLimit(ctx, st, enemyTargetIndex);
        }
    }

    private void applyPart(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            List<TurnLogEntry> log) {
        if (defaultEffectApplier != null) {
            defaultEffectApplier.applyPart(ctx, st, source, part, log);
        } else {
            effectApplier.applyPart(ctx, st, source, part, log);
        }
    }

    public StatusEngine statusEngine() {
        return statusEngine;
    }

    public EffectApplier effectApplier() {
        return effectApplier;
    }

    @Override
    public Optional<String> validate(BattleContext ctx, MutableBattleState st, ActionChoice choice) {
        if (ctx == null || st == null || choice == null) {
            return Optional.of("战斗上下文、状态或行动选择不能为空");
        }
        int memberIndex = choice.memberIndex();
        if (memberIndex < 0 || memberIndex >= ctx.partySize()) {
            return Optional.of("行动成员索引越界: " + memberIndex);
        }
        if (!isFront(ctx, st, memberIndex) && !canActFromBackline(ctx, st, memberIndex)) {
            return Optional.of("行动成员不在前排，无法行动");
        }
        if (st.ogreRecoil(memberIndex)) {
            return Optional.of("成员处于鬼神反噬状态，本回合无法行动");
        }
        if (defaultStatusEngine != null
                && hasActionRestrictingStatus(ctx, st, memberIndex)
                && defaultStatusEngine.isActionRestricted(ctx, st, memberIndex)) {
            return Optional.of("成员处于限制行动异常状态，无法行动");
        }
        if (choice.damageLimiterOn() && !hasPartyForceOneDamageStatus(ctx, st)) {
            return Optional.of("未持有伤害值限制能力，无法开启伤害限制");
        }
        if (choice.skillId() == -1) {
            return Optional.empty();
        }
        PartyMember member = ctx.party().get(memberIndex);
        int skillIndex = findSkillIndex(member, choice.skillId());
        if (skillIndex < 0) {
            return Optional.of("成员未装备指定技能: " + choice.skillId());
        }
        SkillLoadout loadout = member.skills().get(skillIndex);
        CompiledSkill baseSkill = loadout.skill();
        int remaining = st.skillUse(memberIndex, skillIndex);
        if (remaining == 0) {
            return Optional.of("技能剩余使用次数不足");
        }
        if (baseSkill.intervalTurn() > 0 && st.skillCooldown(memberIndex, skillIndex) > 0) {
            return Optional.of("技能尚未到达可用的间隔回合");
        }
        CompiledSkill skill = resolveRuntimeSkillOverride(member, baseSkill, memberIndex, st);
        CompiledSkill branch = selectFormBranch(
                ctx, st, member, memberIndex, loadout, skill, choice.selectedElement());
        Optional<String> reinforcedError = validateReinforcedModeEntry(
                st, memberIndex, skill, branch, choice.selectedElement());
        if (reinforcedError.isPresent()) {
            return reinforcedError;
        }
        if (st.divineMightMode(memberIndex) && choice.skillId() != -1) {
            CompiledSkill attackSkill = (branch != null && !branch.attackParts().isEmpty())
                    ? branch
                    : skill;
            if (filterEnemyAttackParts(attackSkill.attackParts()).isEmpty()) {
                return Optional.of("神威状态下仅可使用攻击技能");
            }
        }
        int cost = effectiveCostForSkill(ctx, st, memberIndex, skill, branch);
        if (!hasEnoughResource(ctx, st, memberIndex, skill.consumeType(), cost, skill.advSkill())) {
            return Optional.of("资源不足，无法支付技能消耗");
        }
        if (!skill.cond().isBlank()) {
            boolean matched;
            try {
                matched = DSL_EVALUATOR.evaluate(
                        skill.cond(),
                        DslStateAdapter.toDslState(ctx, st, memberIndex));
            } catch (RuntimeException exception) {
                return Optional.of("技能释放条件求值失败: " + exception.getMessage());
            }
            if (!matched) {
                return Optional.of("技能释放条件未满足");
            }
        }
        return Optional.empty();
    }

    @Override
    public ActionOutcome resolve(
            BattleContext ctx,
            MutableBattleState st,
            ActionChoice choice,
            List<TurnLogEntry> log) {
        Optional<String> error = validate(ctx, st, choice);
        if (error.isPresent()) {
            return new ActionOutcome(false, error.get(), null, 0.0, false, false);
        }
        int memberIndex = choice.memberIndex();
        PartyMember member = ctx.party().get(memberIndex);
        int spBefore = st.sp(memberIndex);
        double dpBefore = st.enemyDp();
        double hpBefore = st.enemyHp();
        double odBefore = st.odGauge();
        boolean dpBrokenAny = false;
        int dpBrokenCount = 0;
        boolean enemyDefeatedAny = false;
        double actionDamage = 0.0;
        int synchroEligibleHits = 0;
        int actionExecutions = 1;
        String note = "";
        boolean forceOneDamagePerHit = choice.damageLimiterOn();

        if (choice.skillId() == -1) {
            if (st.divineMightMode(memberIndex)) {
                // 神威状态下的普通攻击被替换为裂斬，且连续执行 2 次。
                SkillLoadout divineLoadout = null;
                List<SkillLoadout> memberSkills = member.skills();
                for (int i = 0; i < memberSkills.size(); i++) {
                    SkillLoadout candidate = memberSkills.get(i);
                    if (candidate.skill().id() == DIVINE_MIGHT_NORMAL_ATTACK_SKILL_ID) {
                        divineLoadout = candidate;
                        break;
                    }
                }
                CompiledSkill divineSkill = divineLoadout == null
                        ? DIVINE_MIGHT_FALLBACK_SKILL
                        : divineLoadout.skill();
                int divineLevel = divineLoadout == null ? 1 : divineLoadout.level();
                boolean divineConditionalShield = hasConditionalShieldIgnore(divineSkill.preEffects());
                List<CompiledSkillPart> divineAttackParts = filterEnemyAttackParts(divineSkill.attackParts());
                for (int round = 0; round < 2; round++) {
                    boolean unconditionalShield = ignoreUnconditionalShieldForParts(divineSkill.preEffects());
                    if (divineAttackParts.isEmpty()) {
                        continue;
                    }
                    List<String> elements = attackElements(st, memberIndex, member, divineAttackParts);
                    double[] powerRatios = attackPowerRatios(divineSkill);
                    TargetType attackTargetType = resolveAttackTargetType(divineSkill, divineAttackParts);
                    List<Integer> targetSlots = resolveEnemyTargetSlots(st, attackTargetType, choice.targetIndex());
                    AttackProfile primaryProfile = null;
                    List<Integer> extraEnemyTargets = null;
                    for (int slotIdx = 0; slotIdx < targetSlots.size(); slotIdx++) {
                        int slot = targetSlots.get(slotIdx);
                        int slotTargetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
                        EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(slot));
                        AttackProfile profile = new AttackProfile(
                                divineSkill.id(),
                                weaponType(member, divineAttackParts),
                                elements,
                                powerRatios.length,
                                false,
                                slotTargetIndex);
                        if (primaryProfile == null) {
                            primaryProfile = profile;
                        } else {
                            if (extraEnemyTargets == null) {
                                extraEnemyTargets = new ArrayList<>(BattleRuntimeState.MAX_ENEMY_SLOTS - 1);
                            }
                            extraEnemyTargets.add(slotTargetIndex);
                        }
                        boolean ignoreElementShield = unconditionalShield;
                        if (divineConditionalShield) {
                            ActionDslContext actionCtx = buildAttackActionContext(
                                    st, member, false, 0, slot, enemySetup,
                                    profile.weaponType(), elements, hasPenCritPart(divineAttackParts));
                            if (ignoreElementShieldForParts(
                                    ctx, st, memberIndex, divineSkill.preEffects(), actionCtx)) {
                                ignoreElementShield = true;
                            }
                        }
                        ModifierSnapshot mods = modifiersFor(ctx, st, memberIndex, profile);
                        EnemyBarController.ShieldMitigation shield = EnemyBarController.evaluateElementShield(
                                enemySetup, st, slot, elements, ignoreElementShield);
                        if (enemySetup.elementShield() != null
                                && !shield.ignoredByEffect()
                                && shield.remainingLayers() > 0
                                && shield.damageMultiplier() >= 1.0) {
                            EnemyBarController.consumeElementShieldLayer(st, slot);
                        }
                        boolean slotDpBroken = false;
                        for (int partIdx = 0; partIdx < divineAttackParts.size(); partIdx++) {
                            CompiledSkillPart part = divineAttackParts.get(partIdx);
                            AttackPartOutcome outcome = resolveAttackPart(
                                    ctx,
                                    st,
                                    member,
                                    memberIndex,
                                    divineSkill,
                                    part,
                                    profile,
                                    mods,
                                    shield,
                                    powerRatios,
                                    0,
                                    divineLevel,
                                    forceOneDamagePerHit,
                                    slot,
                                    enemySetup);
                            recordLimitCrashIfTriggered(st, memberIndex, outcome, log);
                            accumulateEnemyInscription(ctx, st, slot, variantOf(part), outcome);
                            if (isSynchroHitGainEligible(variantOf(part))) {
                                synchroEligibleHits += outcome.hitCount();
                            }
                            actionDamage += outcome.damage();
                            slotDpBroken |= outcome.dpBroken();
                            if (outcome.dpBroken()) {
                                st.incrementBreakHitCount(memberIndex);
                            }
                            if (slot == 0) {
                                enemyDefeatedAny |= outcome.enemyDefeated();
                            }
                        }
                        if (slotDpBroken) {
                            dpBrokenAny = true;
                            dpBrokenCount++;
                        }
                    }
                    if (primaryProfile != null) {
                        onAttackSkillUsed(ctx, st, memberIndex, primaryProfile);
                        if (extraEnemyTargets != null) {
                            for (int extraIdx = 0; extraIdx < extraEnemyTargets.size(); extraIdx++) {
                                onAdditionalEnemyHit(ctx, st, extraEnemyTargets.get(extraIdx));
                            }
                        }
                    }
                }
                note = "神威・裂斬 ×2";
            } else {
                int slot = resolveEnemyTargetSlots(st, TargetType.SINGLE, choice.targetIndex()).getFirst();
                int slotTargetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
                EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(slot));
                AttackProfile profile = new AttackProfile(
                        -1,
                        member.weaponType(),
                        nonEmpty(member.element()),
                        1,
                        true,
                        slotTargetIndex);
                ModifierSnapshot mods = modifiersFor(ctx, st, memberIndex, profile);
                EnemyBarController.ShieldMitigation shield = EnemyBarController.evaluateElementShield(
                        enemySetup, st, slot, profile.elements(), false);
                double weaponWeak = weakBonusValue(enemySetup.resistances().elementWeaknessBonus(),
                        normalizedElement(profile.weaponType()));
                double elementWeak = weakBonusValue(enemySetup.resistances().elementWeaknessBonus(),
                        firstElement(profile.elements()));
                double maxPower = DamageCalculator.spModelMaxPower(0.0, false);
                double baseDiff = DamageCalculator.spModelBaseDiff(0.0);
                double weighted = weightedStat(ctx, st, member, null);
                AttackBaseDamage baseDamage = calculateBaseDamage(
                        ctx,
                        st,
                        enemySetup,
                        member,
                        maxPower,
                        1,
                        baseDiff,
                        weighted,
                        weaponWeak,
                        elementWeak,
                        profile.elements(),
                        mods,
                        shield,
                        1.0,
                        1.0,
                        odMultiplier(ctx, st),
                        mods.tokenMultiplier(),
                        mods.forceCrit(),
                        false,
                        0.0);
                AttackPartOutcome outcome = resolveAttack(
                        ctx,
                        st,
                        member,
                        SINGLE_HIT_RATIO,
                        baseDamage.dpDamage(),
                        baseDamage.hpDamage(),
                        0.0,
                        mods,
                        false,
                        slot,
                        enemySetup,
                        false,
                        null,
                        false,
                        baseDamage.resist());
                recordLimitCrashIfTriggered(st, memberIndex, outcome, log);
                accumulateEnemyInscription(ctx, st, slot, AttackVariant.STANDARD, outcome);
                actionDamage = outcome.damage();
                dpBrokenAny = outcome.dpBroken();
                if (dpBrokenAny) {
                    dpBrokenCount++;
                    st.incrementBreakHitCount(memberIndex);
                }
                enemyDefeatedAny = (slot == 0) && outcome.enemyDefeated();
                note = "普通攻击";
            }
        } else {
            int skillIndex = findSkillIndex(member, choice.skillId());
            SkillLoadout loadout = member.skills().get(skillIndex);
            CompiledSkill baseSkill = loadout.skill();
            CompiledSkill skill = resolveRuntimeSkillOverride(member, baseSkill, memberIndex, st);
            CompiledSkill branch = selectFormBranch(
                    ctx, st, member, memberIndex, loadout, skill, choice.selectedElement());
            int effectiveCost = effectiveCostForSkill(ctx, st, memberIndex, skill, branch);
            consumeResource(ctx, st, memberIndex, skill.consumeType(), effectiveCost, skill.advSkill());
            if (skill.consumeType() == ConsumeType.SP && !isSpAllConsume(skill, branch)) {
                consumeCountBasedSpCostReductionStatuses(ctx, st, memberIndex);
            }
            int uses = st.skillUse(memberIndex, skillIndex);
            if (uses > 0) {
                st.setSkillUse(memberIndex, skillIndex, uses - 1);
            }
            if (baseSkill.intervalTurn() > 0) {
                st.setSkillCooldown(memberIndex, skillIndex, baseSkill.intervalTurn());
            }

            boolean wasReinforced = st.reinforcedMode(memberIndex);
            boolean releasesReinforcedMode = consumesReinforcedMode(skill);

            CompiledSkill attackSkill = (branch != null && !branch.attackParts().isEmpty())
                    ? branch
                    : skill;
            List<CompiledSkillPart> attackParts = filterEnemyAttackParts(attackSkill.attackParts());
            if (!attackParts.isEmpty() && consumeDoubleActionAttackStatus(st, memberIndex)) {
                // 白虎攻击技能双动（100260600）：SP 与次数仅消耗一次，完整攻击流程与前后置效果连续执行 2 次。
                actionExecutions = 2;
            }
            List<CompiledSkillPart> branchPreEffects = branch != null ? branch.preEffects() : List.of();
            boolean unconditionalShield = ignoreUnconditionalShieldForParts(branchPreEffects)
                    || ignoreUnconditionalShieldForParts(skill.preEffects());
            boolean conditionalShield = hasConditionalShieldIgnore(branchPreEffects)
                    || hasConditionalShieldIgnore(skill.preEffects());
            EffectSource preSource = new EffectSource(
                    memberIndex,
                    skill.id(),
                    loadout.level(),
                    choice.targetIndex(),
                    EffectTiming.NONE,
                    false,
                    choice.selectedElement());
            EffectSource postSource = new EffectSource(
                    memberIndex,
                    skill.id(),
                    loadout.level(),
                    choice.targetIndex(),
                    EffectTiming.NONE,
                    false,
                    choice.selectedElement());
            for (int execRound = 0; execRound < actionExecutions; execRound++) {
                if (branch != null) {
                    List<CompiledSkillPart> branchPre = branch.preEffects();
                    for (int partIdx = 0; partIdx < branchPre.size(); partIdx++) {
                        applyPart(ctx, st, preSource, branchPre.get(partIdx), log);
                    }
                }
                List<CompiledSkillPart> skillPre = skill.preEffects();
                for (int partIdx = 0; partIdx < skillPre.size(); partIdx++) {
                    CompiledSkillPart part = skillPre.get(partIdx);
                    if (part.primitive() instanceof EffectPrimitive.SkillFormControl
                            && !part.branches().isEmpty()) {
                        continue;
                    }
                    applyPart(ctx, st, preSource, part, log);
                }

                if (!attackParts.isEmpty()) {
                    List<String> elements = attackElements(st, memberIndex, member, attackParts);
                    double[] powerRatios = attackPowerRatios(attackSkill);
                    TargetType attackTargetType = resolveAttackTargetType(attackSkill, attackParts);
                    List<Integer> targetSlots = resolveEnemyTargetSlots(st, attackTargetType, choice.targetIndex());
                    String attackWeapon = weaponType(member, attackParts);
                    boolean attackHasPenCrit = hasPenCritPart(attackParts);
                    AttackProfile primaryProfile = null;
                    List<Integer> extraEnemyTargets = null;
                    for (int slotIdx = 0; slotIdx < targetSlots.size(); slotIdx++) {
                        int slot = targetSlots.get(slotIdx);
                        int slotTargetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
                        EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(slot));
                        AttackProfile profile = new AttackProfile(
                                skill.id(),
                                attackWeapon,
                                elements,
                                powerRatios.length,
                                false,
                                slotTargetIndex);
                        if (primaryProfile == null) {
                            primaryProfile = profile;
                        } else {
                            if (extraEnemyTargets == null) {
                                extraEnemyTargets = new ArrayList<>(BattleRuntimeState.MAX_ENEMY_SLOTS - 1);
                            }
                            extraEnemyTargets.add(slotTargetIndex);
                        }
                        boolean ignoreElementShield = unconditionalShield;
                        if (conditionalShield) {
                            ActionDslContext actionCtx = buildAttackActionContext(
                                    st, member, false, effectiveCost, slot, enemySetup,
                                    attackWeapon, elements, attackHasPenCrit);
                            if (!ignoreElementShield && (
                                    ignoreElementShieldForParts(ctx, st, memberIndex, branchPreEffects, actionCtx)
                                            || ignoreElementShieldForParts(
                                                    ctx, st, memberIndex, skill.preEffects(), actionCtx))) {
                                ignoreElementShield = true;
                            }
                        }
                        ModifierSnapshot mods = modifiersFor(ctx, st, memberIndex, profile);
                        EnemyBarController.ShieldMitigation shield =
                                EnemyBarController.evaluateElementShield(enemySetup, st, slot, elements, ignoreElementShield);
                        if (enemySetup.elementShield() != null
                                && !shield.ignoredByEffect()
                                && shield.remainingLayers() > 0
                                && shield.damageMultiplier() >= 1.0) {
                            EnemyBarController.consumeElementShieldLayer(st, slot);
                        }
                        boolean slotDpBroken = false;
                        for (int partIdx = 0; partIdx < attackParts.size(); partIdx++) {
                            CompiledSkillPart part = attackParts.get(partIdx);
                            AttackPartOutcome outcome = resolveAttackPart(
                                    ctx,
                                    st,
                                    member,
                                    memberIndex,
                                    attackSkill,
                                    part,
                                    profile,
                                    mods,
                                    shield,
                                    powerRatios,
                                    effectiveCost,
                                    loadout.level(),
                                    forceOneDamagePerHit,
                                    slot,
                                    enemySetup);
                            recordLimitCrashIfTriggered(st, memberIndex, outcome, log);
                            accumulateEnemyInscription(ctx, st, slot, variantOf(part), outcome);
                            if (isSynchroHitGainEligible(variantOf(part))) {
                                synchroEligibleHits += outcome.hitCount();
                            }
                            actionDamage += outcome.damage();
                            slotDpBroken |= outcome.dpBroken();
                            if (outcome.dpBroken()) {
                                st.incrementBreakHitCount(memberIndex);
                            }
                            if (slot == 0) {
                                enemyDefeatedAny |= outcome.enemyDefeated();
                            }
                        }
                        if (slotDpBroken) {
                            dpBrokenAny = true;
                            dpBrokenCount++;
                        }
                    }
                    if (primaryProfile != null) {
                        onAttackSkillUsed(ctx, st, memberIndex, primaryProfile);
                        if (extraEnemyTargets != null) {
                            for (int extraIdx = 0; extraIdx < extraEnemyTargets.size(); extraIdx++) {
                                onAdditionalEnemyHit(ctx, st, extraEnemyTargets.get(extraIdx));
                            }
                        }
                    }
                }

                if (branch != null) {
                    List<CompiledSkillPart> branchPost = branch.postEffects();
                    for (int partIdx = 0; partIdx < branchPost.size(); partIdx++) {
                        applyPart(ctx, st, postSource, branchPost.get(partIdx), log);
                    }
                }
                List<CompiledSkillPart> skillPost = skill.postEffects();
                for (int partIdx = 0; partIdx < skillPost.size(); partIdx++) {
                    applyPart(ctx, st, postSource, skillPost.get(partIdx), log);
                }
            }
            if (skill.consumeType() == ConsumeType.TOKEN && skill.spCost() < 0) {
                // 全量消耗 Token 型技能（如 MuOhshimaSkill54）需在全部效果结算后清零施法者 Token，确保 *_BY_TOKEN 读取消耗前层数。
                st.setToken(memberIndex, 0);
            }
            st.setSkillCastCount(memberIndex, skillIndex, st.skillCastCount(memberIndex, skillIndex) + 1);
            if (wasReinforced && releasesReinforcedMode) {
                st.setReinforcedMode(memberIndex, false, "");
            }
            note = skill.label();
        }

        if (actionDamage > 0.0) {
            st.setTotalDamage(st.totalDamage() + actionDamage);
            st.setMaxSingleDamage(Math.max(st.maxSingleDamage(), actionDamage));
            // 后排基础追击（1% / 5% 武器克制链）：仅乐观模式、前排主动攻击且同步 1000% 后排行动未解锁时触发。
            if (choice.skillId() != -1
                    && ctx.probabilisticMode() == com.hbr.planner.simulator.ProbabilisticMode.OPTIMISTIC
                    && !st.synchroBacklineActionUnlocked()
                    && isFront(ctx, st, memberIndex)) {
                double pursuitDamage = tryResolveBacklinePursuit(ctx, st, memberIndex, log);
                if (pursuitDamage > 0.0) {
                    actionDamage += pursuitDamage;
                    st.setTotalDamage(st.totalDamage() + pursuitDamage);
                }
            }
        }
        applySynchroActionGain(
                ctx,
                st,
                memberIndex,
                choice.skillId() == -1 && !st.divineMightMode(memberIndex),
                synchroEligibleHits,
                log);
        applyElementTranscendenceActionGain(ctx, st, memberIndex, log);
        ActionLog actionLog = new ActionLog(
                memberIndex,
                choice.skillId(),
                choice.targetIndex(),
                actionDamage,
                st.enemyDp() - dpBefore,
                st.enemyHp() - hpBefore,
                st.breakRate(),
                st.odGauge() - odBefore,
                spBefore,
                st.sp(memberIndex),
                note);
        log.add(actionLog);
        return new ActionOutcome(
                true, "", actionLog, actionDamage, dpBrokenAny, enemyDefeatedAny, dpBrokenCount, actionExecutions);
    }

    /** 检查并消费成员身上的白虎攻击技能双动状态。 */
    private static boolean consumeDoubleActionAttackStatus(MutableBattleState st, int memberIndex) {
        boolean found = false;
        for (int i = st.statusCount() - 1; i >= 0; i--) {
            if (st.statusTarget(i) == memberIndex
                    && st.statusId(i) == DefaultEffectApplier.DOUBLE_ACTION_ATTACK_STATUS_ID) {
                st.removeStatus(i);
                found = true;
            }
        }
        return found;
    }

    /**
     * 结算 P5R 总攻击：对全部存活未击败敌方槽位施加不受我方 Buff 影响的贯通暴击攻击，
     * 并在每次结算后固定增加 100% 破坏率（受破坏率上限约束且不向下截断）。
     */
    public double resolveAllOutAttack(
            BattleContext ctx,
            MutableBattleState st,
            int actorIndex,
            List<TurnLogEntry> log) {
        PartyMember actor = ctx.party().get(actorIndex);
        ModifierSnapshot mods = ModifierSnapshot.empty();
        String weaponKey = normalizedElement(actor.weaponType());
        String elementKey = firstElement(nonEmpty(actor.element()));
        List<String> actorElements = nonEmpty(actor.element());
        double totalDamage = 0.0;

        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (!st.enemyAlive(slot)) {
                continue;
            }
            EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(slot));
            if (EnemyBarController.isEnemyDefeated(enemySetup, st, slot)) {
                continue;
            }
            Map<String, Double> weakBonus = enemySetup.resistances().elementWeaknessBonus();
            double rawWeaponWeak = weakBonusValue(weakBonus, weaponKey);
            double rawElementWeak = elementKey.isEmpty() ? 0.0 : weakBonusValue(weakBonus, elementKey);
            double effWeaponWeak = Math.max(0.0, rawWeaponWeak);
            double effElementWeak = Math.max(0.0, rawElementWeak);
            EnemyBarController.ShieldMitigation shield =
                    EnemyBarController.evaluateElementShield(enemySetup, st, slot, List.of(), true);
            AttackBaseDamage baseDamage = calculateBaseDamage(
                    ctx,
                    st,
                    enemySetup,
                    actor,
                    DamageCalculator.spModelMaxPower(0.0, false),
                    1,
                    DamageCalculator.spModelBaseDiff(0.0),
                    weightedStat(ctx, st, actor, null),
                    effWeaponWeak,
                    effElementWeak,
                    actorElements,
                    mods,
                    shield,
                    1.0,
                    1.0,
                    odMultiplier(ctx, st),
                    mods.tokenMultiplier(),
                    true,
                    true,
                    2.0);
            AttackPartOutcome outcome = resolveAttack(
                    ctx,
                    st,
                    actor,
                    SINGLE_HIT_RATIO,
                    baseDamage.dpDamage(),
                    baseDamage.hpDamage(),
                    0.0,
                    mods,
                    false,
                    slot,
                    enemySetup,
                    true,
                    null,
                    false,
                    baseDamage.resist());

            double currentBr = st.enemyBreakRate(slot);
            double cap = st.maxBreakRateOverride() > 0.0
                    ? st.maxBreakRateOverride()
                    : enemySetup.maxBreakRate();
            double nextBr = cap > 0.0
                    ? Math.min(currentBr + 1.0, Math.max(cap, currentBr))
                    : currentBr + 1.0;
            st.setEnemyBreakRate(slot, nextBr);

            totalDamage += outcome.damage();
            st.setTotalDamage(st.totalDamage() + outcome.damage());
            if (outcome.dpBroken()) {
                st.incrementBreakHitCount(actorIndex);
            }
        }
        if (totalDamage > 0.0) {
            st.setMaxSingleDamage(Math.max(st.maxSingleDamage(), totalDamage));
        }
        return totalDamage;
    }

    /**
     * 结算山胁·波昂·伊瓦尔（BIYamawaki08）被动「魔界騎兵啟動」（Alt 按钮 / BIYamawakiSkill55b 46003117）：
     * 对全部存活未击败敌方槽位施加 1 回合 {@code FearOfDevil}（跳过敌方回合行动），
     * 并执行独立 6-hit 无属性斩击贯通暴击全体攻击（不叠加角色主动连击/加攻/DRIVE 耳环）。
     */
    public double resolveMachinaDemonAttack(
            BattleContext ctx,
            MutableBattleState st,
            int actorIndex,
            List<TurnLogEntry> log) {
        PartyMember actor = ctx.party().get(actorIndex);
        double totalDamage = 0.0;
        double refStat = weightedStat(ctx, st, actor, MACHINA_DEMON_STAT_WEIGHTS);

        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (!st.enemyAlive(slot)) {
                continue;
            }
            EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(slot));
            if (EnemyBarController.isEnemyDefeated(enemySetup, st, slot)) {
                continue;
            }
            int slotTargetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
            // 前置施加魔王恐惧（FearOfDevil，forced_one=true，持续至敌方回合结束），使该槽位跳过下一次敌方行动。
            int existingFearIdx = -1;
            for (int i = 0; i < st.statusCount(); i++) {
                if (st.statusTarget(i) == slotTargetIndex && st.statusId(i) == FEAR_OF_DEVIL_STATUS_ID) {
                    existingFearIdx = i;
                    break;
                }
            }
            if (existingFearIdx >= 0) {
                st.updateStatus(existingFearIdx, 1.0, Math.max(st.statusRemaining(existingFearIdx), 1));
            } else {
                st.addStatus(
                        FEAR_OF_DEVIL_STATUS_ID,
                        1.0,
                        1,
                        actorIndex,
                        slotTargetIndex,
                        false,
                        EffectExitCond.ENEMY_TURN_END);
            }

            AttackProfile profile = new AttackProfile(
                    -1,
                    "Slash",
                    List.of(),
                    MACHINA_DEMON_HIT_RATIOS.length,
                    false,
                    slotTargetIndex);
            ModifierSnapshot rawMods = modifiersFor(ctx, st, actorIndex, profile);
            // 独立 Alt 指令仅继承敌方减益、弱点与承伤上限，不叠加角色主动加攻/连击/OD 上升。
            ModifierSnapshot altMods = new ModifierSnapshot(
                    List.of(),
                    0.0,
                    rawMods.debuffs(),
                    rawMods.passiveDef(),
                    rawMods.weaknesses(),
                    rawMods.critDamage(),
                    true,
                    rawMods.critRateBonus(),
                    0,
                    0,
                    0,
                    0,
                    false,
                    false,
                    0.0,
                    1.0,
                    1.0,
                    0.0,
                    0.0,
                    null,
                    0.0,
                    0.0,
                    1.0,
                    "",
                    rawMods.takenDamageLimit());

            double weaponWeak = weakBonusValue(enemySetup.resistances().elementWeaknessBonus(), "slash");
            double effWeaponWeak = Math.max(0.0, weaponWeak);
            EnemyBarController.ShieldMitigation shield = EnemyBarController.evaluateElementShield(
                    enemySetup, st, slot, List.of(), false);
            AttackBaseDamage baseDamage = calculateBaseDamage(
                    ctx,
                    st,
                    enemySetup,
                    actor,
                    MACHINA_DEMON_MAX_POWER,
                    1,
                    MACHINA_DEMON_DIFF_FOR_MAX,
                    refStat,
                    effWeaponWeak,
                    0.0,
                    List.of(),
                    altMods,
                    shield,
                    1.0,
                    1.0,
                    odMultiplier(ctx, st),
                    1.0,
                    true,
                    true,
                    MACHINA_DEMON_WEAKNESS_FLOOR);
            AttackPartOutcome outcome = resolveAttack(
                    ctx,
                    st,
                    actor,
                    MACHINA_DEMON_HIT_RATIOS,
                    baseDamage.dpDamage(),
                    baseDamage.hpDamage(),
                    MACHINA_DEMON_DR,
                    altMods,
                    false,
                    slot,
                    enemySetup,
                    false,
                    null,
                    true,
                    baseDamage.resist());
            recordLimitCrashIfTriggered(st, actorIndex, outcome, log);
            accumulateEnemyInscription(ctx, st, slot, AttackVariant.PENETRATION_CRITICAL, outcome);
            totalDamage += outcome.damage();
            st.setTotalDamage(st.totalDamage() + outcome.damage());
            if (outcome.dpBroken()) {
                st.incrementBreakHitCount(actorIndex);
            }
        }
        if (totalDamage > 0.0) {
            st.setMaxSingleDamage(Math.max(st.maxSingleDamage(), totalDamage));
        }
        return totalDamage;
    }

    /**
     * 查询成员指定基础技能的运行时形态覆盖：优先匹配已装备技能，再匹配基础技能前后置/攻击部件的分支（递归一层）。
     */
    public static CompiledSkill resolveRuntimeSkillOverride(
            PartyMember member,
            CompiledSkill baseSkill,
            int memberIndex,
            MutableBattleState st) {
        if (baseSkill == null || st.skillFormOverrideCount() == 0) {
            return baseSkill;
        }
        int overrideId = st.skillFormOverride(memberIndex, baseSkill.id());
        if (overrideId <= 0 || overrideId == baseSkill.id()) {
            return baseSkill;
        }
        List<SkillLoadout> skills = member.skills();
        for (int i = 0; i < skills.size(); i++) {
            SkillLoadout loadout = skills.get(i);
            if (loadout != null && loadout.skill() != null && loadout.skill().id() == overrideId) {
                return loadout.skill();
            }
        }
        CompiledSkill found = findBranchSkillById(baseSkill.preEffects(), overrideId, true);
        if (found == null) {
            found = findBranchSkillById(baseSkill.postEffects(), overrideId, true);
        }
        if (found == null) {
            found = findBranchSkillById(baseSkill.attackParts(), overrideId, true);
        }
        return found != null ? found : baseSkill;
    }

    private static CompiledSkill findBranchSkillById(
            List<CompiledSkillPart> parts, int targetId, boolean recurseOneLevel) {
        if (parts == null || parts.isEmpty()) {
            return null;
        }
        for (int partIdx = 0; partIdx < parts.size(); partIdx++) {
            CompiledSkillPart part = parts.get(partIdx);
            if (part == null) {
                continue;
            }
            List<CompiledSkill> partBranches = part.branches();
            for (int branchIdx = 0; branchIdx < partBranches.size(); branchIdx++) {
                CompiledSkill branch = partBranches.get(branchIdx);
                if (branch == null) {
                    continue;
                }
                if (branch.id() == targetId) {
                    return branch;
                }
                if (recurseOneLevel) {
                    CompiledSkill nested = findBranchSkillById(branch.preEffects(), targetId, false);
                    if (nested == null) {
                        nested = findBranchSkillById(branch.postEffects(), targetId, false);
                    }
                    if (nested == null) {
                        nested = findBranchSkillById(branch.attackParts(), targetId, false);
                    }
                    if (nested != null) {
                        return nested;
                    }
                }
            }
        }
        return null;
    }

    private static TargetType resolveAttackTargetType(
            CompiledSkill attackSkill,
            List<CompiledSkillPart> attackParts) {
        for (int i = 0; i < attackParts.size(); i++) {
            CompiledSkillPart part = attackParts.get(i);
            if (part != null && part.targetType() == TargetType.ALL) {
                return TargetType.ALL;
            }
        }
        if (attackSkill != null && attackSkill.targetType() == TargetType.ALL) {
            return TargetType.ALL;
        }
        return TargetType.SINGLE;
    }

    // 单槽位不可变列表缓存，避免单敌场景每次解析都分配 List。
    private static final List<Integer> SINGLE_SLOT_0 = List.of(0);
    private static final List<Integer> SINGLE_SLOT_1 = List.of(1);
    private static final List<Integer> SINGLE_SLOT_2 = List.of(2);

    private static List<Integer> singleSlotList(int slot) {
        return switch (slot) {
            case 0 -> SINGLE_SLOT_0;
            case 1 -> SINGLE_SLOT_1;
            case 2 -> SINGLE_SLOT_2;
            default -> List.of(slot);
        };
    }

    private static List<Integer> resolveEnemyTargetSlots(
            MutableBattleState st,
            TargetType targetType,
            int requestedTargetIndex) {
        if (targetType == TargetType.ALL) {
            boolean alive0 = st.enemyAlive(0);
            boolean alive1 = st.enemyAlive(1);
            boolean alive2 = st.enemyAlive(2);
            if (!alive1 && !alive2) {
                return SINGLE_SLOT_0;
            }
            if (!alive0 && alive1 && !alive2) {
                return SINGLE_SLOT_1;
            }
            if (!alive0 && !alive1) {
                return SINGLE_SLOT_2;
            }
            List<Integer> slots = new ArrayList<>(BattleRuntimeState.MAX_ENEMY_SLOTS);
            if (alive0) {
                slots.add(0);
            }
            if (alive1) {
                slots.add(1);
            }
            if (alive2) {
                slots.add(2);
            }
            return slots;
        }
        if (BattleRuntimeState.isEnemyTarget(requestedTargetIndex)) {
            int slot = BattleRuntimeState.enemySlotFromTargetIndex(requestedTargetIndex);
            if (st.enemyAlive(slot)) {
                return singleSlotList(slot);
            }
        }
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (st.enemyAlive(slot)) {
                return singleSlotList(slot);
            }
        }
        return SINGLE_SLOT_0;
    }

    private AttackPartOutcome resolveAttackPart(
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            int memberIndex,
            CompiledSkill skill,
            CompiledSkillPart part,
            AttackProfile profile,
            ModifierSnapshot mods,
            EnemyBarController.ShieldMitigation shield,
            double[] powerRatios,
            int effectiveCost,
            int skillLevelOverride,
            boolean forceOneDamagePerHit,
            int enemySlot,
            EnemySetup enemySetup) {
        AttackVariant variant = variantOf(part);
        double dpMultiplier = part.multipliers() == null ? 1.0 : part.multipliers().dp();
        double hpMultiplier = part.multipliers() == null ? 1.0 : part.multipliers().hp();
        double skillDr = part.multipliers() == null ? 1.0 : part.multipliers().dr();
        if (variant == AttackVariant.INSCRIPTION_ATTACK) {
            return resolveInscriptionRelease(
                    ctx,
                    st,
                    member,
                    part,
                    mods,
                    powerRatios,
                    dpMultiplier,
                    hpMultiplier,
                    forceOneDamagePerHit,
                    enemySlot,
                    enemySetup);
        }
        if (st.divineMightMode(memberIndex) && isDivineMightHpBonusEligible(variant)) {
            // 神威状态下非固定/比例/刻印攻击享受 [対HP+20%]。
            hpMultiplier += 0.2;
        }
        double maxPower = attackMaxPower(part, effectiveCost, skill.targetType() == TargetType.ALL);
        double baseDiff = part.diffForMax() > 0
                ? part.diffForMax()
                : DamageCalculator.spModelBaseDiff(effectiveCost);
        double weighted = weightedStat(ctx, st, member, part.statWeights());
        double weaponWeak = weakBonusValue(enemySetup.resistances().elementWeaknessBonus(),
                normalizedElement(profile.weaponType()));
        boolean isPenCrit = variant == AttackVariant.PENETRATION_CRITICAL;
        boolean reinforcedActive = st.reinforcedMode(memberIndex)
                && !st.reinforcedElement(memberIndex).isBlank();
        List<String> partElements;
        double elementWeak;
        if (reinforcedActive) {
            List<String> base = part.elements().isEmpty() ? profile.elements() : part.elements();
            partElements = mergeDistinct(base, st.reinforcedElement(memberIndex));
            // 敌方全属性抗性时也应保留最大的负值，不能钳制到 0.0。
            boolean saw = false;
            double best = Double.NEGATIVE_INFINITY;
            for (String candidate : partElements) {
                String key = normalizedElement(candidate);
                if (key.isEmpty()) {
                    continue;
                }
                double val = weakBonusValue(enemySetup.resistances().elementWeaknessBonus(), key);
                best = !saw ? val : Math.max(best, val);
                saw = true;
            }
            elementWeak = saw ? best : 0.0;
        } else {
            String element = part.elements().isEmpty()
                    ? firstElement(profile.elements())
                    : normalizedElement(part.elements().getFirst());
            elementWeak = element.isEmpty()
                    ? 0.0
                    : weakBonusValue(enemySetup.resistances().elementWeaknessBonus(), element);
            partElements = element.isEmpty() ? profile.elements() : List.of(element);
        }
        double effWeaponWeak = isPenCrit ? Math.max(0.0, weaponWeak) : weaponWeak;
        double effElementWeak = isPenCrit ? Math.max(0.0, elementWeak) : elementWeak;
        double tokenMultiplier = mods.tokenMultiplier();
        if (variant == AttackVariant.BY_TOKEN) {
            double perToken = firstPositiveValue(part, 0.16);
            tokenMultiplier = mods.tokenMultiplier() * (1.0 + Math.max(0, st.token(memberIndex)) * perToken);
        }
        double penFloor = isPenCrit ? firstPositiveValue(part, 2.0) : 0.0;
        double odMul = odMultiplier(ctx, st);
        int level = Math.max(1, skillLevelOverride > 0 ? skillLevelOverride : skillLevel(ctx, memberIndex, skill));
        AttackBaseDamage baseDamage = calculateBaseDamage(
                ctx,
                st,
                enemySetup,
                member,
                maxPower,
                level,
                baseDiff,
                weighted,
                effWeaponWeak,
                effElementWeak,
                partElements,
                mods,
                shield,
                dpMultiplier,
                hpMultiplier,
                odMul,
                tokenMultiplier,
                mods.forceCrit() || isPenCrit,
                isPenCrit,
                penFloor);
        boolean elementBurstHit = st.elementTranscendenceBurstActive()
                && ctx.isElementTranscendenceMember(memberIndex)
                && ctx.elementTranscendence().elementMask() != 0
                && (StatusCatalog.elementMaskFromNames(partElements) & ctx.elementTranscendence().elementMask()) != 0;
        return resolveAttack(
                ctx,
                st,
                member,
                powerRatios,
                baseDamage.dpDamage(),
                baseDamage.hpDamage(),
                skillDr,
                mods,
                forceOneDamagePerHit,
                enemySlot,
                enemySetup,
                false,
                null,
                false,
                baseDamage.resist(),
                elementBurstHit);
    }

    /** 结算刻印解放：按累计伤害与累计命中数分摊输出，结算后清除刻印与累计值。 */
    private AttackPartOutcome resolveInscriptionRelease(
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            CompiledSkillPart part,
            ModifierSnapshot mods,
            double[] powerRatios,
            double dpMultiplier,
            double hpMultiplier,
            boolean forceOneDamagePerHit,
            int enemySlot,
            EnemySetup enemySetup) {
        double accDmg = st.enemyInscriptionDamage(enemySlot);
        double refParam = weightedStat(ctx, st, member, part.statWeights());
        int effectiveBorder = enemySetup.paramBorder() + st.paramBorderBonus();
        if (accDmg <= 0.0 || (effectiveBorder - refParam) >= 1000.0) {
            clearEnemyInscription(ctx, st, enemySlot);
            return new AttackPartOutcome(0.0, false, false, 0, 0.0);
        }
        EnemyBarController.ShieldMitigation inscriptionShield =
                EnemyBarController.evaluateElementShield(enemySetup, st, enemySlot, List.of(), true);
        double dpBase = EnemyBarController.applyShieldCap(accDmg * dpMultiplier, inscriptionShield);
        double hpBase = EnemyBarController.applyShieldCap(accDmg * hpMultiplier, inscriptionShield);
        double[] ratios = powerRatios;
        int accHits = st.enemyInscriptionHits(enemySlot);
        if (accHits > powerRatios.length) {
            int hitCount = Math.min(
                    INSCRIPTION_MAX_HITS, Math.max(powerRatios.length, accHits));
            ratios = new double[hitCount];
            double ratio = 1.0 / hitCount;
            for (int index = 0; index < hitCount; index++) {
                ratios[index] = ratio;
            }
        }
        AttackPartOutcome outcome = resolveAttack(
                ctx,
                st,
                member,
                ratios,
                dpBase,
                hpBase,
                0.0,
                mods,
                forceOneDamagePerHit,
                enemySlot,
                enemySetup,
                true,
                DoubleUnaryOperator.identity());
        clearEnemyInscription(ctx, st, enemySlot);
        return outcome;
    }

    private static AttackBaseDamage calculateBaseDamage(
            BattleContext ctx,
            MutableBattleState st,
            EnemySetup enemySetup,
            PartyMember member,
            double maxPower,
            int level,
            double baseDiff,
            double weighted,
            double weaponWeak,
            double elementWeak,
            List<String> attackElements,
            ModifierSnapshot mods,
            EnemyBarController.ShieldMitigation shield,
            double dpMultiplier,
            double hpMultiplier,
            double odMul,
            double tokenMultiplier,
            boolean forceCrit,
            boolean penetrationCritical,
            double weaknessFloor) {
        int effectiveBorder = enemySetup.paramBorder() + st.paramBorderBonus();
        // 统一弱点/抵抗口径：综合武器倍率 × (1 + 元素弱点/抗性 + 减抗)，贯穿暴击按规则抬升下限。
        double weaknessTotal = DamageCalculator.calcWeaknessTotal(mods.weaknesses(), effectiveBorder);
        double rawWeaknessFactor = DamageCalculator.calcWeaknessFactor(weaponWeak, elementWeak, weaknessTotal);
        double effectiveWeaknessFactor = (penetrationCritical && weaknessFloor > 0.0)
                ? Math.max(rawWeaknessFactor, weaknessFloor)
                : rawWeaknessFactor;
        boolean effectiveHittingWeakness = effectiveWeaknessFactor > 1.0 + 1e-9;
        boolean resist = effectiveWeaknessFactor < 1.0 - 1e-9;

        // 脆弱归入减防乘区，且仅在命中弱点时生效。
        List<DebuffSkillInput> effectiveDebuffs = mods.debuffs();
        if (effectiveHittingWeakness && !mods.fragiles().isEmpty()) {
            List<DebuffSkillInput> merged = new ArrayList<>(mods.debuffs().size() + mods.fragiles().size());
            merged.addAll(mods.debuffs());
            merged.addAll(mods.fragiles());
            effectiveDebuffs = merged;
        }

        // 心眼、充能、场地均并入加攻乘区累加，不再作为独立乘区连乘。
        double mindEyeAtkBonus = (mods.mindEye() && effectiveHittingWeakness && mods.mindEyeBonus() > 0.0)
                ? mods.mindEyeBonus()
                : 0.0;
        double chargeAtkBonus = (mods.charged() && mods.chargeBonus() > 0.0)
                ? mods.chargeBonus()
                : 0.0;
        double zoneAtkBonus = (mods.zoneMultiplier() > 1.0 && zoneMatchesElements(mods.zoneElement(), attackElements))
                ? (mods.zoneMultiplier() - 1.0) * 100.0
                : 0.0;
        double effectivePassiveAtk = mods.passiveAtk() + mindEyeAtkBonus + chargeAtkBonus + zoneAtkBonus;

        // 敌方白值减益与暴击 -50 防御值取大（calcSkillPower 在 forceCrit=true 时内部会再 +50）。
        double enemyWhiteDebuff = Math.max(0.0, mods.enemyWhiteDebuff());
        double effectiveSkillBorder = forceCrit
                ? effectiveBorder - Math.max(0.0, enemyWhiteDebuff - 50.0)
                : effectiveBorder - enemyWhiteDebuff;

        // 直接计算税前伤害与弱点倍率（本方法随后在总伤阶段统一做衰减），避免构造 DamageInput/DamageResult 与无用的衰减 BigDecimal 舍入。
        DamageCalculator.SinglePreAttenuation damage = DamageCalculator.calculateSinglePreAttenuation(
                new SkillInput(
                        maxPower,
                        level,
                        baseDiff,
                        weighted,
                        mods.whiteBonus(),
                        effectiveSkillBorder,
                        forceCrit,
                        member.orbEnhancement().skillDamageOrb(),
                        1.0,
                        tokenMultiplier,
                        mods.specialMultiplier()),
                mods.buffs(),
                effectivePassiveAtk,
                member.equipment(),
                effectiveDebuffs,
                mods.passiveDef(),
                mods.weaknesses(),
                weaponWeak,
                elementWeak,
                mods.critDamage(),
                1.0,
                1.0,
                odMul,
                1.0);
        double adjustedBase = damage.preAttenuation() * mods.outgoingDamageMultiplier();
        if (penetrationCritical
                && damage.weaknessFactor() > 0.0
                && damage.weaknessFactor() < weaknessFloor) {
            // 贯穿暴击的弱点倍率下限：低于下限时抬升到下限。
            adjustedBase *= weaknessFloor / damage.weaknessFactor();
        }
        double dpDamage = EnemyBarController.applyShieldCap(adjustedBase * dpMultiplier, shield);
        double hpDamage = EnemyBarController.applyShieldCap(adjustedBase * hpMultiplier, shield);
        return new AttackBaseDamage(dpDamage, hpDamage, resist);
    }

    private static boolean zoneMatchesElements(String zoneElement, List<String> attackElements) {
        if (zoneElement == null || zoneElement.isBlank()) {
            return true;
        }
        if (attackElements == null || attackElements.isEmpty()) {
            return false;
        }
        for (int i = 0; i < attackElements.size(); i++) {
            String element = attackElements.get(i);
            if (element != null && zoneElement.equalsIgnoreCase(element)) {
                return true;
            }
        }
        return false;
    }

    private AttackPartOutcome resolveAttack(
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            double[] ratios,
            double dpBaseDamage,
            double hpBaseDamage,
            double skillDr,
            ModifierSnapshot mods,
            boolean forceOneDamagePerHit,
            int enemySlot,
            EnemySetup enemy,
            boolean ignoreBreakRate,
            DoubleUnaryOperator customAttenuation) {
        return resolveAttack(
                ctx, st, member, ratios, dpBaseDamage, hpBaseDamage, skillDr, mods,
                forceOneDamagePerHit, enemySlot, enemy, ignoreBreakRate, customAttenuation, false);
    }

    private AttackPartOutcome resolveAttack(
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            double[] ratios,
            double dpBaseDamage,
            double hpBaseDamage,
            double skillDr,
            ModifierSnapshot mods,
            boolean forceOneDamagePerHit,
            int enemySlot,
            EnemySetup enemy,
            boolean ignoreBreakRate,
            DoubleUnaryOperator customAttenuation,
            boolean ignoreEquipmentOdEarring) {
        return resolveAttack(
                ctx, st, member, ratios, dpBaseDamage, hpBaseDamage, skillDr, mods,
                forceOneDamagePerHit, enemySlot, enemy, ignoreBreakRate, customAttenuation,
                ignoreEquipmentOdEarring, false);
    }

    private AttackPartOutcome resolveAttack(
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            double[] ratios,
            double dpBaseDamage,
            double hpBaseDamage,
            double skillDr,
            ModifierSnapshot mods,
            boolean forceOneDamagePerHit,
            int enemySlot,
            EnemySetup enemy,
            boolean ignoreBreakRate,
            DoubleUnaryOperator customAttenuation,
            boolean ignoreEquipmentOdEarring,
            boolean resist) {
        return resolveAttack(
                ctx, st, member, ratios, dpBaseDamage, hpBaseDamage, skillDr, mods,
                forceOneDamagePerHit, enemySlot, enemy, ignoreBreakRate, customAttenuation,
                ignoreEquipmentOdEarring, resist, false);
    }

    private AttackPartOutcome resolveAttack(
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            double[] ratios,
            double dpBaseDamage,
            double hpBaseDamage,
            double skillDr,
            ModifierSnapshot mods,
            boolean forceOneDamagePerHit,
            int enemySlot,
            EnemySetup enemy,
            boolean ignoreBreakRate,
            DoubleUnaryOperator customAttenuation,
            boolean ignoreEquipmentOdEarring,
            boolean resist,
            boolean elementTranscendenceAttackBurst) {
        int enemyTargetIndex = BattleRuntimeState.targetIndexForEnemySlot(enemySlot);
        double baseMaxBreakRate = enemy.maxBreakRate();
        double effectiveMaxBreakRate = st.maxBreakRateOverride() > 0.0
                ? st.maxBreakRateOverride()
                : baseMaxBreakRate;
        if (baseMaxBreakRate > 0.0) {
            // 强击破与超倒下（仅敌人倒下回合内生效）可叠加。
            double activeSuperBreak = Math.max(0.0, mods.superBreakBonus());
            double activeSuperDown = st.enemyBreakDownTurn(enemySlot) > 0
                    ? Math.max(0.0, mods.superDownBonus())
                    : 0.0;
            double statusCap = baseMaxBreakRate + activeSuperBreak + activeSuperDown;
            effectiveMaxBreakRate = Math.max(effectiveMaxBreakRate, statusCap);
        }
        if (baseMaxBreakRate > 0.0 && elementTranscendenceAttackBurst) {
            // 元素超越爆裂的破坏率上限提升（+300%）仅在符合属性风格使用对应元素攻击时触发，与强击破/超倒下上限互斥不叠加。
            effectiveMaxBreakRate = Math.max(
                    effectiveMaxBreakRate,
                    baseMaxBreakRate + ElementTranscendenceConfig.BURST_BREAK_RATE_CAP_BONUS);
        }
        if (baseMaxBreakRate > 0.0
                && ctx.isSynchroMember(member.index())
                && st.synchroBurstActive()) {
            // 部队同步爆裂的破坏率上限提升（+300%）与强击破/超倒下/元素超越爆裂互斥不叠加，二者取较高值。
            effectiveMaxBreakRate = Math.max(
                    effectiveMaxBreakRate,
                    baseMaxBreakRate + SynchroConfig.BURST_BREAK_RATE_CAP_BONUS);
        }
        if (effectiveMaxBreakRate > 0.0) {
            // 非同步成员攻击时不得将已被爆裂状态抬高的破坏率向下截断。
            effectiveMaxBreakRate = Math.max(effectiveMaxBreakRate, st.enemyBreakRate(enemySlot));
        }
        double currentDp = st.enemyDp(enemySlot);
        double currentHp = st.enemyHp(enemySlot);
        // 直接走汇总快路径：不分配 AttackHitResolveInput/逐 Hit 明细/权重数组，也不二次克隆 ratios 或装箱 Double。
        AttackHitResolver.AttackHitSummary hitResult = AttackHitResolver.resolveSummary(
                ratios,
                ignoreBreakRate ? 0 : mods.superChain(),
                ignoreBreakRate ? 0 : mods.bigChain(),
                ignoreBreakRate ? 0 : mods.midChain(),
                ignoreBreakRate ? 0 : mods.smallChain(),
                dpBaseDamage,
                hpBaseDamage,
                currentDp,
                currentHp,
                ignoreBreakRate ? 1.0 : st.enemyBreakRate(enemySlot),
                effectiveMaxBreakRate,
                enemy.destructionRatePerHit(),
                ignoreBreakRate ? 0.0 : skillDr,
                !ignoreBreakRate && member.equipment().hpEarring(),
                !ignoreBreakRate && member.equipment().breakNecklace(),
                ignoreBreakRate ? 0.0 : mods.breakRateBonus(),
                ignoreBreakRate ? 0.0 : mods.enemyDrResist(),
                new AttackOdParams(
                        0.0,
                        1,
                        ignoreEquipmentOdEarring ? 0.0 : member.equipment().odEarringPercent(),
                        resolveOdRatePercent(enemy.odRate()) * ctx.effectiveHitOdScale(st.odGauge()),
                        mods.odRiseBonus(),
                        0.0,
                        resist),
                customAttenuation != null ? customAttenuation : attenuationFunction(ctx),
                forceOneDamagePerHit);
        st.setOdGauge(st.odGauge() + hitResult.totalOdPercent());
        if (!ignoreBreakRate) {
            st.setEnemyBreakRate(enemySlot, hitResult.finalBreakRate());
        }
        double limit = mods.takenDamageLimit();
        double finalDamage = hitResult.totalPostAttenuationDamage();
        double remainingDp = hitResult.remainingDp();
        double remainingHp = hitResult.remainingHp();
        boolean dpBroken = hitResult.dpBroken();
        double limitCrashedCap = 0.0;
        if (limit > 0.0 && finalDamage >= limit) {
            finalDamage = limit;
            limitCrashedCap = limit;
            double dpLoss = Math.min(currentDp, Math.min(limit, Math.max(0.0, currentDp - remainingDp)));
            double hpBudget = Math.max(0.0, limit - dpLoss);
            double hpLoss = Math.min(currentHp, Math.min(hpBudget, Math.max(0.0, currentHp - remainingHp)));
            remainingDp = Math.max(0.0, currentDp - dpLoss);
            remainingHp = Math.max(0.0, currentHp - hpLoss);
            dpBroken = currentDp > 0.0 && remainingDp <= 0.0;
            consumeTakenDamageLimit(ctx, st, enemyTargetIndex);
        }
        EnemyBarController.BarTransition transition = EnemyBarController.applyPostAttackBars(
                enemy,
                st,
                enemySlot,
                remainingDp,
                remainingHp,
                dpBroken);
        return new AttackPartOutcome(
                finalDamage,
                transition.dpBroken(),
                transition.enemyDefeated(),
                hitResult.hitCount(),
                limitCrashedCap);
    }

    private static void recordLimitCrashIfTriggered(
            MutableBattleState st,
            int memberIndex,
            AttackPartOutcome outcome,
            List<TurnLogEntry> log) {
        if (outcome.limitCrashedCap() > 0.0 && log != null) {
            log.add(new TurnEventLog(
                    "LIMIT_CRASH",
                    st.turn(),
                    st.subTurn(),
                    st.turnKind(),
                    "LIMIT CRASH! 成员 " + memberIndex
                            + " 触发敌方承伤上限 " + Math.round(outcome.limitCrashedCap())
                            + "，消耗 1 层承伤上限"));
        }
    }

    private static int findSkillIndex(PartyMember member, int skillId) {
        for (int index = 0; index < member.skills().size(); index++) {
            if (member.skills().get(index).skill().id() == skillId) {
                return index;
            }
        }
        return -1;
    }

    /** 判断成员是否因满同步率后排解锁而获准从后排行动。 */
    public static boolean canActFromBackline(BattleContext ctx, MutableBattleState st, int memberIndex) {
        return ctx.isSynchroMember(memberIndex)
                && st.synchroBacklineActionUnlocked()
                && st.synchroGauge() >= SynchroConfig.MAX_GAUGE - 1e-9;
    }

    private static boolean isFront(BattleContext ctx, MutableBattleState st, int memberIndex) {
        int limit = Math.min(BattleRuntimeState.FRONT_SLOTS, Math.min(BattleRuntimeState.PARTY_SLOTS, ctx.partySize()));
        for (int position = 0; position < limit; position++) {
            if (st.order(position) == memberIndex) {
                return true;
            }
        }
        return false;
    }

    private static int effectiveCostForSkill(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            CompiledSkill skill,
            CompiledSkill branch) {
        boolean regularSpSkill = skill.consumeType() == ConsumeType.SP && !isSpAllConsume(skill, branch);
        if (regularSpSkill) {
            if (st.ogreMode(memberIndex)) {
                return 0;
            }
            if (st.reinforcedMode(memberIndex)) {
                return 0;
            }
            CompiledSkill attackSkill = (branch != null && !branch.attackParts().isEmpty())
                    ? branch
                    : skill;
            if (st.divineMightMode(memberIndex)
                    && !filterEnemyAttackParts(attackSkill.attackParts()).isEmpty()) {
                return 0;
            }
        }
        CostModifierIr modifier = (skill.costModifier() == null && branch != null && branch.costModifier() != null)
                ? branch.costModifier()
                : skill.costModifier();
        int baseCost = effectiveCost(ctx, st, memberIndex, skill, modifier);
        if (regularSpSkill) {
            int reduction = ctx.isSynchroMember(memberIndex) ? SynchroConfig.SP_COST_REDUCTION : 0;
            reduction += spCostReductionFromStatuses(ctx, st, memberIndex);
            return Math.max(0, baseCost - reduction);
        }
        return baseCost;
    }

    /**
     * 汇总成员当前状态池中的 SP 减耗量（含 SpecialStatus.HymnBlessing 与 SpecialStatus.ReduceSp）。
     * 当 100250804（HymnBlessing_ReduceSp02）已向状态池写入 ReduceSp>=3 时，不再重复累加 HymnBlessing 兜底减耗。
     */
    private static int spCostReductionFromStatuses(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex) {
        int reduceSpTotal = 0;
        int maxReduceSp = 0;
        int hymnBlessingReduction = 0;
        StatusCatalog catalog = ctx.statusCatalog();
        int count = st.statusCount();
        for (int i = 0; i < count; i++) {
            if (st.statusTarget(i) != memberIndex) {
                continue;
            }
            int statusId = st.statusId(i);
            SpecialStatusIr ir = catalog.rawById(statusId);
            String type = ir == null ? null : ir.type();
            if (statusId == HYMN_BLESSING_STATUS_ID || "HymnBlessing".equals(type)) {
                int val = (int) Math.round(st.statusValue(i));
                hymnBlessingReduction = Math.max(
                        hymnBlessingReduction, val > 0 ? val : HYMN_BLESSING_DEFAULT_SP_REDUCTION);
            } else if (statusId == REDUCE_SP_STATUS_ID || "ReduceSp".equals(type)) {
                int val = (int) Math.round(st.statusValue(i));
                if (val > 0) {
                    reduceSpTotal += val;
                    maxReduceSp = Math.max(maxReduceSp, val);
                }
            }
        }
        if (hymnBlessingReduction > 0 && maxReduceSp < hymnBlessingReduction) {
            return reduceSpTotal + hymnBlessingReduction;
        }
        return reduceSpTotal;
    }

    /** 施放常规 SP 技能后，递减成员身上的按次/单次生效 ReduceSp 状态层数。 */
    private static void consumeCountBasedSpCostReductionStatuses(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex) {
        StatusCatalog catalog = ctx.statusCatalog();
        int countExitOrdinal = EffectExitCond.COUNT.ordinal();
        int oneShotExitOrdinal = EffectExitCond.ONE_SHOT.ordinal();
        for (int i = st.statusCount() - 1; i >= 0; i--) {
            if (st.statusTarget(i) != memberIndex || st.statusPassive(i)) {
                continue;
            }
            int statusId = st.statusId(i);
            SpecialStatusIr ir = catalog.rawById(statusId);
            String type = ir == null ? null : ir.type();
            int exitCond = st.statusExitCond(i);
            if ((statusId == REDUCE_SP_STATUS_ID || "ReduceSp".equals(type))
                    && (exitCond == countExitOrdinal || exitCond == oneShotExitOrdinal)) {
                int next = st.statusRemaining(i) - 1;
                if (next <= 0) {
                    st.removeStatus(i);
                } else {
                    st.updateStatus(i, st.statusValue(i), next);
                }
            }
        }
    }

    /** 判断技能攻击部位是否为按 SP 全额结算（此类技能不享受沉浸/神威的 SP 免耗）。 */
    private static boolean isSpAllConsume(CompiledSkill skill, CompiledSkill branch) {
        CompiledSkill attackSkill = (branch != null && !branch.attackParts().isEmpty())
                ? branch
                : skill;
        List<CompiledSkillPart> attackParts = attackSkill.attackParts();
        for (int i = 0; i < attackParts.size(); i++) {
            CompiledSkillPart part = attackParts.get(i);
            if (part.primitive() instanceof EffectPrimitive.SkillAttack attack
                    && attack.variant() == AttackVariant.BY_SP) {
                return true;
            }
        }
        return false;
    }

    private static int effectiveCost(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            CompiledSkill skill,
            CostModifierIr modifier) {
        if (modifier != null && !modifier.overwriteCond().isBlank()) {
            try {
                boolean overwrite = DSL_EVALUATOR.evaluate(
                        modifier.overwriteCond(),
                        DslStateAdapter.toDslState(ctx, st, memberIndex));
                if (overwrite) {
                    return Math.max(0, modifier.overwriteCost());
                }
            } catch (RuntimeException ignored) {
                return Math.max(0, skill.spCost());
            }
        }
        return Math.max(0, skill.spCost());
    }

    private static List<CompiledSkillPart> filterEnemyAttackParts(List<CompiledSkillPart> parts) {
        if (parts.isEmpty()) {
            return parts;
        }
        boolean hasSelfDamage = false;
        for (int i = 0; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (part.primitive() instanceof EffectPrimitive.SkillAttack atk
                    && atk.variant() == AttackVariant.SELF_DAMAGE) {
                hasSelfDamage = true;
                break;
            }
        }
        if (!hasSelfDamage) {
            return parts;
        }
        List<CompiledSkillPart> filtered = new ArrayList<>(parts.size());
        for (int i = 0; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (part.primitive() instanceof EffectPrimitive.SkillAttack atk
                    && atk.variant() == AttackVariant.SELF_DAMAGE) {
                continue;
            }
            filtered.add(part);
        }
        return filtered;
    }

    private static CompiledSkill selectFormBranch(
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            int memberIndex,
            SkillLoadout loadout,
            CompiledSkill skill,
            String selectedElement) {
        List<CompiledSkillPart> skillPre = skill.preEffects();
        DslStateAdapter.SubjectScope scope = null;
        for (int i = 0; i < skillPre.size(); i++) {
            CompiledSkillPart part = skillPre.get(i);
            if (!(part.primitive() instanceof EffectPrimitive.SkillFormControl formControl)
                    || part.branches().isEmpty()) {
                continue;
            }
            List<CompiledSkill> branches = part.branches();
            if (branches.size() == 1) {
                return branches.getFirst();
            }
            SkillFormMode mode = formControl.mode();
            if (mode == SkillFormMode.SKILL_CONDITION) {
                scope = ensureScope(scope, ctx, st, part.cond());
                boolean matched = safeEvaluateScope(scope, memberIndex, part.cond());
                if (matched) {
                    return branches.getFirst();
                }
                return branches.size() >= 2 ? branches.get(1) : branches.getFirst();
            }
            if (mode == SkillFormMode.SKILL_SWITCH) {
                return selectSwitchBranch(
                        scope, ctx, st, member, memberIndex, loadout.level(), branches, selectedElement);
            }
            // SKILL_RANDOM / REPLACE_NORMAL_SKILL / REPLACE_PURSUIT：确定性地选取首个满足条件的分支（条件纯求值期间状态不变）。
            for (int branchIdx = 0; branchIdx < branches.size(); branchIdx++) {
                CompiledSkill branch = branches.get(branchIdx);
                scope = ensureScope(scope, ctx, st, branch.cond());
                if (safeEvaluateScope(scope, memberIndex, branch.cond())) {
                    return branch;
                }
            }
            return branches.getFirst();
        }
        return null;
    }

    private static CompiledSkill selectSwitchBranch(
            DslStateAdapter.SubjectScope scope,
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            int memberIndex,
            int skillLevel,
            List<CompiledSkill> branches,
            String selectedElement) {
        // 直接用数组收集满足条件的分支，避免多个 ArrayList 与 ListItr 分配；条件求值复用同一主体作用域。
        List<CompiledSkill> candidates = new ArrayList<>(branches.size());
        for (int i = 0; i < branches.size(); i++) {
            CompiledSkill branch = branches.get(i);
            scope = ensureScope(scope, ctx, st, branch.cond());
            if (safeEvaluateScope(scope, memberIndex, branch.cond())) {
                candidates.add(branch);
            }
        }
        if (candidates.isEmpty()) {
            candidates.addAll(branches);
        }
        List<CompiledSkill> lv10Branches = null;
        List<CompiledSkill> normalBranches = null;
        for (int i = 0; i < candidates.size(); i++) {
            CompiledSkill branch = candidates.get(i);
            if (branch.label().endsWith("_Lv10")) {
                if (lv10Branches == null) {
                    lv10Branches = new ArrayList<>(candidates.size());
                }
                lv10Branches.add(branch);
            } else {
                if (normalBranches == null) {
                    normalBranches = new ArrayList<>(candidates.size());
                }
                normalBranches.add(branch);
            }
        }
        if (skillLevel >= 10 && lv10Branches != null && !lv10Branches.isEmpty()) {
            candidates = lv10Branches;
        } else if (normalBranches != null && !normalBranches.isEmpty()) {
            candidates = normalBranches;
        }
        if (candidates.size() == 1) {
            return candidates.getFirst();
        }
        if (selectedElement != null && !selectedElement.isBlank()) {
            for (int i = 0; i < candidates.size(); i++) {
                CompiledSkill branch = candidates.get(i);
                if (branchMatchesElement(branch, selectedElement)) {
                    return branch;
                }
            }
        }
        String activeZone = st.zoneElement();
        if (activeZone != null && !activeZone.isBlank()) {
            for (int i = 0; i < candidates.size(); i++) {
                CompiledSkill branch = candidates.get(i);
                if (branchMatchesElement(branch, activeZone)) {
                    return branch;
                }
            }
        }
        CompiledSkill bestWeak = null;
        double bestWeakBonus = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < candidates.size(); i++) {
            CompiledSkill branch = candidates.get(i);
            double bonus = branchMaxWeaknessBonus(ctx, branch);
            if (bonus > bestWeakBonus) {
                bestWeakBonus = bonus;
                bestWeak = branch;
            }
        }
        if (bestWeak != null && bestWeakBonus > 0.0) {
            return bestWeak;
        }
        if (member.element() != null && !member.element().isBlank()) {
            for (int i = 0; i < candidates.size(); i++) {
                CompiledSkill branch = candidates.get(i);
                if (branchMatchesElement(branch, member.element())) {
                    return branch;
                }
            }
        }
        return candidates.getFirst();
    }

    private static boolean branchMatchesElement(CompiledSkill branch, String element) {
        List<CompiledSkillPart> attackParts = branch.attackParts();
        for (int i = 0; i < attackParts.size(); i++) {
            List<String> elements = attackParts.get(i).elements();
            for (int j = 0; j < elements.size(); j++) {
                String el = elements.get(j);
                if (el != null && el.equalsIgnoreCase(element)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static double branchMaxWeaknessBonus(BattleContext ctx, CompiledSkill branch) {
        var bonuses = ctx.enemy().resistances().elementWeaknessBonus();
        double best = 0.0;
        boolean sawElement = false;
        List<CompiledSkillPart> attackParts = branch.attackParts();
        for (int i = 0; i < attackParts.size(); i++) {
            List<String> elements = attackParts.get(i).elements();
            for (int j = 0; j < elements.size(); j++) {
                String key = normalizedElement(elements.get(j));
                if (key.isEmpty()) {
                    continue;
                }
                double value = weakBonusValue(bonuses, key);
                if (!sawElement || value > best) {
                    best = value;
                    sawElement = true;
                }
            }
        }
        return sawElement ? best : 0.0;
    }

    private static boolean safeEvaluate(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            String condition) {
        return safeEvaluate(ctx, st, memberIndex, condition, ActionDslContext.NONE);
    }

    /** 仅在条件非空且作用域尚未打开时打开主体作用域，避免无条件下额外扫描状态池。 */
    private static DslStateAdapter.SubjectScope ensureScope(
            DslStateAdapter.SubjectScope scope,
            BattleContext ctx,
            MutableBattleState st,
            String condition) {
        if (scope != null || condition == null || condition.isBlank()) {
            return scope;
        }
        return DslStateAdapter.openScope(ctx, st);
    }

    /** 基于已打开的主体作用域求值纯条件，异常与空条件语义与 safeEvaluate 完全一致。 */
    private static boolean safeEvaluateScope(
            DslStateAdapter.SubjectScope scope, int memberIndex, String condition) {
        if (condition == null || condition.isBlank()) {
            return true;
        }
        try {
            return DSL_EVALUATOR.evaluate(condition, scope.stateFor(memberIndex));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static boolean safeEvaluateScope(
            DslStateAdapter.SubjectScope scope,
            int memberIndex,
            String condition,
            ActionDslContext actionCtx) {
        if (condition == null || condition.isBlank()) {
            return true;
        }
        try {
            return DSL_EVALUATOR.evaluate(condition, scope.stateFor(memberIndex, actionCtx));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static boolean safeEvaluate(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            String condition,
            ActionDslContext actionCtx) {
        if (condition == null || condition.isBlank()) {
            return true;
        }
        try {
            return DSL_EVALUATOR.evaluate(
                    condition,
                    DslStateAdapter.toDslState(
                            ctx, st, memberIndex,
                            actionCtx == null ? ActionDslContext.NONE : actionCtx));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static boolean hasActionRestrictingStatus(
            BattleContext ctx, MutableBattleState st, int memberIndex) {
        int statusCount = st.statusCount();
        if (statusCount == 0) {
            return false;
        }
        int[] table = actionRestrictHashTable;
        if (actionRestrictCacheCatalog != ctx.statusCatalog()) {
            table = rebuildActionRestrictHashTable(ctx.statusCatalog());
        }
        int mask = table.length - 1;
        if (mask <= 0) {
            return false;
        }
        for (int index = 0; index < statusCount; index++) {
            if (st.statusTarget(index) != memberIndex) {
                continue;
            }
            int id = st.statusId(index);
            int slot = id & mask;
            int probe;
            while ((probe = table[slot]) != 0) {
                if (probe == id) {
                    return true;
                }
                slot = (slot + 1) & mask;
            }
        }
        return false;
    }

    private static int[] rebuildActionRestrictHashTable(StatusCatalog catalog) {
        List<SpecialStatusIr> all = catalog.all();
        int count = 0;
        for (SpecialStatusIr ir : all) {
            if (ir != null && ir.id() != 0 && StatusCatalog.isActionRestrictingAilmentType(ir.type())) {
                count++;
            }
        }
        int capacity = count == 0 ? 2 : Integer.highestOneBit(count * 4 - 1) << 1;
        int[] table = new int[capacity];
        int mask = capacity - 1;
        for (SpecialStatusIr ir : all) {
            if (ir != null && ir.id() != 0 && StatusCatalog.isActionRestrictingAilmentType(ir.type())) {
                int slot = ir.id() & mask;
                while (table[slot] != 0 && table[slot] != ir.id()) {
                    slot = (slot + 1) & mask;
                }
                table[slot] = ir.id();
            }
        }
        actionRestrictHashTable = table;
        actionRestrictCacheCatalog = catalog;
        return table;
    }

    /** 校验全队任一成员（含前后排）是否持有伤害值限制能力（状态 244000209 或类型 ForceOneDamageByHit）。 */
    private static boolean hasPartyForceOneDamageStatus(BattleContext ctx, MutableBattleState st) {
        StatusCatalog catalog = ctx.statusCatalog();
        for (int index = 0; index < st.statusCount(); index++) {
            int target = st.statusTarget(index);
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            int statusId = st.statusId(index);
            if (statusId == FORCE_ONE_DAMAGE_STATUS_ID) {
                return true;
            }
            SpecialStatusIr status = catalog.rawById(statusId);
            if (status != null && "ForceOneDamageByHit".equals(status.type())) {
                return true;
            }
        }
        return false;
    }

    /** 校验技能是否携带进入沉浸模式的资源槽效果，并校验重复开启与所选属性范围。 */
    private static Optional<String> validateReinforcedModeEntry(
            MutableBattleState st,
            int memberIndex,
            CompiledSkill skill,
            CompiledSkill branch,
            String selectedElement) {
        boolean enters = false;
        boolean selectedAllowed = false;
        List<CompiledSkillPart> skillPre = skill.preEffects();
        for (int i = 0; i < skillPre.size(); i++) {
            CompiledSkillPart part = skillPre.get(i);
            if (!isReinforcedModeGauge(part)) {
                continue;
            }
            enters = true;
            selectedAllowed |= containsIgnoreCase(part.elements(), selectedElement);
        }
        if (branch != null) {
            List<CompiledSkillPart> branchPre = branch.preEffects();
            for (int i = 0; i < branchPre.size(); i++) {
                CompiledSkillPart part = branchPre.get(i);
                if (!isReinforcedModeGauge(part)) {
                    continue;
                }
                enters = true;
                selectedAllowed |= containsIgnoreCase(part.elements(), selectedElement);
            }
        }
        if (!enters) {
            return Optional.empty();
        }
        if (st.reinforcedMode(memberIndex)) {
            return Optional.of("当前已处于沉浸模式，无法再次进入");
        }
        if (selectedElement != null && !selectedElement.isBlank() && !selectedAllowed) {
            return Optional.of("所选属性不在沉浸模式可选范围内: " + selectedElement);
        }
        return Optional.empty();
    }

    private static boolean isReinforcedModeGauge(CompiledSkillPart part) {
        return part.primitive() instanceof EffectPrimitive.ResourceGaugeBuff gauge
                && "ReinforcedMode".equals(gauge.gaugeKey());
    }

    /** 判断技能是否通过 IsReinforcedMode 条件分支消费沉浸状态。 */
    private static boolean consumesReinforcedMode(CompiledSkill skill) {
        List<CompiledSkillPart> preEffects = skill.preEffects();
        for (int i = 0; i < preEffects.size(); i++) {
            CompiledSkillPart part = preEffects.get(i);
            if (part.primitive() instanceof EffectPrimitive.SkillFormControl formControl
                    && formControl.mode() == SkillFormMode.SKILL_CONDITION
                    && !part.branches().isEmpty()
                    && part.cond().contains("IsReinforcedMode")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isInscriptionStatus(BattleContext ctx, int statusId) {
        if (statusId == INSCRIPTION_STATUS_ID) {
            return true;
        }
        SpecialStatusIr status = ctx.statusCatalog().rawById(statusId);
        return status != null && "Inscription".equals(status.type());
    }

    private static boolean hasEnemyInscription(BattleContext ctx, MutableBattleState st, int enemyTargetIndex) {
        if (st.statusCount() == 0) {
            return false;
        }
        int statusCount = st.statusCount();
        for (int index = 0; index < statusCount; index++) {
            if (st.statusTarget(index) != enemyTargetIndex) {
                continue;
            }
            if (st.statusId(index) == INSCRIPTION_STATUS_ID) {
                return true;
            }
        }
        List<SpecialStatusIr> definitions = ctx.statusCatalog().findByType("Inscription");
        boolean hasCustomInscription = false;
        for (SpecialStatusIr definition : definitions) {
            if (definition.id() != INSCRIPTION_STATUS_ID) {
                hasCustomInscription = true;
                break;
            }
        }
        if (!hasCustomInscription) {
            return false;
        }
        for (int index = 0; index < statusCount; index++) {
            if (st.statusTarget(index) != enemyTargetIndex) {
                continue;
            }
            int statusId = st.statusId(index);
            for (SpecialStatusIr definition : definitions) {
                if (definition.id() == statusId) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void clearEnemyInscription(BattleContext ctx, MutableBattleState st, int enemySlot) {
        int enemyTargetIndex = BattleRuntimeState.targetIndexForEnemySlot(enemySlot);
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            if (st.statusTarget(index) != enemyTargetIndex) {
                continue;
            }
            if (isInscriptionStatus(ctx, st.statusId(index))) {
                st.removeStatus(index);
            }
        }
        st.setEnemyInscriptionDamage(enemySlot, 0.0);
        st.setEnemyInscriptionHits(enemySlot, 0);
    }

    /** 合格的攻击结算完成后，把伤害与命中数累计到对应槽位的敌方刻印上。 */
    private static void accumulateEnemyInscription(
            BattleContext ctx,
            MutableBattleState st,
            int enemySlot,
            AttackVariant variant,
            AttackPartOutcome outcome) {
        if (!isInscriptionAccumulationEligible(variant)) {
            return;
        }
        int enemyTargetIndex = BattleRuntimeState.targetIndexForEnemySlot(enemySlot);
        if (outcome.damage() <= 0.0 || !hasEnemyInscription(ctx, st, enemyTargetIndex)) {
            return;
        }
        st.setEnemyInscriptionDamage(
                enemySlot,
                Math.min(INSCRIPTION_MAX_DAMAGE, st.enemyInscriptionDamage(enemySlot) + outcome.damage()));
        st.setEnemyInscriptionHits(
                enemySlot,
                Math.min(INSCRIPTION_MAX_HITS, st.enemyInscriptionHits(enemySlot) + outcome.hitCount()));
    }

    private static AttackVariant variantOf(CompiledSkillPart part) {
        return part.primitive() instanceof EffectPrimitive.SkillAttack attack
                ? attack.variant()
                : AttackVariant.STANDARD;
    }

    /** 神威状态 [対HP+20%] 的适用判定：固定/比例/刻印/自伤攻击不享受。 */
    private static boolean isDivineMightHpBonusEligible(AttackVariant variant) {
        return switch (variant) {
            case FIXED_DAMAGE, FIXED_HP_RATE_ATTACK, RATE_OF_DP_HP, RATE_OF_MAX_DP_HP,
                    RATE_OF_DP, INSCRIPTION_ATTACK, SELF_DAMAGE -> false;
            default -> true;
        };
    }

    /** 刻印累计的适用判定：比例类与自伤、刻印解放自身不参与累计。 */
    private static boolean isInscriptionAccumulationEligible(AttackVariant variant) {
        return switch (variant) {
            case INSCRIPTION_ATTACK, FIXED_HP_RATE_ATTACK, RATE_OF_DP_HP, RATE_OF_MAX_DP_HP,
                    RATE_OF_DP, RATE_OF_MAX_DP, SELF_DAMAGE -> false;
            default -> true;
        };
    }

    private static boolean hasEnoughResource(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            ConsumeType type,
            int cost,
            boolean advSkill) {
        if (cost <= 0) {
            // 0 消耗技能在透支后的负 SP 状态下仍可施放。
            return true;
        }
        return switch (type) {
            // 上级技能允许透支：只要当前 SP 未为负即可施放，结算后 SP 可为负数。
            case SP -> advSkill ? st.sp(memberIndex) >= 0 : st.sp(memberIndex) >= cost;
            case TOKEN -> st.token(memberIndex) >= cost;
            case EP -> st.ep(memberIndex) >= cost;
        };
    }

    private static void consumeResource(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            ConsumeType type,
            int cost,
            boolean advSkill) {
        if (cost <= 0) {
            // 0 消耗技能不执行扣减，避免把负 SP 欠债夹紧回 0。
            return;
        }
        switch (type) {
            // 上级技能扣除后允许 SP 为负数，普通技能仍夹紧到 0。
            case SP -> st.setSp(memberIndex,
                    advSkill ? st.sp(memberIndex) - cost : Math.max(0, st.sp(memberIndex) - cost));
            case TOKEN -> st.setToken(memberIndex, Math.max(0, st.token(memberIndex) - cost));
            case EP -> st.setEp(memberIndex, Math.max(0, st.ep(memberIndex) - cost));
        }
    }

    private static boolean isIgnoreElementShield(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            CompiledSkillPart part) {
        return isIgnoreElementShield(ctx, st, memberIndex, part, ActionDslContext.NONE);
    }

    private static boolean isIgnoreElementShield(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            CompiledSkillPart part,
            ActionDslContext actionCtx) {
        if (!isShieldIgnorePart(part)) {
            return false;
        }
        if (part.cond().isBlank()) {
            return true;
        }
        return safeEvaluate(ctx, st, memberIndex, part.cond(), actionCtx);
    }

    private static boolean isShieldIgnorePart(CompiledSkillPart part) {
        return part != null
                && part.primitive() instanceof EffectPrimitive.EnemyShieldAndSummon gimmick
                && gimmick.mode() == EnemyGimmickMode.IGNORE_ESHIELD_ELEMENT;
    }

    private static boolean hasConditionalShieldIgnore(List<CompiledSkillPart> parts) {
        for (int i = 0; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (isShieldIgnorePart(part) && !part.cond().isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static boolean ignoreUnconditionalShieldForParts(List<CompiledSkillPart> parts) {
        for (int i = 0; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (isShieldIgnorePart(part) && part.cond().isBlank()) {
                return true;
            }
        }
        return false;
    }

    private static boolean ignoreElementShieldForParts(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            List<CompiledSkillPart> parts,
            ActionDslContext actionCtx) {
        DslStateAdapter.SubjectScope scope = null;
        ActionDslContext effectiveAction = actionCtx == null ? ActionDslContext.NONE : actionCtx;
        for (int i = 0; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (!isShieldIgnorePart(part) || part.cond().isBlank()) {
                if (isShieldIgnorePart(part) && part.cond().isBlank()) {
                    return true;
                }
                continue;
            }
            scope = ensureScope(scope, ctx, st, part.cond());
            if (safeEvaluateScope(scope, memberIndex, part.cond(), effectiveAction)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasPenCritPart(List<CompiledSkillPart> parts) {
        for (int i = 0; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (part != null
                    && part.primitive() instanceof EffectPrimitive.SkillAttack attack
                    && attack.variant() == AttackVariant.PENETRATION_CRITICAL) {
                return true;
            }
        }
        return false;
    }

    private static ActionDslContext buildAttackActionContext(
            MutableBattleState st,
            PartyMember member,
            boolean attackNormal,
            int consumeSp,
            int slot,
            EnemySetup enemySetup,
            String weapon,
            List<String> elements,
            boolean penCrit) {
        Map<String, Double> weakBonus = enemySetup.resistances().elementWeaknessBonus();
        boolean hitWeak = penCrit
                || weaknessBonusPositive(weakBonus, weapon)
                || hasAnyPositiveWeakness(weakBonus, elements);
        return new ActionDslContext(
                attackNormal,
                consumeSp,
                hitWeak,
                nativeWeakNatureElements(enemySetup),
                slot);
    }

    private static boolean hasAnyPositiveWeakness(Map<String, Double> weakBonus, List<String> elements) {
        if (elements == null || elements.isEmpty()) {
            return false;
        }
        for (int i = 0; i < elements.size(); i++) {
            if (weaknessBonusPositive(weakBonus, elements.get(i))) {
                return true;
            }
        }
        return false;
    }

    /** 弱点加成查询兼容小写标准键与原始大小写键（仅在条件护盾分支调用，不进入热路径）。 */
    /** 返回弱点加成数值，缺失时返回 0.0 而不装箱 Double。 */
    private static double weakBonusValue(Map<String, Double> weakBonus, String key) {
        Double value = weakBonus.get(key);
        return value == null ? 0.0 : value;
    }

    private static boolean weaknessBonusPositive(Map<String, Double> weakBonus, String key) {
        if (weakBonus == null || weakBonus.isEmpty() || key == null || key.isBlank()) {
            return false;
        }
        String normalized = normalizedElement(key);
        if (weakBonusValue(weakBonus, normalized) > 0.0 || weakBonusValue(weakBonus, key.trim()) > 0.0) {
            return true;
        }
        String title = titleCaseElement(key);
        if (weakBonusValue(weakBonus, title) > 0.0) {
            return true;
        }
        for (Map.Entry<String, Double> entry : weakBonus.entrySet()) {
            if (entry.getValue() != null && entry.getValue() > 0.0
                    && entry.getKey() != null && entry.getKey().equalsIgnoreCase(normalized)) {
                return true;
            }
        }
        return false;
    }

    /** 提取目标原生弱点属性集合并归一化为标题大小写（不含植入弱点与护盾覆写属性），按 EnemySetup 实例缓存。 */
    private static Set<String> nativeWeakNatureElements(EnemySetup enemySetup) {
        WeakRefEntry[] table = NATIVE_WEAK_CACHE.get();
        int slot = System.identityHashCode(enemySetup) & 31;
        WeakRefEntry existing = table[slot];
        if (existing != null && existing.keyRef().get() == enemySetup) {
            return (Set<String>) existing.value();
        }
        Map<String, Double> bonusMap = enemySetup.resistances().elementWeaknessBonus();
        Set<String> immutable;
        if (bonusMap == null || bonusMap.isEmpty()) {
            immutable = Set.of();
        } else {
            Set<String> result = null;
            for (Map.Entry<String, Double> entry : bonusMap.entrySet()) {
                Double bonus = entry.getValue();
                if (bonus == null || bonus <= 0.0) {
                    continue;
                }
                String normalized = titleCaseElement(entry.getKey());
                if (normalized.isEmpty()) {
                    continue;
                }
                if (result == null) {
                    result = new LinkedHashSet<>();
                }
                result.add(normalized);
            }
            immutable = result == null || result.isEmpty() ? Set.of() : Set.copyOf(result);
        }
        table[slot] = new WeakRefEntry(new WeakReference<>(enemySetup), immutable);
        return immutable;
    }

    private static String titleCaseElement(String element) {
        if (element == null || element.isBlank()) {
            return "";
        }
        // 已是规范 TitleCase 时直接复用原字符串引用，避免 toLowerCase 分配。
        switch (element) {
            case "Fire": return "Fire";
            case "Ice": return "Ice";
            case "Thunder": return "Thunder";
            case "Light": return "Light";
            case "Dark": return "Dark";
            case "Void": return "Void";
            case "Slash": return "Slash";
            case "Pierce": return "Pierce";
            case "Crush": return "Crush";
            default:
                break;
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
            default -> Character.toUpperCase(trimmed.charAt(0)) + trimmed.substring(1);
        };
    }

    private static List<String> nonEmpty(String element) {
        return element == null || element.isBlank() ? List.of() : List.of(element);
    }

    private static String normalizedElement(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        // 常见小写及 TitleCase 元素/武器名直接返回常量，避免 ConcurrentHashMap 查找与 trim/toLowerCase 分配。
        switch (value) {
            case "fire": case "ice": case "thunder": case "light": case "dark": case "void":
            case "slash": case "pierce": case "crush": case "stab":
                return value;
            case "Fire": return "fire";
            case "Ice": return "ice";
            case "Thunder": return "thunder";
            case "Light": return "light";
            case "Dark": return "dark";
            case "Void": return "void";
            case "Slash": return "slash";
            case "Pierce": return "pierce";
            case "Crush": return "crush";
            case "Stab": return "stab";
            default:
                break;
        }
        String cached = NORMALIZED_ELEMENT_CACHE.get(value);
        if (cached != null) {
            return cached;
        }
        String result = value.trim().toLowerCase();
        if (NORMALIZED_ELEMENT_CACHE.size() < 2048) {
            NORMALIZED_ELEMENT_CACHE.putIfAbsent(value, result);
        }
        return result;
    }

    private static String firstElement(List<String> elements) {
        return elements.isEmpty() ? "" : normalizedElement(elements.getFirst());
    }

    /** 返回部位首个正数数值参数，缺失或非正时返回给定缺省值。 */
    private static double firstPositiveValue(CompiledSkillPart part, double fallback) {
        if (!part.value().isEmpty() && part.value().getFirst() != null && part.value().getFirst() > 0.0) {
            return part.value().getFirst();
        }
        return fallback;
    }

    private static boolean containsIgnoreCase(List<String> values, String candidate) {
        if (candidate == null) {
            return false;
        }
        for (int i = 0; i < values.size(); i++) {
            String value = values.get(i);
            if (value != null && value.equalsIgnoreCase(candidate)) {
                return true;
            }
        }
        return false;
    }

    /** 合并属性列表，忽略大小写去重。 */
    private static List<String> mergeDistinct(List<String> base, String extra) {
        List<String> result = new ArrayList<>();
        for (String element : base) {
            if (element != null && !containsIgnoreCase(result, element)) {
                result.add(element);
            }
        }
        if (extra != null && !extra.isBlank() && !containsIgnoreCase(result, extra)) {
            result.add(extra);
        }
        return result;
    }

    private static List<String> attackElements(
            PartyMember member,
            List<CompiledSkillPart> attackParts) {
        if (attackParts.size() == 1) {
            List<String> elements = attackParts.getFirst().elements();
            return (elements != null && !elements.isEmpty()) ? elements : nonEmpty(member.element());
        }
        List<String> result = new ArrayList<>(attackParts.size());
        for (int index = 0; index < attackParts.size(); index++) {
            List<String> elements = attackParts.get(index).elements();
            if (elements != null) {
                result.addAll(elements);
            }
        }
        if (result.isEmpty()) {
            return nonEmpty(member.element());
        }
        return result;
    }

    /** 攻击属性列表；沉浸模式下额外合并沉浸属性。 */
    private static List<String> attackElements(
            MutableBattleState st,
            int memberIndex,
            PartyMember member,
            List<CompiledSkillPart> attackParts) {
        List<String> base = attackElements(member, attackParts);
        if (st.reinforcedMode(memberIndex) && !st.reinforcedElement(memberIndex).isBlank()) {
            return mergeDistinct(base, st.reinforcedElement(memberIndex));
        }
        return base;
    }

    private static String weaponType(PartyMember member, List<CompiledSkillPart> attackParts) {
        for (int i = 0; i < attackParts.size(); i++) {
            CompiledSkillPart part = attackParts.get(i);
            if (part.weaponType() != null && !part.weaponType().isBlank()) {
                return part.weaponType();
            }
        }
        return member.weaponType();
    }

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
        double ratio = 1.0 / hitCount;
        for (int index = 0; index < result.length; index++) {
            result[index] = ratio;
        }
        return result;
    }

    private static double attackMaxPower(CompiledSkillPart part, int effectiveCost, boolean group) {
        if (part.power().size() >= 2 && part.power().get(1) != null && part.power().get(1) > 0.0) {
            return part.power().get(1);
        }
        if (!part.power().isEmpty() && part.power().getFirst() != null) {
            return part.power().getFirst();
        }
        return DamageCalculator.spModelMaxPower(effectiveCost, group);
    }

    /**
     * 将敌方 OD 倍率原始值转换为百分比。
     * 主数据以基点存储（例如 2500=25%、5000=50%、0=默认 100%），
     * 合成单元测试可能直接传入百分比值（例如 100）。
     */
    private static double resolveOdRatePercent(int rawOdRate) {
        if (rawOdRate <= 0) {
            return 100.0;
        }
        if (rawOdRate > 500) {
            return rawOdRate / 100.0;
        }
        return rawOdRate;
    }

    /** 同步率按 hit 增长判定：固定伤害、比例伤害与自伤不计入。 */
    private static boolean isSynchroHitGainEligible(AttackVariant variant) {
        return switch (variant) {
            case FIXED_DAMAGE, FIXED_HP_RATE_ATTACK, RATE_OF_DP_HP, RATE_OF_MAX_DP_HP,
                    RATE_OF_DP, RATE_OF_MAX_DP, SELF_DAMAGE -> false;
            default -> true;
        };
    }

    /** 结算同步部队成员行动后的同步率增长、爆裂激活与一次性 OD 回复。 */
    private static void applySynchroActionGain(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            boolean normalAttack,
            int synchroEligibleHits,
            List<TurnLogEntry> log) {
        if (!ctx.isSynchroMember(memberIndex)) {
            return;
        }
        double gain = SynchroConfig.ACTION_GAIN
                + (normalAttack
                        ? SynchroConfig.NORMAL_ATTACK_BONUS
                        : synchroEligibleHits * SynchroConfig.HIT_GAIN);
        double nextGauge = Math.min(SynchroConfig.MAX_GAUGE, st.synchroGauge() + gain);
        st.setSynchroGauge(nextGauge);
        if (nextGauge >= SynchroConfig.MAX_GAUGE - 1e-9) {
            st.setSynchroBurstActive(true);
            if (!st.synchroFullOdGranted()) {
                st.setSynchroFullOdGranted(true);
                st.setOdGauge(st.odGauge() + SynchroConfig.FULL_OD_BONUS);
                if (log != null) {
                    log.add(new TurnEventLog(
                            "SYNCHRO_MAX",
                            st.turn(),
                            st.subTurn(),
                            st.turnKind(),
                            "部队同步率达到 1000%，触发爆裂状态并回复 OD +100%"));
                }
            }
        }
    }

    /** 结算对应属性成员行动后的元素超越量表充能（+4%）、满 100% 强化/爆裂激活与一次性 OD +100% 回复。 */
    private static void applyElementTranscendenceActionGain(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            List<TurnLogEntry> log) {
        if (!ctx.isElementTranscendenceMember(memberIndex)) {
            return;
        }
        double nextGauge = Math.min(
                ElementTranscendenceConfig.MAX_GAUGE,
                st.elementTranscendenceGauge() + ElementTranscendenceConfig.ACTION_GAIN);
        st.setElementTranscendenceGauge(nextGauge);
        if (nextGauge >= ElementTranscendenceConfig.MAX_GAUGE - 1e-9) {
            st.setElementTranscendenceBurstActive(true);
            if (!st.elementTranscendenceFullOdGranted()) {
                st.setElementTranscendenceFullOdGranted(true);
                st.setOdGauge(st.odGauge() + ElementTranscendenceConfig.FULL_OD_BONUS);
                if (log != null) {
                    log.add(new TurnEventLog(
                            "ELEMENT_TRANSCENDENCE_MAX",
                            st.turn(),
                            st.subTurn(),
                            st.turnKind(),
                            ctx.elementTranscendence().element() + " 属性超越量表达到 100%，触发爆裂强化并回复 OD +100%"));
                }
            }
        }
    }

    /** 计算加权参考属性，同步部队成员按当前同步率叠加全属性加成。 */
    private static double weightedStat(
            BattleContext ctx, MutableBattleState st, PartyMember member, StatWeights weights) {
        double base = weightedStat(member.stats(), weights);
        if (ctx.isSynchroMember(member.index()) && st.synchroGauge() > 0.0) {
            return base + SynchroConfig.allStatBonus(st.synchroGauge());
        }
        return base;
    }

    private static double weightedStat(MemberStats stats, StatWeights weights) {
        if (weights == null) {
            return (stats.str() + stats.dex()) / 2.0;
        }
        int total = weights.str() + weights.wis() + weights.dex() + weights.spr() + weights.luk() + weights.con();
        if (total <= 0) {
            return (stats.str() + stats.dex()) / 2.0;
        }
        return (stats.str() * weights.str()
                + stats.dex() * weights.dex()
                + stats.wis() * weights.wis()
                + stats.mnd() * weights.spr()
                + stats.luk() * weights.luk()
                + stats.con() * weights.con()) / (double) total;
    }

    private static double odMultiplier(BattleContext ctx, MutableBattleState st) {
        if (st.activeOdLevel() <= 0) {
            return 1.0;
        }
        List<Double> multipliers = ctx.mode() == BattleMode.EX
                ? ctx.config().exOdDamageMultipliers()
                : ctx.config().normalOdDamageMultipliers();
        if (multipliers.isEmpty()) {
            return 1.0;
        }
        int index = Math.min(multipliers.size() - 1, Math.max(0, st.activeOdLevel() - 1));
        return multipliers.get(index);
    }

    private static int skillLevel(BattleContext ctx, int memberIndex, CompiledSkill skill) {
        PartyMember member = ctx.party().get(memberIndex);
        List<SkillLoadout> memberSkills = member.skills();
        for (int i = 0; i < memberSkills.size(); i++) {
            SkillLoadout loadout = memberSkills.get(i);
            if (loadout.skill().id() == skill.id()) {
                return loadout.level();
            }
        }
        return 1;
    }

    /** 线程局部按 BattleContext 身份弱引用缓存衰减配置与算子，避免每次攻击部件重复分配。 */
    private static final ThreadLocal<WeakRefEntry[]> ATTENUATION_CACHE =
            ThreadLocal.withInitial(() -> new WeakRefEntry[32]);
    private static final ThreadLocal<WeakRefEntry[]> NATIVE_WEAK_CACHE =
            ThreadLocal.withInitial(() -> new WeakRefEntry[32]);
    private static final ConcurrentHashMap<String, String> NORMALIZED_ELEMENT_CACHE = new ConcurrentHashMap<>();

    private record WeakRefEntry(WeakReference<Object> keyRef, Object value) {
    }

    private static AttenuationConfig attenuationConfig(BattleContext ctx) {
        return attenuationEntry(ctx).config();
    }

    private record AttenuationEntry(AttenuationConfig config, DoubleUnaryOperator normalOp, DoubleUnaryOperator exOp) {
    }

    private static AttenuationEntry attenuationEntry(BattleContext ctx) {
        WeakRefEntry[] table = ATTENUATION_CACHE.get();
        int slot = System.identityHashCode(ctx) & 31;
        WeakRefEntry existing = table[slot];
        if (existing != null && existing.keyRef().get() == ctx) {
            return (AttenuationEntry) existing.value();
        }
        AttenuationConfig config = new AttenuationConfig(
                ctx.config().normalAttenuationThreshold(),
                ctx.config().normalAttenuationCap(),
                ctx.config().normalAttenuationDecay(),
                ctx.config().exAttenuationThreshold(),
                ctx.config().exAttenuationA(),
                ctx.config().exAttenuationB());
        DoubleUnaryOperator normalOp =
                damage -> com.hbr.planner.core.damage.DamageAttenuation.applyNormal(damage, 1.0, config);
        DoubleUnaryOperator exOp =
                damage -> com.hbr.planner.core.damage.DamageAttenuation.applyEx(damage, 1.0, config);
        AttenuationEntry entry = new AttenuationEntry(config, normalOp, exOp);
        table[slot] = new WeakRefEntry(new WeakReference<>(ctx), entry);
        return entry;
    }

    private static DoubleUnaryOperator attenuationFunction(BattleContext ctx) {
        AttenuationEntry entry = attenuationEntry(ctx);
        return ctx.mode() == BattleMode.EX ? entry.exOp() : entry.normalOp();
    }

    /** 构造神威状态下普通攻击替换技能的内置兜底定义（裂斬）。 */
    private static CompiledSkill buildDivineMightFallbackSkill() {
        CompiledSkillPart ignoreShield = new CompiledSkillPart(
                "MTsukishiroSkill09_2",
                new EffectPrimitive.EnemyShieldAndSummon(
                        "IgnoreEShieldElement", EnemyGimmickMode.IGNORE_ESHIELD_ELEMENT),
                TargetType.SELF,
                "",
                List.of(),
                List.of(0.0, 0.0),
                List.of(0.0, 0.0),
                List.of(),
                0,
                0,
                new PartMultipliers(0.0, 0.0, 0.0),
                new StatWeights(0, 0, 0, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        CompiledSkillPart attack = new CompiledSkillPart(
                "MTsukishiroSkill09",
                new EffectPrimitive.SkillAttack("PenetrationCriticalAttack", AttackVariant.PENETRATION_CRITICAL),
                TargetType.ALL,
                "Strike",
                List.of(),
                List.of(4785.0, 9570.0),
                List.of(2.0, 0.0),
                List.of(),
                0,
                147,
                new PartMultipliers(1.0, 1.0, 11.2),
                new StatWeights(1, 0, 1, 0, 0, 0),
                List.of(),
                List.of(),
                "",
                "",
                "",
                List.of(),
                new EffectLifecycleIr(false, "", EffectLimitType.NONE, EffectExitCond.NONE, List.of()));
        return new CompiledSkill(
                DIVINE_MIGHT_NORMAL_ATTACK_SKILL_ID,
                "MTsukishiroSkill09",
                new LocalizedText("", "", ""),
                new LocalizedText("", "", ""),
                3,
                TargetType.ALL,
                ConsumeType.SP,
                0,
                1,
                0,
                false,
                false,
                List.of(-1),
                null,
                "",
                "",
                "",
                List.of(),
                List.of(ignoreShield),
                List.of(attack),
                List.of());
    }

    private record AttackPartOutcome(
            double damage, boolean dpBroken, boolean enemyDefeated, int hitCount, double limitCrashedCap) {
    }

    private record AttackBaseDamage(double dpDamage, double hpDamage, boolean resist) {
    }

    /** 武器克制链判定：斩追突 / 突追打 / 打追斩（对应 5% 追击概率）。 */
    private static boolean isPursuitCounter(String frontWeapon, String backWeapon) {
        String f = frontWeapon == null ? "" : frontWeapon.trim().toLowerCase(java.util.Locale.ROOT);
        String b = backWeapon == null ? "" : backWeapon.trim().toLowerCase(java.util.Locale.ROOT);
        return ("slash".equals(b) && "stab".equals(f))
                || ("stab".equals(b) && "strike".equals(f))
                || ("strike".equals(b) && "slash".equals(f));
    }

    /**
     * 结算前排主动攻击后的后排基础追击：优先挑选满足武器克制链（5%）的存活后排成员，
     * 否则取首位存活后排成员（1%）。以无属性、免连击、免 OD 耳环口径结算 1 Hit。
     */
    private double tryResolveBacklinePursuit(
            BattleContext ctx,
            MutableBattleState st,
            int frontMemberIndex,
            List<TurnLogEntry> log) {
        int enemySlot = -1;
        for (int s = 0; s < BattleRuntimeState.MAX_ENEMY_SLOTS; s++) {
            if (st.enemyAlive(s)) {
                EnemySetup setup = ctx.enemySetupForSlot(st.enemyLabel(s));
                if (!EnemyBarController.isEnemyDefeated(setup, st, s)) {
                    enemySlot = s;
                    break;
                }
            }
        }
        if (enemySlot < 0) {
            return 0.0;
        }
        String frontWeapon = ctx.party().get(frontMemberIndex).weaponType();
        int chosenBack = -1;
        boolean countered = false;
        int[] order = st.order();
        for (int pos = BattleRuntimeState.FRONT_SLOTS; pos < order.length; pos++) {
            int candidate = order[pos];
            if (candidate < 0 || candidate >= ctx.partySize() || st.hp(candidate) <= 0.0) {
                continue;
            }
            if (chosenBack < 0) {
                chosenBack = candidate;
            }
            if (isPursuitCounter(frontWeapon, ctx.party().get(candidate).weaponType())) {
                chosenBack = candidate;
                countered = true;
                break;
            }
        }
        if (chosenBack < 0) {
            return 0.0;
        }
        PartyMember backMember = ctx.party().get(chosenBack);
        EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(enemySlot));
        double weaponWeak = weakBonusValue(
                enemySetup.resistances().elementWeaknessBonus(), normalizedElement(backMember.weaponType()));
        AttackBaseDamage baseDamage = calculateBaseDamage(
                ctx, st, enemySetup, backMember,
                DamageCalculator.spModelMaxPower(0.0, false),
                1,
                DamageCalculator.spModelBaseDiff(0.0),
                weightedStat(ctx, st, backMember, null),
                weaponWeak,
                0.0,
                List.of(),
                ModifierSnapshot.empty(),
                EnemyBarController.evaluateElementShield(enemySetup, st, enemySlot, List.of(), false),
                1.0,
                1.0,
                odMultiplier(ctx, st),
                1.0,
                false,
                false,
                0.0);
        AttackPartOutcome outcome = resolveAttack(
                ctx, st, backMember, SINGLE_HIT_RATIO,
                baseDamage.dpDamage(), baseDamage.hpDamage(), 1.0,
                ModifierSnapshot.empty(), false, enemySlot, enemySetup,
                false, null, true, baseDamage.resist());
        if (outcome.hitCount() > 0) {
            // 追击可使属性超越量表与部队同步率上升（无属性、免耳环、免连击）。
            if (ctx.isSynchroMember(chosenBack)) {
                double nextGauge = Math.min(
                        SynchroConfig.MAX_GAUGE,
                        st.synchroGauge() + outcome.hitCount() * SynchroConfig.HIT_GAIN);
                st.setSynchroGauge(nextGauge);
                if (nextGauge >= SynchroConfig.MAX_GAUGE - 1e-9) {
                    st.setSynchroBurstActive(true);
                    if (!st.synchroFullOdGranted()) {
                        st.setSynchroFullOdGranted(true);
                        st.setOdGauge(st.odGauge() + SynchroConfig.FULL_OD_BONUS);
                    }
                }
            }
            applyElementTranscendenceActionGain(ctx, st, chosenBack, log);
        }
        log.add(new TurnEventLog(
                "BACKLINE_PURSUIT",
                st.turn(),
                st.subTurn(),
                st.turnKind(),
                "后排成员 " + chosenBack + " 触发基础追击（" + (countered ? "5%克制" : "1%")
                        + "），伤害=" + Math.round(outcome.damage())));
        return outcome.damage();
    }
}
