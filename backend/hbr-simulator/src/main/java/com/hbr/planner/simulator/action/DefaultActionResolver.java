package com.hbr.planner.simulator.action;

import com.hbr.planner.core.damage.AttenuationConfig;
import com.hbr.planner.core.damage.DamageCalculator;
import com.hbr.planner.core.damage.DamageInput;
import com.hbr.planner.core.damage.DamageResult;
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
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.SkillFormMode;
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
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.enemy.EnemyBarController;
import com.hbr.planner.simulator.spi.ActionOutcome;
import com.hbr.planner.simulator.spi.ActionResolver;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.DoubleUnaryOperator;

/** 行动合法性与结算流程默认解析器。 */
public final class DefaultActionResolver implements ActionResolver {

    /** DSL 求值器无状态，可作为类级常量复用。 */
    private static final BattleDslEvaluator DSL_EVALUATOR = new BattleDslEvaluator();

    private final StatusEngine statusEngine;
    private final EffectApplier effectApplier;

    public DefaultActionResolver(StatusEngine statusEngine, EffectApplier effectApplier) {
        this.statusEngine = Objects.requireNonNull(statusEngine, "statusEngine must not be null");
        this.effectApplier = Objects.requireNonNull(effectApplier, "effectApplier must not be null");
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
        if (!isFront(ctx, st, memberIndex)) {
            return Optional.of("行动成员不在前排，无法行动");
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
        CompiledSkill skill = loadout.skill();
        int remaining = st.skillUse(memberIndex, skillIndex);
        if (remaining == 0) {
            return Optional.of("技能剩余使用次数不足");
        }
        if (skill.intervalTurn() > 0 && st.turn() < skill.intervalTurn()) {
            return Optional.of("技能尚未到达可用的间隔回合");
        }
        CompiledSkill branch = selectFormBranch(ctx, st, member, memberIndex, loadout, skill);
        int cost = effectiveCostForSkill(ctx, st, memberIndex, skill, branch);
        if (!hasEnoughResource(ctx, st, memberIndex, skill.consumeType(), cost)) {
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
        boolean enemyDefeatedAny = false;
        double actionDamage = 0.0;
        String note = "";

        if (choice.skillId() == -1) {
            AttackProfile profile = new AttackProfile(
                    -1,
                    member.weaponType(),
                    nonEmpty(member.element()),
                    1,
                    true,
                    choice.targetIndex());
            ModifierSnapshot mods = statusEngine.modifiersFor(ctx, st, memberIndex, profile);
            EnemyBarController.ShieldMitigation shield = EnemyBarController.evaluateElementShield(
                    ctx.enemy(), st, profile.elements(), false);
            double weaponWeak = ctx.enemy().resistances().elementWeaknessBonus().getOrDefault(
                    normalizedElement(profile.weaponType()), 0.0);
            double elementWeak = ctx.enemy().resistances().elementWeaknessBonus().getOrDefault(
                    firstElement(profile.elements()), 0.0);
            double maxPower = DamageCalculator.spModelMaxPower(0.0, false);
            double baseDiff = DamageCalculator.spModelBaseDiff(0.0);
            double weighted = weightedStat(member.stats(), null);
            AttackBaseDamage baseDamage = calculateBaseDamage(
                    ctx,
                    st,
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
                    odMultiplier(ctx, st));
            AttackPartOutcome outcome = resolveAttack(
                    ctx,
                    st,
                    member,
                    new double[] {1.0},
                    baseDamage.dpDamage(),
                    baseDamage.hpDamage(),
                    0.0,
                    mods);
            actionDamage = outcome.damage();
            dpBrokenAny = outcome.dpBroken();
            enemyDefeatedAny = outcome.enemyDefeated();
            note = "普通攻击";
        } else {
            int skillIndex = findSkillIndex(member, choice.skillId());
            SkillLoadout loadout = member.skills().get(skillIndex);
            CompiledSkill skill = loadout.skill();
            CompiledSkill branch = selectFormBranch(ctx, st, member, memberIndex, loadout, skill);
            int effectiveCost = effectiveCostForSkill(ctx, st, memberIndex, skill, branch);
            consumeResource(ctx, st, memberIndex, skill.consumeType(), effectiveCost);
            int uses = st.skillUse(memberIndex, skillIndex);
            if (uses > 0) {
                st.setSkillUse(memberIndex, skillIndex, uses - 1);
            }

            boolean ignoreElementShield = false;
            EffectSource preSource = new EffectSource(
                    memberIndex,
                    skill.id(),
                    loadout.level(),
                    choice.targetIndex(),
                    EffectTiming.NONE,
                    false);
            if (branch != null) {
                for (CompiledSkillPart part : branch.preEffects()) {
                    if (isIgnoreElementShield(ctx, st, memberIndex, part)) {
                        ignoreElementShield = true;
                    }
                    effectApplier.applyPart(ctx, st, preSource, part, log);
                }
            }
            for (CompiledSkillPart part : skill.preEffects()) {
                if (part.primitive() instanceof EffectPrimitive.SkillFormControl
                        && !part.branches().isEmpty()) {
                    continue;
                }
                if (isIgnoreElementShield(ctx, st, memberIndex, part)) {
                    ignoreElementShield = true;
                }
                effectApplier.applyPart(ctx, st, preSource, part, log);
            }

            CompiledSkill attackSkill = (branch != null && !branch.attackParts().isEmpty())
                    ? branch
                    : skill;
            List<CompiledSkillPart> attackParts = filterEnemyAttackParts(attackSkill.attackParts());
            if (!attackParts.isEmpty()) {
                List<String> elements = attackElements(member, attackParts);
                double[] powerRatios = attackPowerRatios(attackSkill);
                AttackProfile profile = new AttackProfile(
                        skill.id(),
                        weaponType(member, attackParts),
                        elements,
                        powerRatios.length,
                        false,
                        choice.targetIndex());
                ModifierSnapshot mods = statusEngine.modifiersFor(ctx, st, memberIndex, profile);
                EnemyBarController.ShieldMitigation shield =
                        EnemyBarController.evaluateElementShield(ctx.enemy(), st, elements, ignoreElementShield);
                if (ctx.enemy().elementShield() != null
                        && !shield.ignoredByEffect()
                        && shield.remainingLayers() > 0
                        && shield.damageMultiplier() >= 1.0) {
                    EnemyBarController.consumeElementShieldLayer(st);
                }
                for (CompiledSkillPart part : attackParts) {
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
                            loadout.level());
                    actionDamage += outcome.damage();
                    dpBrokenAny |= outcome.dpBroken();
                    enemyDefeatedAny |= outcome.enemyDefeated();
                }
                statusEngine.onAttackSkillUsed(ctx, st, memberIndex, profile);
            }

            EffectSource postSource = new EffectSource(
                    memberIndex,
                    skill.id(),
                    loadout.level(),
                    choice.targetIndex(),
                    EffectTiming.NONE,
                    false);
            if (branch != null) {
                for (CompiledSkillPart part : branch.postEffects()) {
                    effectApplier.applyPart(ctx, st, postSource, part, log);
                }
            }
            for (CompiledSkillPart part : skill.postEffects()) {
                effectApplier.applyPart(ctx, st, postSource, part, log);
            }
            st.setSkillCastCount(memberIndex, skillIndex, st.skillCastCount(memberIndex, skillIndex) + 1);
            note = skill.label();
        }

        if (actionDamage > 0.0) {
            st.setTotalDamage(st.totalDamage() + actionDamage);
            st.setMaxSingleDamage(Math.max(st.maxSingleDamage(), actionDamage));
        }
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
        return new ActionOutcome(true, "", actionLog, actionDamage, dpBrokenAny, enemyDefeatedAny);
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
            int skillLevelOverride) {
        double maxPower = attackMaxPower(part, effectiveCost, skill.targetType() == TargetType.ALL);
        double baseDiff = part.diffForMax() > 0
                ? part.diffForMax()
                : DamageCalculator.spModelBaseDiff(effectiveCost);
        double weighted = weightedStat(member.stats(), part.statWeights());
        double weaponWeak = ctx.enemy().resistances().elementWeaknessBonus().getOrDefault(
                normalizedElement(profile.weaponType()), 0.0);
        String element = part.elements().isEmpty()
                ? firstElement(profile.elements())
                : normalizedElement(part.elements().getFirst());
        double elementWeak = element.isEmpty()
                ? 0.0
                : ctx.enemy().resistances().elementWeaknessBonus().getOrDefault(element, 0.0);
        double odMul = odMultiplier(ctx, st);
        int level = Math.max(1, skillLevelOverride > 0 ? skillLevelOverride : skillLevel(ctx, memberIndex, skill));
        double dpMultiplier = part.multipliers() == null ? 1.0 : part.multipliers().dp();
        double hpMultiplier = part.multipliers() == null ? 1.0 : part.multipliers().hp();
        double skillDr = part.multipliers() == null ? 1.0 : part.multipliers().dr();
        AttackBaseDamage baseDamage = calculateBaseDamage(
                ctx,
                st,
                member,
                maxPower,
                level,
                baseDiff,
                weighted,
                weaponWeak,
                elementWeak,
                element.isEmpty() ? profile.elements() : List.of(element),
                mods,
                shield,
                dpMultiplier,
                hpMultiplier,
                odMultiplier(ctx, st));
        return resolveAttack(
                ctx,
                st,
                member,
                powerRatios,
                baseDamage.dpDamage(),
                baseDamage.hpDamage(),
                skillDr,
                mods);
    }

    private static AttackBaseDamage calculateBaseDamage(
            BattleContext ctx,
            MutableBattleState st,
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
            double odMul) {
        int effectiveBorder = ctx.enemy().paramBorder() + st.paramBorderBonus();
        boolean hittingWeakness = weaponWeak > 0.0 || elementWeak > 0.0;
        double mindEyeFactor = (mods.mindEye() && hittingWeakness && mods.mindEyeBonus() > 0.0)
                ? (1.0 + mods.mindEyeBonus() / 100.0)
                : 1.0;
        double chargeFactor = (mods.charged() && mods.chargeBonus() > 0.0)
                ? (1.0 + mods.chargeBonus() / 100.0)
                : 1.0;
        double zoneFactor = (mods.zoneMultiplier() > 1.0 && zoneMatchesElements(mods.zoneElement(), attackElements))
                ? mods.zoneMultiplier()
                : 1.0;
        DamageInput damageInput = new DamageInput(
                new SkillInput(
                        maxPower,
                        level,
                        baseDiff,
                        weighted,
                        mods.whiteBonus(),
                        effectiveBorder,
                        mods.forceCrit(),
                        0,
                        1.0,
                        mods.tokenMultiplier(),
                        mods.specialMultiplier()),
                mods.buffs(),
                mods.passiveAtk(),
                member.equipment(),
                mods.debuffs(),
                mods.passiveDef(),
                mods.weaknesses(),
                weaponWeak,
                elementWeak,
                mods.critDamage(),
                1.0,
                1.0,
                odMul,
                1.0,
                ctx.mode(),
                attenuationConfig(ctx),
                false,
                List.of());
        DamageResult damage = DamageCalculator.calculateAll(damageInput);
        double adjustedBase = damage.preAttenuation() * mindEyeFactor * chargeFactor * zoneFactor;
        double dpDamage = EnemyBarController.applyShieldCap(adjustedBase * dpMultiplier, shield);
        double hpDamage = EnemyBarController.applyShieldCap(adjustedBase * hpMultiplier, shield);
        return new AttackBaseDamage(dpDamage, hpDamage);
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

    private AttackPartOutcome resolveAttack(
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            double[] ratios,
            double dpBaseDamage,
            double hpBaseDamage,
            double skillDr,
            ModifierSnapshot mods) {
        EnemySetup enemy = ctx.enemy();
        double effectiveMaxBreakRate = st.maxBreakRateOverride() > 0.0
                ? st.maxBreakRateOverride()
                : enemy.maxBreakRate();
        AttackHitResolveInput input = new AttackHitResolveInput(
                ratios,
                mods.superChain(),
                mods.bigChain(),
                mods.midChain(),
                mods.smallChain(),
                dpBaseDamage,
                hpBaseDamage,
                st.enemyDp(),
                st.enemyHp(),
                st.breakRate(),
                effectiveMaxBreakRate > 0.0 ? effectiveMaxBreakRate : null,
                enemy.destructionRatePerHit(),
                skillDr,
                member.equipment().hpEarring(),
                false,
                mods.breakRateBonus(),
                new AttackOdParams(
                        0.0,
                        1,
                        0.0,
                        enemy.odRate() > 0 ? enemy.odRate() : 100.0,
                        mods.odRiseBonus(),
                        0.0,
                        false),
                attenuationFunction(ctx));
        AttackHitResolveResult hitResult = AttackHitResolver.resolve(input);
        st.setOdGauge(st.odGauge() + hitResult.odResult().totalOdPercent());
        st.setBreakRate(hitResult.finalBreakRate());
        EnemyBarController.BarTransition transition = EnemyBarController.applyPostAttackBars(
                enemy,
                st,
                hitResult.remainingDp(),
                hitResult.remainingHp(),
                hitResult.dpBroken());
        return new AttackPartOutcome(
                hitResult.totalPostAttenuationDamage(),
                transition.dpBroken(),
                transition.enemyDefeated());
    }

    private static int findSkillIndex(PartyMember member, int skillId) {
        for (int index = 0; index < member.skills().size(); index++) {
            if (member.skills().get(index).skill().id() == skillId) {
                return index;
            }
        }
        return -1;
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
        CostModifierIr modifier = (skill.costModifier() == null && branch != null && branch.costModifier() != null)
                ? branch.costModifier()
                : skill.costModifier();
        return effectiveCost(ctx, st, memberIndex, skill, modifier);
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
        for (CompiledSkillPart part : parts) {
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
        for (CompiledSkillPart part : parts) {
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
            CompiledSkill skill) {
        for (CompiledSkillPart part : skill.preEffects()) {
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
                boolean matched = safeEvaluate(ctx, st, memberIndex, part.cond());
                if (matched) {
                    return branches.getFirst();
                }
                return branches.size() >= 2 ? branches.get(1) : branches.getFirst();
            }
            if (mode == SkillFormMode.SKILL_SWITCH) {
                return selectSwitchBranch(ctx, st, member, memberIndex, loadout.level(), branches);
            }
            // SKILL_RANDOM / REPLACE_NORMAL_SKILL / REPLACE_PURSUIT：确定性地选取首个满足条件的分支。
            for (CompiledSkill branch : branches) {
                if (safeEvaluate(ctx, st, memberIndex, branch.cond())) {
                    return branch;
                }
            }
            return branches.getFirst();
        }
        return null;
    }

    private static CompiledSkill selectSwitchBranch(
            BattleContext ctx,
            MutableBattleState st,
            PartyMember member,
            int memberIndex,
            int skillLevel,
            List<CompiledSkill> branches) {
        List<CompiledSkill> candidates = new ArrayList<>(branches.size());
        for (CompiledSkill branch : branches) {
            if (safeEvaluate(ctx, st, memberIndex, branch.cond())) {
                candidates.add(branch);
            }
        }
        if (candidates.isEmpty()) {
            candidates.addAll(branches);
        }
        List<CompiledSkill> lv10Branches = new ArrayList<>();
        List<CompiledSkill> normalBranches = new ArrayList<>();
        for (CompiledSkill branch : candidates) {
            if (branch.label().endsWith("_Lv10")) {
                lv10Branches.add(branch);
            } else {
                normalBranches.add(branch);
            }
        }
        if (skillLevel >= 10 && !lv10Branches.isEmpty()) {
            candidates = lv10Branches;
        } else if (!normalBranches.isEmpty()) {
            candidates = normalBranches;
        }
        if (candidates.size() == 1) {
            return candidates.getFirst();
        }
        String activeZone = st.zoneElement();
        if (activeZone != null && !activeZone.isBlank()) {
            for (CompiledSkill branch : candidates) {
                if (branchMatchesElement(branch, activeZone)) {
                    return branch;
                }
            }
        }
        CompiledSkill bestWeak = null;
        double bestWeakBonus = Double.NEGATIVE_INFINITY;
        for (CompiledSkill branch : candidates) {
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
            for (CompiledSkill branch : candidates) {
                if (branchMatchesElement(branch, member.element())) {
                    return branch;
                }
            }
        }
        return candidates.getFirst();
    }

    private static boolean branchMatchesElement(CompiledSkill branch, String element) {
        for (CompiledSkillPart part : branch.attackParts()) {
            for (String el : part.elements()) {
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
        for (CompiledSkillPart part : branch.attackParts()) {
            for (String el : part.elements()) {
                String key = normalizedElement(el);
                if (key.isEmpty()) {
                    continue;
                }
                double value = bonuses.getOrDefault(key, 0.0);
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
        if (condition == null || condition.isBlank()) {
            return true;
        }
        try {
            return DSL_EVALUATOR.evaluate(
                    condition,
                    DslStateAdapter.toDslState(ctx, st, memberIndex));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private static boolean hasEnoughResource(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            ConsumeType type,
            int cost) {
        return switch (type) {
            case SP -> st.sp(memberIndex) >= cost;
            case TOKEN -> st.token(memberIndex) >= cost;
            case EP -> st.ep(memberIndex) >= cost;
        };
    }

    private static void consumeResource(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            ConsumeType type,
            int cost) {
        switch (type) {
            case SP -> st.setSp(memberIndex, Math.max(0, st.sp(memberIndex) - cost));
            case TOKEN -> st.setToken(memberIndex, Math.max(0, st.token(memberIndex) - cost));
            case EP -> st.setEp(memberIndex, Math.max(0, st.ep(memberIndex) - cost));
        }
    }

    private static boolean isIgnoreElementShield(
            BattleContext ctx,
            MutableBattleState st,
            int memberIndex,
            CompiledSkillPart part) {
        if (!(part.primitive() instanceof EffectPrimitive.EnemyShieldAndSummon gimmick)
                || !gimmick.mode().name().equals("IGNORE_ESHIELD_ELEMENT")) {
            return false;
        }
        if (part.cond().isBlank()) {
            return true;
        }
        try {
            return DSL_EVALUATOR.evaluate(
                    part.cond(),
                    DslStateAdapter.toDslState(ctx, st, memberIndex));
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private static List<String> nonEmpty(String element) {
        return element == null || element.isBlank() ? List.of() : List.of(element);
    }

    private static String normalizedElement(String value) {
        return value == null ? "" : value.trim().toLowerCase();
    }

    private static String firstElement(List<String> elements) {
        return elements.isEmpty() ? "" : normalizedElement(elements.getFirst());
    }

    private static List<String> attackElements(
            PartyMember member,
            List<CompiledSkillPart> attackParts) {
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

    private static String weaponType(PartyMember member, List<CompiledSkillPart> attackParts) {
        for (CompiledSkillPart part : attackParts) {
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
        for (SkillLoadout loadout : member.skills()) {
            if (loadout.skill().id() == skill.id()) {
                return loadout.level();
            }
        }
        return 1;
    }

    private static AttenuationConfig attenuationConfig(BattleContext ctx) {
        return new AttenuationConfig(
                ctx.config().normalAttenuationThreshold(),
                ctx.config().normalAttenuationCap(),
                ctx.config().normalAttenuationDecay(),
                ctx.config().exAttenuationThreshold(),
                ctx.config().exAttenuationA(),
                ctx.config().exAttenuationB());
    }

    private static DoubleUnaryOperator attenuationFunction(BattleContext ctx) {
        AttenuationConfig config = attenuationConfig(ctx);
        if (ctx.mode() == BattleMode.EX) {
            return damage -> com.hbr.planner.core.damage.DamageAttenuation.applyEx(damage, 1.0, config);
        }
        return damage -> com.hbr.planner.core.damage.DamageAttenuation.applyNormal(damage, 1.0, config);
    }

    private record AttackPartOutcome(double damage, boolean dpBroken, boolean enemyDefeated) {
    }

    private record AttackBaseDamage(double dpDamage, double hpDamage) {
    }
}
