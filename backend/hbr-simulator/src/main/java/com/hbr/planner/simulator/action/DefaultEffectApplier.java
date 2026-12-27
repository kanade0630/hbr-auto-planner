package com.hbr.planner.simulator.action;

import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.model.ir.AttackModMode;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.model.ir.StatTarget;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.spi.EffectSource;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.spi.StatusEngine;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** 效果原语默认应用器。 */
public final class DefaultEffectApplier implements EffectApplier {

    /** DSL 求值器无状态，可作为类级常量复用。 */
    private static final BattleDslEvaluator DSL_EVALUATOR = new BattleDslEvaluator();

    private final StatusEngine statusEngine;

    public DefaultEffectApplier(StatusEngine statusEngine) {
        this.statusEngine = Objects.requireNonNull(statusEngine, "statusEngine must not be null");
    }

    public StatusEngine statusEngine() {
        return statusEngine;
    }

    @Override
    public void applyPart(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            List<TurnLogEntry> log) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        Objects.requireNonNull(source, "source must not be null");
        Objects.requireNonNull(part, "part must not be null");
        Objects.requireNonNull(log, "log must not be null");
        if (!part.cond().isBlank()) {
            boolean matched = DSL_EVALUATOR.evaluate(
                    part.cond(),
                    DslStateAdapter.toDslState(ctx, st, source.ownerIndex()));
            if (!matched) {
                return;
            }
        }

        EffectPrimitive primitive = part.primitive();
        switch (primitive) {
            case EffectPrimitive.SkillAttack ignored -> {
                return;
            }
            case EffectPrimitive.NormalAttack ignored -> {
                return;
            }
            case EffectPrimitive.ModifySp modifySp -> applyModifySp(ctx, st, source, part, modifySp);
            case EffectPrimitive.ModifyOverDrive modifyOverDrive ->
                    applyModifyOverDrive(ctx, st, source, part, modifyOverDrive);
            case EffectPrimitive.AttackModifier modifier -> {
                if (modifier.mode() == AttackModMode.DAMAGE_UP_BY_OVERDRIVE) {
                    // 超越状态增伤由独立 odMul 乘区结算，且 OVER_DRIVE_END 不会自动清理状态，跳过以避免双算与 AttackUp 常驻。
                    return;
                }
                applyModifier(ctx, st, source, part, attackType(modifier), true);
            }
            case EffectPrimitive.DefenseModifier modifier ->
                    applyModifier(
                            ctx,
                            st,
                            source,
                            part,
                            "Defense" + direction(modifier.mode().name()),
                            modifier.mode().name().equals("BORDER_REF_PARAM_DOWN") ? false : true);
            case EffectPrimitive.CriticalModifier modifier ->
                    applyModifier(ctx, st, source, part, criticalType(modifier.mode().name()), true);
            case EffectPrimitive.MindEyeModifier ignored -> applyModifier(ctx, st, source, part, "MindEye", true);
            case EffectPrimitive.ChargeModifier modifier ->
                    applyModifier(
                            ctx,
                            st,
                            source,
                            part,
                            modifier.mode().name().equals("CHARGE") ? "Charge" : "BuffCharge",
                            true);
            case EffectPrimitive.ZoneEffect modifier -> applyZone(ctx, st, source, part, modifier);
            case EffectPrimitive.WeaknessAndResistModifier modifier ->
                    applyModifier(ctx, st, source, part, resistType(modifier.mode().name()), true);
            case EffectPrimitive.DestructionRateModifier modifier ->
                    applyDestructionRate(ctx, st, source, part, modifier);
            case EffectPrimitive.AdditionalTurnEffect ignored -> applyAdditionalTurn(ctx, st, source, part);
            case EffectPrimitive.TokenEffect tokenEffect -> applyTokenEffect(ctx, st, source, part, tokenEffect);
            case EffectPrimitive.HealDp healDp -> applyHealDp(ctx, st, source, part, healDp);
            case EffectPrimitive.StatParamModifier statModifier -> applyStatParam(ctx, st, source, part, statModifier);
            case EffectPrimitive.DispelEffect dispelEffect -> applyDispel(ctx, st, source, part, dispelEffect);
            case EffectPrimitive.SkillCountModifier countModifier -> applySkillCount(ctx, st, source, part, countModifier);
            case EffectPrimitive.ModifyEp modifyEp -> applyModifyEp(ctx, st, source, part, modifyEp);
            case EffectPrimitive.FunnelEffect ignored -> applyFunnel(ctx, st, source, part);
            case EffectPrimitive.ResourceGaugeBuff gaugeBuff -> applyResourceGaugeBuff(ctx, st, source, part, gaugeBuff);
            case EffectPrimitive.BuffDebuffAmplifier amplifier -> applyAmplifier(ctx, st, source, part, amplifier);
            case EffectPrimitive.DefenseUtility ignored -> {
                // V1 简化敌方回合，不结算我方承伤与防御辅助机制，留待 V2。
            }
            case EffectPrimitive.StatusAilment ignored -> {
                // V1 排轴不触发概率性异常与失控，留待 V2。
            }
            case EffectPrimitive.AdditionalHitTrigger trigger -> applyAdditionalHitTrigger(ctx, st, source, part, trigger);
            case EffectPrimitive.SkillFormControl ignored -> {
                // V1 由排轴显式指定技能编号，不做技能形态动态改写，留待 V2。
            }
            case EffectPrimitive.EnemyShieldAndSummon ignored -> {
                // 属性盾无视效果由行动解析器在攻击结算前识别，其余敌方机关留待 V2。
            }
            case EffectPrimitive.ExplicitNoOp ignored -> {
                // 编译器已显式标记的空操作，无需处理。
            }
        }
    }

    private void applyModifySp(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.ModifySp primitive) {
        for (int target : resolveTargets(ctx, st, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            String mode = primitive.mode().name();
            switch (mode) {
                case "HEAL", "HEAL_ON_PRE_TURN", "HEAL_BY_TOKEN" -> {
                    double amount = interpolatedPower(part, source);
                    if ("HEAL_BY_TOKEN".equals(mode)) {
                        amount *= Math.max(0, st.token(target));
                    }
                    st.setSp(target, clampInt(st.sp(target) + (int) Math.round(amount), 0, ctx.config().maxSp()));
                }
                case "DAMAGE", "SPECIFY_DAMAGE" -> {
                    double amount = interpolatedPower(part, source);
                    st.setSp(target, clampInt(st.sp(target) - (int) Math.round(amount), 0, ctx.config().maxSp()));
                }
                case "SPECIFY", "OVERWRITE" -> {
                    int value = (int) Math.round(interpolatedPower(part, source));
                    st.setSp(target, clampInt(value, 0, ctx.config().maxSp()));
                }
                default -> statusEngine.apply(ctx, st, buildApplication(
                        ctx, source, part, target, "Sp" + title(mode), "Sp" + title(mode)));
            }
        }
    }

    private void applyModifyOverDrive(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.ModifyOverDrive primitive) {
        for (int target : resolveTargets(ctx, st, source, part)) {
            String mode = primitive.mode().name();
            double value = interpolatedPower(part, source);
            if ("POINT_UP".equals(mode) || "POINT_UP_BY_TOKEN".equals(mode)) {
                double delta = value * 100.0;
                if ("POINT_UP_BY_TOKEN".equals(mode) && target >= 0 && target < ctx.partySize()) {
                    delta *= Math.max(0, st.token(target));
                }
                st.setOdGauge(st.odGauge() + delta);
            } else if ("POINT_DOWN".equals(mode)) {
                st.setOdGauge(Math.max(0.0, st.odGauge() - value * 100.0));
            } else {
                statusEngine.apply(ctx, st, buildApplication(
                        ctx,
                        source,
                        part,
                        target,
                        "OverDrive" + title(mode),
                        "OverDrive" + title(mode),
                        true));
            }
        }
    }

    private void applyModifier(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            String type,
            boolean scalePercent) {
        List<Integer> targets = resolveTargets(ctx, st, source, part);
        if (targets.isEmpty()) {
            return;
        }
        boolean isAttackBuff = !source.fromPassive() && type.startsWith("AttackUp");
        boolean isDefenseDebuff = "DefenseDown".equals(type);
        boolean isAnyDebuff = isDefenseDebuff || "Fragile".equals(type) || type.startsWith("ResistDown");
        DefaultStatusEngine.AmplifierEffect amp = (isAttackBuff || isAnyDebuff)
                ? DefaultStatusEngine.consumeAndComputeAmplifier(
                        ctx, st, source.ownerIndex(), isAttackBuff, isDefenseDebuff, isAnyDebuff)
                : new DefaultStatusEngine.AmplifierEffect(1.0, 0);
        for (int target : targets) {
            StatusApplication app = buildApplication(ctx, source, part, target, type, type, scalePercent);
            if (amp.valueMultiplier() != 1.0 || amp.extraTurns() != 0) {
                int nextRemaining = app.exitCond() == EffectExitCond.ETERNAL
                        ? app.remaining()
                        : app.remaining() + amp.extraTurns();
                app = new StatusApplication(
                        app.statusId(),
                        app.statusLabel(),
                        app.value() * amp.valueMultiplier(),
                        nextRemaining,
                        app.ownerIndex(),
                        app.targetIndex(),
                        app.passive(),
                        app.exitCond(),
                        app.limitCategory());
            }
            statusEngine.apply(ctx, st, app);
        }
    }

    private void applyZone(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.ZoneEffect modifier) {
        String type = zoneType(modifier.mode().name());
        String element = part.elements() != null && !part.elements().isEmpty()
                ? part.elements().getFirst()
                : ("Zone".equals(type) ? "" : type);
        boolean blocked = DefaultStatusEngine.hasUnoverwritableZone(ctx, st);
        List<Integer> targets = resolveTargets(ctx, st, source, part);
        if (targets.isEmpty()) {
            targets = List.of(source.ownerIndex() >= 0 && source.ownerIndex() < ctx.partySize()
                    ? source.ownerIndex()
                    : BattleRuntimeState.ENEMY_TARGET_INDEX);
        }
        statusEngine.apply(ctx, st, buildApplication(ctx, source, part, targets.getFirst(), type, type, false));
        if (!blocked) {
            st.setZoneElement(element);
        }
    }

    private void applyModifyEp(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.ModifyEp primitive) {
        String mode = primitive.mode().name();
        int maxEp = ctx.config().maxEp() > 0 ? ctx.config().maxEp() : 10;
        for (int target : resolveTargets(ctx, st, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            if ("HEAL".equals(mode)) {
                double amount = interpolatedPower(part, source);
                st.setEp(target, clampInt(st.ep(target) + (int) Math.round(amount), 0, maxEp));
            } else {
                statusEngine.apply(ctx, st, buildApplication(
                        ctx, source, part, target, "Ep" + title(mode), "Ep" + title(mode)));
            }
        }
    }

    private void applyFunnel(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part) {
        int hits = Math.max(1, (int) Math.round(interpolatedPower(part, source)));
        double tierRatio = (part.value() == null || part.value().isEmpty() || part.value().getFirst() == null)
                ? 0.25
                : part.value().getFirst();
        double encoded = DefaultStatusEngine.encodeFunnelValue(hits, tierRatio);
        SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, "Funnel");
        String label = status == null ? "SpecialStatus.Funnel" : status.label();
        int id = status == null ? fallbackStatusId("Funnel") : status.id();
        String category = status == null ? "Funnel" : status.limitCategory();
        EffectExitCond exitCond = exitCondFromLifecycle(part);
        int remaining = remainingFromLifecycle(part);
        for (int target : resolveTargets(ctx, st, source, part)) {
            statusEngine.apply(ctx, st, new StatusApplication(
                    id, label, encoded, remaining, source.ownerIndex(), target,
                    source.fromPassive(), exitCond, category));
        }
    }

    private void applyResourceGaugeBuff(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.ResourceGaugeBuff gaugeBuff) {
        String key = gaugeBuff.gaugeKey();
        double rawAmount = interpolatedPower(part, source);
        if (rawAmount == 0.0 && part.value() != null && !part.value().isEmpty() && part.value().getFirst() != null) {
            rawAmount = part.value().getFirst();
        }
        int delta = Math.max(1, (int) Math.round(rawAmount));
        for (int target : resolveTargets(ctx, st, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            switch (key) {
                case "Morale" -> st.setMorale(target, Math.max(0, st.morale(target) + delta));
                case "Motivation" -> st.setMotivation(target, Math.max(0, st.motivation(target) + delta));
                case "FireMark" -> st.setFireMark(target, Math.max(0, st.fireMark(target) + delta));
                case "IceMark" -> st.setIceMark(target, Math.max(0, st.iceMark(target) + delta));
                default -> st.setSpecialGauge(target, Math.max(0, st.specialGauge(target) + delta));
            }
            SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, key);
            if (status != null) {
                statusEngine.apply(ctx, st, new StatusApplication(
                        status.id(),
                        status.label(),
                        delta,
                        remainingFromLifecycle(part),
                        source.ownerIndex(),
                        target,
                        source.fromPassive(),
                        exitCondFromLifecycle(part),
                        status.limitCategory()));
            }
        }
    }

    private void applyAmplifier(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.BuffDebuffAmplifier amplifier) {
        String type = title(amplifier.mode().name());
        for (int target : resolveTargets(ctx, st, source, part)) {
            statusEngine.apply(ctx, st, buildApplication(ctx, source, part, target, type, type, false));
        }
    }

    private void applyAdditionalHitTrigger(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.AdditionalHitTrigger trigger) {
        String type = trigger.sourceSkillType().isBlank()
                ? "AdditionalHitOn" + trigger.triggerEvent()
                : trigger.sourceSkillType();
        SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, type);
        String label = status == null ? "SpecialStatus." + type : status.label();
        int id = status == null ? fallbackStatusId(type) : status.id();
        String category = status == null ? type : status.limitCategory();
        double val = interpolatedPower(part, source);
        if (val == 0.0) {
            val = 1.0;
        }
        for (int target : resolveTargets(ctx, st, source, part)) {
            statusEngine.apply(ctx, st, new StatusApplication(
                    id, label, val, remainingFromLifecycle(part), source.ownerIndex(), target,
                    source.fromPassive(), exitCondFromLifecycle(part), category));
        }
    }

    private void applyDestructionRate(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.DestructionRateModifier primitive) {
        String mode = primitive.mode().name();
        if ("DP_BREAK".equals(mode)) {
            if (st.enemyDp() > 0.0) {
                st.setEnemyDp(0.0);
                st.setBroken(true);
            }
            return;
        }
        if ("FIXED_HP_DAMAGE_RATE".equals(mode)) {
            double rate = interpolatedPower(part, source);
            st.setEnemyHp(Math.max(0.0, st.enemyHp() * (1.0 - Math.max(0.0, rate))));
            return;
        }
        String type = destructionType(mode);
        for (int target : resolveTargets(ctx, st, source, part)) {
            statusEngine.apply(ctx, st, buildApplication(ctx, source, part, target, type, type, true));
        }
    }

    private void applyAdditionalTurn(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part) {
        for (int target : resolveTargets(ctx, st, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            st.setExtraTurnMask(st.extraTurnMask() | (1 << target));
            SpecialStatusIr status = findStatus(ctx.statusCatalog(), "AdditionalTurn", List.of("AdditionalTurn"));
            int id = status == null ? 244000020 : status.id();
            String label = status == null ? "SpecialStatus.AdditionalTurn" : status.label();
            String category = status == null ? "AdditionalTurn" : status.limitCategory();
            EffectLifecycleIr lifecycle = part.lifecycle();
            EffectExitCond exitCond = lifecycle == null ? EffectExitCond.NONE : lifecycle.exitCond();
            if (exitCond == EffectExitCond.NONE) {
                exitCond = EffectExitCond.PLAYER_TURN_END;
            }
            statusEngine.apply(ctx, st, new StatusApplication(
                    id,
                    label,
                    interpolatedPower(part, source),
                    remainingFromLifecycle(part),
                    source.ownerIndex(),
                    target,
                    source.fromPassive(),
                    exitCond,
                    category));
        }
    }

    private void applyTokenEffect(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.TokenEffect primitive) {
        String mode = primitive.mode().name();
        for (int target : resolveTargets(ctx, st, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            int current = st.token(target);
            if ("SET".equals(mode)) {
                int delta = Math.max(1, (int) Math.round(interpolatedPower(part, source)));
                st.setToken(target, clampInt(current + delta, 0, ctx.config().maxToken()));
            } else if ("DOWN".equals(mode)) {
                int delta = Math.max(1, (int) Math.round(interpolatedPower(part, source)));
                st.setToken(target, Math.max(0, current - delta));
            } else {
                statusEngine.apply(ctx, st, buildApplication(
                        ctx, source, part, target, "Token" + title(mode), "Token" + title(mode)));
            }
        }
    }

    private void applyHealDp(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.HealDp primitive) {
        String mode = primitive.mode().name();
        for (int target : resolveTargets(ctx, st, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            PartyMember member = ctx.party().get(target);
            double maxDp = member.stats().maxDp();
            if ("FLAT".equals(mode) || "REVIVE_FLAT".equals(mode)) {
                double value = part.value().isEmpty() ? interpolatedPower(part, source) : part.value().getFirst();
                st.setDp(target, Math.min(maxDp, st.dp(target) + value));
                if ("REVIVE_FLAT".equals(mode) && st.hp(target) <= 0.0) {
                    st.setHp(target, 1.0);
                }
            } else if ("RATE".equals(mode) || "REVIVE_RATE".equals(mode)) {
                double value = maxDp * interpolatedPower(part, source);
                st.setDp(target, Math.min(maxDp, st.dp(target) + value));
                if ("REVIVE_RATE".equals(mode) && st.hp(target) <= 0.0) {
                    st.setHp(target, Math.max(1.0, member.stats().maxHp() * 0.1));
                }
            } else if (!"BY_DAMAGE".equals(mode) && !"HYDE_FEELER_HEAL".equals(mode)) {
                statusEngine.apply(ctx, st, buildApplication(
                        ctx, source, part, target, "HealDp" + title(mode), "HealDp" + title(mode)));
            }
        }
    }

    private void applyStatParam(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.StatParamModifier primitive) {
        String type = statType(primitive.stat(), primitive.increase(), primitive.percentage());
        boolean scalePercent = primitive.percentage();
        for (int target : resolveTargets(ctx, st, source, part)) {
            statusEngine.apply(ctx, st, buildApplication(ctx, source, part, target, type, type, scalePercent));
        }
    }

    private void applyDispel(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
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
        for (int target : resolveTargets(ctx, st, source, part)) {
            statusEngine.dispel(ctx, st, target, buffs, debuffs, Math.max(0, maxCount));
        }
    }

    private void applySkillCount(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.SkillCountModifier primitive) {
        String mode = primitive.mode().name();
        for (int target : resolveTargets(ctx, st, source, part)) {
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            if ("HEAL_USED_COUNT".equals(mode) || "CONSUME_USED_COUNT".equals(mode)) {
                PartyMember member = ctx.party().get(target);
                for (int skillIndex = 0; skillIndex < member.skills().size(); skillIndex++) {
                    SkillLoadout loadout = member.skills().get(skillIndex);
                    int use = st.skillUse(target, skillIndex);
                    if (use < 0) {
                        continue;
                    }
                    if ("HEAL_USED_COUNT".equals(mode)) {
                        int maximum = Math.max(0, loadout.useCount());
                        st.setSkillUse(target, skillIndex, Math.min(maximum, use + 1));
                    } else {
                        st.setSkillUse(target, skillIndex, Math.max(0, use - 1));
                    }
                }
            } else {
                statusEngine.apply(ctx, st, buildApplication(
                        ctx, source, part, target, "SkillCount" + title(mode), "SkillCount" + title(mode)));
            }
        }
    }

    private StatusApplication buildApplication(
            BattleContext ctx,
            EffectSource source,
            CompiledSkillPart part,
            int target,
            String type,
            String fallbackType) {
        return buildApplication(ctx, source, part, target, type, fallbackType, false);
    }

    /**
     * 构造状态申请；编译数据中的常规百分比效果以小数存储，入池前按百分点放大。
     */
    private StatusApplication buildApplication(
            BattleContext ctx,
            EffectSource source,
            CompiledSkillPart part,
            int target,
            String type,
            String fallbackType,
            boolean scalePercent) {
        SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, type);
        String label = status == null ? "SpecialStatus." + fallbackType : status.label();
        int id = status == null ? fallbackStatusId(fallbackType) : status.id();
        String category = status == null ? fallbackType : status.limitCategory();
        double value = interpolatedPower(part, source);
        if (scalePercent) {
            value *= 100.0;
        }
        return new StatusApplication(
                id,
                label,
                value,
                remainingFromLifecycle(part),
                source.ownerIndex(),
                target,
                source.fromPassive(),
                exitCondFromLifecycle(part),
                category);
    }

    private static SpecialStatusIr resolveStatus(
            StatusCatalog catalog,
            CompiledSkillPart part,
            String type) {
        for (String label : part.specialStatusLabels()) {
            SpecialStatusIr byLabel = catalog.findByLabel(label).orElse(null);
            if (byLabel != null) {
                return byLabel;
            }
            List<SpecialStatusIr> byType = catalog.findByType(label);
            if (!byType.isEmpty()) {
                return byType.getFirst();
            }
        }
        SpecialStatusIr byLabel = catalog.findByLabel("SpecialStatus." + type).orElse(null);
        if (byLabel != null) {
            return byLabel;
        }
        List<SpecialStatusIr> byType = catalog.findByType(type);
        return byType.isEmpty() ? null : byType.getFirst();
    }

    private static SpecialStatusIr findStatus(
            StatusCatalog catalog,
            String type,
            List<String> labels) {
        for (String label : labels) {
            SpecialStatusIr found = catalog.findByLabel(label).orElse(null);
            if (found != null) {
                return found;
            }
            List<SpecialStatusIr> byType = catalog.findByType(label);
            if (!byType.isEmpty()) {
                return byType.getFirst();
            }
        }
        SpecialStatusIr byLabel = catalog.findByLabel("SpecialStatus." + type).orElse(null);
        if (byLabel != null) {
            return byLabel;
        }
        List<SpecialStatusIr> byType = catalog.findByType(type);
        return byType.isEmpty() ? null : byType.getFirst();
    }

    private static int fallbackStatusId(String type) {
        return Math.abs(type.hashCode()) % 100_000 + 900_000;
    }

    private static double interpolatedPower(CompiledSkillPart part, EffectSource source) {
        List<Double> power = part.power();
        if (power.isEmpty()) {
            if (!part.value().isEmpty() && part.value().getFirst() != null) {
                return part.value().getFirst();
            }
            return 0.0;
        }
        if (part.primitive() instanceof EffectPrimitive.DefenseModifier defense
                && defense.mode().name().equals("BORDER_REF_PARAM_DOWN")
                && allZeroPower(power)) {
            return part.dv();
        }
        double first = power.getFirst() == null ? 0.0 : power.getFirst();
        if (power.size() >= 2 && power.get(1) != null && power.get(1) > 0.0) {
            double level = Math.max(1, source.skillLevel());
            double ratio = Math.min(1.0, (level - 1) / 9.0);
            return first + (power.get(1) - first) * ratio;
        }
        return first;
    }

    private static EffectExitCond exitCondFromLifecycle(CompiledSkillPart part) {
        if (part.lifecycle() == null) {
            return EffectExitCond.NONE;
        }
        return part.lifecycle().exitCond();
    }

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

    private static List<Integer> resolveTargets(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part) {
        TargetType targetType = part.targetType();
        if (targetType == TargetType.SELF) {
            return List.of(source.ownerIndex() >= 0 && source.ownerIndex() < ctx.partySize()
                    ? source.ownerIndex() : BattleRuntimeState.ENEMY_TARGET_INDEX);
        }
        if (targetType == TargetType.ALLY_SINGLE || targetType == TargetType.ALLY_SINGLE_WITHOUT_SELF) {
            if (source.targetIndex() >= 0 && source.targetIndex() < ctx.partySize()) {
                return List.of(source.targetIndex());
            }
            return List.of(source.ownerIndex());
        }
        if (targetType == TargetType.ALLY_FRONT || targetType == TargetType.ALLY_FRONT_WITHOUT_SELF) {
            return frontMembers(ctx, st, targetType == TargetType.ALLY_FRONT_WITHOUT_SELF ? source.ownerIndex() : -1);
        }
        if (targetType == TargetType.ALLY_SUB) {
            return subMembers(ctx, st);
        }
        if (targetType == TargetType.ALLY_ALL
                || targetType == TargetType.ALLY_ALL_WITHOUT_SELF
                || targetType == TargetType.BOTH_FRONT_AND_SUB
                || targetType == TargetType.FIELD) {
            return allMembers(ctx, targetType == TargetType.ALLY_ALL_WITHOUT_SELF ? source.ownerIndex() : -1);
        }
        if (targetType == TargetType.MINIMUM_DP || targetType == TargetType.MAXIMUM_DP) {
            return List.of(extremeDpMember(ctx, st, targetType == TargetType.MINIMUM_DP));
        }
        if (targetType == TargetType.SINGLE
                || targetType == TargetType.ALL
                || targetType == TargetType.NONE) {
            if (isDebuff(part) || source.ownerIndex() == BattleRuntimeState.ENEMY_TARGET_INDEX) {
                return List.of(BattleRuntimeState.ENEMY_TARGET_INDEX);
            }
            if (targetType == TargetType.ALL) {
                return List.of();
            }
            if (targetType == TargetType.SINGLE) {
                if (source.targetIndex() >= 0 && source.targetIndex() < ctx.partySize()) {
                    return List.of(source.targetIndex());
                }
                if (source.ownerIndex() >= 0 && source.ownerIndex() < ctx.partySize()) {
                    return List.of(source.ownerIndex());
                }
                return List.of();
            }
            return List.of();
        }
        return List.of(BattleRuntimeState.ENEMY_TARGET_INDEX);
    }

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

    private static List<Integer> frontMembers(BattleContext ctx, MutableBattleState st, int exclude) {
        int limit = Math.min(BattleRuntimeState.FRONT_SLOTS, ctx.partySize());
        if (limit == 0) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>(limit);
        for (int position = 0; position < limit; position++) {
            int member = st.order(position);
            if (member >= 0 && member < ctx.partySize() && member != exclude) {
                result.add(member);
            }
        }
        return result;
    }

    private static List<Integer> subMembers(BattleContext ctx, MutableBattleState st) {
        int limit = Math.min(BattleRuntimeState.PARTY_SLOTS, ctx.partySize());
        int capacity = Math.max(0, limit - BattleRuntimeState.FRONT_SLOTS);
        if (capacity == 0) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>(capacity);
        for (int position = BattleRuntimeState.FRONT_SLOTS; position < limit; position++) {
            int member = st.order(position);
            if (member >= 0 && member < ctx.partySize()) {
                result.add(member);
            }
        }
        return result;
    }

    private static List<Integer> allMembers(BattleContext ctx, int exclude) {
        int capacity = ctx.partySize() - (exclude >= 0 && exclude < ctx.partySize() ? 1 : 0);
        if (capacity <= 0) {
            return List.of();
        }
        List<Integer> result = new ArrayList<>(capacity);
        for (int member = 0; member < ctx.partySize(); member++) {
            if (member != exclude) {
                result.add(member);
            }
        }
        return result;
    }

    private static boolean allZeroPower(List<Double> power) {
        for (int index = 0; index < power.size(); index++) {
            Double value = power.get(index);
            if (value != null && value != 0.0) {
                return false;
            }
        }
        return true;
    }

    private static int extremeDpMember(BattleContext ctx, MutableBattleState st, boolean minimum) {
        int best = 0;
        double bestValue = st.dp(0);
        for (int member = 1; member < ctx.partySize(); member++) {
            double value = st.dp(member);
            if ((minimum && value < bestValue) || (!minimum && value > bestValue)) {
                best = member;
                bestValue = value;
            }
        }
        return best;
    }

    private static String direction(String mode) {
        return mode.contains("DOWN") ? "Down" : "Up";
    }

    private static String attackType(EffectPrimitive.AttackModifier modifier) {
        return switch (modifier.mode()) {
            case ATTACK_UP_INCLUDE_NORMAL -> "AttackUpIncludeNormal";
            case ATTACK_UP_ONLY_NORMAL -> "AttackUpOnlyNormal";
            default -> "Attack" + direction(modifier.mode().name());
        };
    }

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

    private static String criticalType(String mode) {
        return switch (mode) {
            case "RATE_UP" -> "CriticalRateUp";
            case "RATE_DOWN" -> "CriticalRateDown";
            case "DAMAGE_UP" -> "CriticalDamageUp";
            case "DAMAGE_DOWN" -> "CriticalDamageDown";
            default -> "CriticalRateUp";
        };
    }

    private static String zoneType(String mode) {
        return switch (mode) {
            case "SAND_STORM_ZONE" -> "SandStormZone";
            case "RICE_FIELD_ZONE" -> "RiceFieldZone";
            case "REVIVE_TERRITORY" -> "ReviveTerritory";
            case "SUMMERS_END_TERRITORY" -> "SummersEndTerritory";
            default -> "Zone";
        };
    }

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

    private static String statType(StatTarget stat, boolean increase, boolean percentage) {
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

    private static int clampInt(int value, int minimum, int maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }
}
