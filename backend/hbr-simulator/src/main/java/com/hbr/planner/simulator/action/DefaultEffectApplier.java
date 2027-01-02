package com.hbr.planner.simulator.action;

import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.model.ir.AttackModMode;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.DefenseUtilityMode;
import com.hbr.planner.model.ir.DestructionModMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.SkillCountMode;
import com.hbr.planner.model.ir.SkillFormMode;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.model.ir.StatTarget;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.model.ir.TokenModMode;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.ElementTranscendenceConfig;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.ProbabilisticMode;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnEventLog;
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

    /** OD 启动瞬间触发的 SP 回复允许突破自然上限后的硬上限（与开 OD 基础回复对齐）。 */
    private static final int OVERDRIVE_OVERCAP_MAX_SP = 99;

    private final StatusEngine statusEngine;
    // 缓存默认实现引用，避免测试加载多个 StatusEngine 实现后退化为多态分派影响 C2 内联。
    private final DefaultStatusEngine defaultStatusEngine;

    public DefaultEffectApplier(StatusEngine statusEngine) {
        this.statusEngine = Objects.requireNonNull(statusEngine, "statusEngine must not be null");
        this.defaultStatusEngine = statusEngine instanceof DefaultStatusEngine concrete ? concrete : null;
    }

    private void applyStatus(BattleContext ctx, MutableBattleState st, StatusApplication application) {
        if (defaultStatusEngine != null) {
            defaultStatusEngine.apply(ctx, st, application);
        } else {
            statusEngine.apply(ctx, st, application);
        }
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
            case EffectPrimitive.SkillAttack skillAttack -> {
                if (skillAttack.variant() == com.hbr.planner.model.ir.AttackVariant.DOUBLE_ACTION_ATTACK) {
                    applyDoubleActionAttackStatus(ctx, st, source, part);
                }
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
                applyModifier(
                        ctx,
                        st,
                        source,
                        part,
                        attackType(modifier),
                        true,
                        modifier.mode() == AttackModMode.ATTACK_UP_PER_TOKEN
                                || modifier.mode() == AttackModMode.ATTACK_UP_BY_TOKEN);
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
            case EffectPrimitive.DefenseUtility utility ->
                    applyDefenseUtility(ctx, st, source, part, utility);
            case EffectPrimitive.StatusAilment ailment ->
                    applyStatusAilment(ctx, st, source, part, ailment);
            case EffectPrimitive.AdditionalHitTrigger trigger -> applyAdditionalHitTrigger(ctx, st, source, part, trigger);
            case EffectPrimitive.SkillFormControl formControl ->
                    applySkillFormControl(ctx, st, source, part, formControl);
            case EffectPrimitive.EnemyShieldAndSummon gimmick ->
                    applyEnemyShieldAndSummon(ctx, st, source, part, gimmick, log);
            case EffectPrimitive.ExplicitNoOp ignored -> {
                // 编译器已显式标记的空操作，无需处理。
            }
        }
    }

    private void applyEnemyShieldAndSummon(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.EnemyShieldAndSummon gimmick,
            List<TurnLogEntry> log) {
        EnemyGimmickMode mode = gimmick.mode();
        if (mode == EnemyGimmickMode.SUMMON) {
            String summonLabel = part.summonEnemyLabel();
            if (summonLabel == null || summonLabel.isBlank()) {
                return;
            }
            EnemySetup summonSetup = ctx.summonCatalog().get(summonLabel);
            if (summonSetup == null) {
                return;
            }
            int slot = st.summonEnemy(summonSetup);
            if (slot >= 0 && log != null) {
                log.add(new TurnEventLog(
                        "SUMMON",
                        st.turn(),
                        st.subTurn(),
                        st.turnKind(),
                        "敌方召唤 " + summonSetup.label() + " 至槽位 " + slot));
            }
            return;
        }
        if (mode == EnemyGimmickMode.IGNORE_ESHIELD_ELEMENT) {
            // 无视属性护盾属性由 DefaultActionResolver 在攻击结算阶段处理，此处保持安全空操作。
            return;
        }
        List<Integer> slots = resolveGimmickEnemySlots(ctx, st, source, part);
        switch (mode) {
            case REVIVE_ESHIELD -> {
                double power = interpolatedPower(part, source);
                for (int slot : slots) {
                    EnemySetup setup = ctx.enemySetupForSlot(st.enemyLabel(slot));
                    int layers;
                    if (setup.elementShield() != null && !setup.elementShield().elements().isEmpty()) {
                        // 护盾层数与 EnemyTurnExecutor、BattleSimulator 保持一致，取护盾属性个数。
                        layers = setup.elementShield().elements().size();
                    } else if (part.elements() != null && !part.elements().isEmpty()) {
                        layers = part.elements().size();
                    } else if (power > 0.0) {
                        layers = Math.max(1, (int) Math.round(power));
                    } else {
                        layers = 1;
                    }
                    st.setEnemyElementShieldRemaining(slot, layers);
                    if (log != null) {
                        log.add(new TurnEventLog(
                                "REVIVE_ESHIELD",
                                st.turn(),
                                st.subTurn(),
                                st.turnKind(),
                                "敌方槽位 " + slot + " 复苏属性护盾至 " + layers + " 层"));
                    }
                }
            }
            case HEAL_ESHIELD -> {
                int delta = healShieldDelta(part, source);
                for (int slot : slots) {
                    EnemySetup setup = ctx.enemySetupForSlot(st.enemyLabel(slot));
                    int next = st.enemyElementShieldRemaining(slot) + delta;
                    if (setup != null && setup.elementShield() != null
                            && !setup.elementShield().elements().isEmpty()) {
                        next = Math.min(setup.elementShield().elements().size(), next);
                    }
                    st.setEnemyElementShieldRemaining(slot, next);
                    if (log != null) {
                        log.add(new TurnEventLog(
                                "HEAL_ESHIELD",
                                st.turn(),
                                st.subTurn(),
                                st.turnKind(),
                                "敌方槽位 " + slot + " 回复属性护盾至 " + next + " 层"));
                    }
                }
            }
            case COUNTDOWN_START -> {
                int turns = countdownTurns(part, source);
                for (int slot : slots) {
                    st.setEnemyCountdownTurn(slot, turns);
                    if (log != null) {
                        log.add(new TurnEventLog(
                                "COUNTDOWN_START",
                                st.turn(),
                                st.subTurn(),
                                st.turnKind(),
                                "敌方槽位 " + slot + " 启动倒计时，回合数 " + turns));
                    }
                }
            }
            default -> {
                // SUMMON 与 IGNORE_ESHIELD_ELEMENT 已在上方处理并提前返回。
            }
        }
    }

    /** 解析机关作用的有效存活敌方槽位；目标列表无敌方槽位时按目标类型回退到单体敌方解析。 */
    private static List<Integer> resolveGimmickEnemySlots(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part) {
        List<Integer> slots = new ArrayList<>();
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            addAliveEnemySlot(st, target, slots);
        }
        if (slots.isEmpty() && part.targetType() != TargetType.NONE) {
            for (int target : resolveSingleEnemyTarget(st, source.targetIndex())) {
                addAliveEnemySlot(st, target, slots);
            }
        }
        return slots;
    }

    /** 将敌方目标索引转换为有效存活槽位并加入列表（去重）。 */
    private static void addAliveEnemySlot(MutableBattleState st, int target, List<Integer> slots) {
        if (!BattleRuntimeState.isEnemyTarget(target)) {
            return;
        }
        int slot = BattleRuntimeState.enemySlotFromTargetIndex(target);
        if (slot >= 0 && slot < BattleRuntimeState.MAX_ENEMY_SLOTS
                && st.enemyAlive(slot) && !slots.contains(slot)) {
            slots.add(slot);
        }
    }

    /** 属性护盾回复量：优先插值威力，其次首个正数 value，兜底为 1。 */
    private static int healShieldDelta(CompiledSkillPart part, EffectSource source) {
        double power = interpolatedPower(part, source);
        if (power > 0.0) {
            return Math.max(1, (int) Math.round(power));
        }
        if (!part.value().isEmpty() && part.value().getFirst() != null && part.value().getFirst() > 0.0) {
            return Math.max(1, (int) Math.round(part.value().getFirst()));
        }
        return 1;
    }

    /** 倒计时回合数：优先插值威力，其次 value、生命周期 exitVal，兜底为 1。 */
    private static int countdownTurns(CompiledSkillPart part, EffectSource source) {
        double power = interpolatedPower(part, source);
        if (power > 0.0) {
            return Math.max(1, (int) Math.round(power));
        }
        if (!part.value().isEmpty() && part.value().getFirst() != null && part.value().getFirst() > 0.0) {
            return Math.max(1, (int) Math.round(part.value().getFirst()));
        }
        if (part.lifecycle() != null && part.lifecycle().exitVal() != null) {
            for (Integer exitVal : part.lifecycle().exitVal()) {
                if (exitVal != null && exitVal > 0) {
                    return Math.max(1, exitVal);
                }
            }
        }
        return 1;
    }

    /** 异常状态施加：确定性异常必中，概率异常按悲观/乐观口径与施法者阵营过滤，并接入敌方减益守护与幼体化层数。 */
    private void applyStatusAilment(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.StatusAilment ailment) {
        double prob = interpolatedPower(part, source);
        boolean deterministic = !ailment.random() || (!part.power().isEmpty() && prob >= 1.0);
        boolean fromEnemy = BattleRuntimeState.isEnemyTarget(source.ownerIndex());
        if (!deterministic) {
            if (ctx.probabilisticMode() == ProbabilisticMode.OPTIMISTIC) {
                if (fromEnemy) {
                    // 乐观口径假定敌方概率异常不触发。
                    return;
                }
            } else if (!fromEnemy) {
                // 悲观口径不依赖我方概率异常命中敌方。
                return;
            }
        }
        String type = ailment.ailmentKey().isBlank() ? ailment.sourceSkillType() : ailment.ailmentKey();
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            // 敌方异常作用于我方成员前先尝试消费减益守护。
            if (fromEnemy
                    && defaultStatusEngine != null
                    && target >= 0
                    && target < ctx.partySize()
                    && defaultStatusEngine.tryConsumeDebuffGuard(ctx, st, target)) {
                continue;
            }
            StatusApplication app = buildApplication(ctx, source, part, target, type, type, false);
            if ("Infantilized".equalsIgnoreCase(type)
                    && ((target >= 0 && target < ctx.partySize()) || BattleRuntimeState.isEnemyTarget(target))) {
                int delta = 1;
                if (!part.value().isEmpty() && part.value().getFirst() != null && part.value().getFirst() > 0.0) {
                    delta = Math.max(1, (int) Math.round(part.value().getFirst()));
                }
                st.setInfantilizedLevel(target, st.infantilizedLevel(target) + delta);
            }
            applyStatus(ctx, st, app);
        }
    }

    /** 技能形态控制：将分支或 strval 指定的目标技能写入运行时形态覆盖表。 */
    private void applySkillFormControl(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.SkillFormControl formControl) {
        if (source.skillId() <= 0) {
            return;
        }
        int overrideSkillId;
        if (!part.branches().isEmpty()) {
            CompiledSkill selected = null;
            if (formControl.mode() == SkillFormMode.SKILL_SWITCH
                    && source.selectedElement() != null
                    && !source.selectedElement().isBlank()) {
                // 属性切换优先选取部位属性匹配当前选取属性的分支。
                List<String> required = List.of(source.selectedElement());
                for (CompiledSkill branch : part.branches()) {
                    if (branch != null && skillMatchesElements(branch, required)) {
                        selected = branch;
                        break;
                    }
                }
            }
            if (selected == null) {
                DslStateAdapter.SubjectScope branchScope = null;
                for (CompiledSkill branch : part.branches()) {
                    if (branch == null) {
                        continue;
                    }
                    if (branch.cond().isBlank()) {
                        selected = branch;
                        break;
                    }
                    if (branchScope == null) {
                        branchScope = DslStateAdapter.openScope(ctx, st);
                    }
                    if (DSL_EVALUATOR.evaluate(branch.cond(), branchScope.stateFor(source.ownerIndex()))) {
                        selected = branch;
                        break;
                    }
                }
                if (selected == null) {
                    selected = part.branches().getFirst();
                }
            }
            overrideSkillId = selected != null ? selected.id() : 0;
        } else if (part.strval() != null
                && !part.strval().isEmpty()
                && part.strval().getFirst() != null
                && part.strval().getFirst() > 0) {
            overrideSkillId = part.strval().getFirst();
        } else {
            return;
        }
        if (overrideSkillId <= 0 || overrideSkillId == source.skillId()) {
            return;
        }
        List<Integer> targets = resolveTargets(ctx, st, source, part);
        if (targets.isEmpty()) {
            if (source.ownerIndex() >= 0 && source.ownerIndex() < ctx.partySize()) {
                st.setSkillFormOverride(source.ownerIndex(), source.skillId(), overrideSkillId);
            }
            return;
        }
        for (int tIdx = 0; tIdx < targets.size(); tIdx++) {
            int target = targets.get(tIdx);
            if (target >= 0 && target < ctx.partySize()) {
                st.setSkillFormOverride(target, source.skillId(), overrideSkillId);
            }
        }
    }

    private void applyModifySp(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.ModifySp primitive) {
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            String mode = primitive.mode().name();
            switch (mode) {
                case "HEAL", "HEAL_ON_PRE_TURN", "HEAL_BY_TOKEN" -> {
                    double amount = interpolatedPower(part, source);
                    if ("HEAL_BY_TOKEN".equals(mode)) {
                        // 按施法者自身 Token 数结算回复量。
                        amount *= tokenCount(ctx, st, source.ownerIndex());
                    }
                    // 部位自带的上限值大于全局上限时以部位值为准，用于突破 maxSp 的回复。
                    int maxSp = ctx.config().maxSp();
                    int spCap = (part.value() != null && !part.value().isEmpty()
                            && part.value().getFirst() != null && part.value().getFirst() > maxSp)
                            ? (int) Math.round(part.value().getFirst()) : maxSp;
                    if (source.timing() == EffectTiming.ON_OVERDRIVE_START) {
                        // OD 启动被动回复的 SP 与开 OD 基础 SP 回复一致，允许突破 maxSp 至 99。
                        spCap = Math.max(spCap, OVERDRIVE_OVERCAP_MAX_SP);
                    }
                    int delta = (int) Math.round(amount);
                    int cur = st.sp(target);
                    // 仅在未达上限且回复量为正时回复：负 SP 不向上夹紧到 0，已超上限的 SP 也不被截断。
                    if (delta > 0 && cur < spCap) {
                        st.setSp(target, Math.min(spCap, cur + delta));
                    }
                }
                case "DAMAGE", "SPECIFY_DAMAGE" -> {
                    double amount = interpolatedPower(part, source);
                    st.setSp(target, clampInt(st.sp(target) - (int) Math.round(amount), 0, ctx.config().maxSp()));
                }
                case "SPECIFY", "OVERWRITE" -> {
                    int value = (int) Math.round(interpolatedPower(part, source));
                    st.setSp(target, clampInt(value, 0, ctx.config().maxSp()));
                }
                case "REDUCE_COST" -> applyStatus(ctx, st, buildApplication(
                        ctx, source, part, target, "ReduceSp", "ReduceSp"));
                default -> applyStatus(ctx, st, buildApplication(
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
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            String mode = primitive.mode().name();
            double value = interpolatedPower(part, source);
            if ("POINT_UP".equals(mode) || "POINT_UP_BY_TOKEN".equals(mode)) {
                double delta = value * 100.0;
                if ("POINT_UP_BY_TOKEN".equals(mode)) {
                    // 按施法者自身 Token 数缩放 OD 回复量。
                    delta *= tokenCount(ctx, st, source.ownerIndex());
                }
                st.setOdGauge(st.odGauge() + delta);
            } else if ("POINT_DOWN".equals(mode)) {
                st.setOdGauge(Math.max(0.0, st.odGauge() - value * 100.0));
            } else if ("POINT_UP_BY_HIT".equals(mode)) {
                if (source.fromPassive()
                        && target >= 0
                        && target < ctx.partySize()
                        && ctx.party().get(target).equipment().odEarringPercent() > 0.0) {
                    // 目标已启用快捷 OD 耳环时跳过 DRIVE 耳环类按 Hit 提升 OD 的被动，防重复叠加。
                    continue;
                }
                // DRIVE 耳环等按 Hit 数提升 OD 上升量的效果取最高档位，并显式换算为百分点入池。
                double raw = part.power().size() >= 2
                        ? Math.max(
                                part.power().get(0) == null ? 0.0 : part.power().get(0),
                                part.power().get(1) == null ? 0.0 : part.power().get(1))
                        : value;
                SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, "OverDrivePointPerHitUp");
                String label = status == null ? "SpecialStatus.OverDrivePointPerHitUp" : status.label();
                int id = status == null ? fallbackStatusId("OverDrivePointPerHitUp") : status.id();
                String category = status == null ? "OverDrivePointPerHitUp" : status.limitCategory();
                applyStatus(ctx, st, new StatusApplication(
                        id,
                        label,
                        raw * 100.0,
                        remainingFromLifecycle(part),
                        source.ownerIndex(),
                        target,
                        source.fromPassive(),
                        exitCondFromLifecycle(part),
                        category,
                        partElementMask(part)));
            } else {
                applyStatus(ctx, st, buildApplication(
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
        applyModifier(ctx, st, source, part, type, scalePercent, false);
    }

    /**
     * 施加修正状态；{@code scaleByToken} 为真时按施法者当前 Token 数缩放效果值。
     */
    private void applyModifier(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            String type,
            boolean scalePercent,
            boolean scaleByToken) {
        List<Integer> targets = resolveTargets(ctx, st, source, part);
        if (targets.isEmpty()) {
            return;
        }
        int ownerTokens = scaleByToken ? tokenCount(ctx, st, source.ownerIndex()) : 1;
        if (scaleByToken && ownerTokens == 0) {
            // 施法者 Token 数为 0 时既不施加状态，也不空消耗放大器。
            return;
        }
        boolean isAttackBuff = !source.fromPassive()
                && (type.startsWith("AttackUp") || "Charge".equals(type) || "BuffCharge".equals(type));
        boolean isDefenseDebuff = "DefenseDown".equals(type);
        boolean isAnyDebuff = isDefenseDebuff
                || "Fragile".equals(type)
                || type.startsWith("ResistDown")
                || "AttackDown".equals(type);
        boolean isCritRateBuff = !source.fromPassive()
                && ("CriticalRateUp".equals(type) || "ElementCriticalRateUp".equals(type));
        boolean isEnemySourcedDebuff = (isAnyDebuff || isDebuff(part))
                && BattleRuntimeState.isEnemyTarget(source.ownerIndex());
        DefaultStatusEngine.AmplifierEffect amp = (isAttackBuff || isAnyDebuff)
                ? DefaultStatusEngine.consumeAndComputeAmplifier(
                        ctx, st, source.ownerIndex(), isAttackBuff, isDefenseDebuff, isAnyDebuff)
                : new DefaultStatusEngine.AmplifierEffect(1.0, 0);
        for (int tIdx = 0; tIdx < targets.size(); tIdx++) {
            int target = targets.get(tIdx);
            // 敌方对我方施加减益前检查并消费 DebuffGuard，不影响我方对敌减益与自施状态。
            if (isEnemySourcedDebuff
                    && defaultStatusEngine != null
                    && target >= 0
                    && target < ctx.partySize()
                    && defaultStatusEngine.tryConsumeDebuffGuard(ctx, st, target)) {
                continue;
            }
            StatusApplication app = buildApplication(ctx, source, part, target, type, type, scalePercent);
            if (!source.fromPassive() && scalePercent && (isAttackBuff || isAnyDebuff || isCritRateBuff)) {
                app = applyOrbAndOverDiff(ctx, st, source, part, type, app);
            }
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
                        app.limitCategory(),
                        app.elementMask());
            }
            if (scaleByToken) {
                app = scaleValue(app, ownerTokens);
            }
            applyStatus(ctx, st, app);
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
        applyStatus(ctx, st, buildApplication(ctx, source, part, targets.getFirst(), type, type, false));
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
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            if ("HEAL".equals(mode)) {
                double amount = interpolatedPower(part, source);
                st.setEp(target, clampInt(st.ep(target) + (int) Math.round(amount), 0, maxEp));
            } else {
                applyStatus(ctx, st, buildApplication(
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
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            applyStatus(ctx, st, new StatusApplication(
                    id, label, encoded, remaining, source.ownerIndex(), target,
                    source.fromPassive(), exitCond, category, partElementMask(part)));
        }
    }

    private void applyResourceGaugeBuff(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.ResourceGaugeBuff gaugeBuff) {
        String key = gaugeBuff.gaugeKey();
        if ("ReinforcedMode".equalsIgnoreCase(key)) {
            // 沉浸（强化模式）独立结算：只置位模式与属性，不写入任何资源槽状态。
            applyReinforcedMode(ctx, st, source, part);
            return;
        }
        if ("Inscription".equalsIgnoreCase(key)) {
            // 铭刻作用于敌方，不走资源槽累加，也不重置已累积的铭刻伤害与命中数。
            applyInscription(ctx, st, source, part);
            return;
        }
        if ("ElementGaugeUp".equalsIgnoreCase(key)) {
            if (!ctx.elementTranscendence().isActive()) {
                return;
            }
            double delta = interpolatedPower(part, source);
            if (delta == 0.0 && part.value() != null && !part.value().isEmpty() && part.value().getFirst() != null) {
                delta = part.value().getFirst();
            }
            double normalizedDelta = delta > 0.0 && delta <= 1.0 ? delta * 100.0 : delta;
            if (normalizedDelta <= 0.0) {
                return;
            }
            double nextGauge = Math.min(
                    ElementTranscendenceConfig.MAX_GAUGE,
                    st.elementTranscendenceGauge() + normalizedDelta);
            st.setElementTranscendenceGauge(nextGauge);
            if (nextGauge >= ElementTranscendenceConfig.MAX_GAUGE - 1e-9) {
                st.setElementTranscendenceBurstActive(true);
                if (!st.elementTranscendenceFullOdGranted()) {
                    st.setElementTranscendenceFullOdGranted(true);
                    st.setOdGauge(st.odGauge() + ElementTranscendenceConfig.FULL_OD_BONUS);
                }
            }
            return;
        }
        double rawAmount = interpolatedPower(part, source);
        if (rawAmount == 0.0 && part.value() != null && !part.value().isEmpty() && part.value().getFirst() != null) {
            rawAmount = part.value().getFirst();
        }
        List<Integer> targets = resolveTargets(ctx, st, source, part);
        if (isElementMarkKey(key)) {
            boolean isStartPartyMark = source.timing() == EffectTiming.ON_FIRST_BATTLE_START
                    && part.targetType() == TargetType.ALLY_ALL;
            int delta = Math.max(1, (int) Math.round(rawAmount));
            int startLevel = 0;
            if (isStartPartyMark) {
                int matchingCount = 0;
                for (int tIdx = 0; tIdx < targets.size(); tIdx++) {
                    int target = targets.get(tIdx);
                    if (target >= 0 && target < ctx.partySize()) {
                        matchingCount++;
                    }
                }
                startLevel = Math.min(6, matchingCount);
                if (startLevel <= 0) {
                    return;
                }
            }
            SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, key);
            for (int tIdx = 0; tIdx < targets.size(); tIdx++) {
                int target = targets.get(tIdx);
                if (target < 0 || target >= ctx.partySize()) {
                    continue;
                }
                int current = elementMark(st, key, target);
                int nextLevel = isStartPartyMark
                        ? Math.max(current, startLevel)
                        : Math.min(6, Math.max(0, current + delta));
                setElementMark(st, key, target, nextLevel);
                if (status != null) {
                    applyStatus(ctx, st, new StatusApplication(
                            status.id(),
                            status.label(),
                            isStartPartyMark ? startLevel : nextLevel,
                            remainingFromLifecycle(part),
                            source.ownerIndex(),
                            target,
                            source.fromPassive(),
                            exitCondFromLifecycle(part),
                            status.limitCategory(),
                            partElementMask(part)));
                }
            }
            return;
        }
        int delta = Math.max(1, (int) Math.round(rawAmount));
        for (int tIdx = 0; tIdx < targets.size(); tIdx++) {
            int target = targets.get(tIdx);
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            switch (key) {
                case "Morale" -> st.setMorale(target, clampInt(st.morale(target) + delta, 0, 10));
                case "Motivation" -> st.setMotivation(target, Math.max(0, st.motivation(target) + delta));
                default -> st.setSpecialGauge(target, Math.max(0, st.specialGauge(target) + delta));
            }
            SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, key);
            if (status != null) {
                applyStatus(ctx, st, new StatusApplication(
                        status.id(),
                        status.label(),
                        delta,
                        remainingFromLifecycle(part),
                        source.ownerIndex(),
                        target,
                        source.fromPassive(),
                        exitCondFromLifecycle(part),
                        status.limitCategory(),
                        partElementMask(part)));
            }
        }
    }

    /** 判断资源槽键是否为五种属性印记之一。 */
    private static boolean isElementMarkKey(String key) {
        return "FireMark".equals(key)
                || "IceMark".equals(key)
                || "ThunderMark".equals(key)
                || "LightMark".equals(key)
                || "DarkMark".equals(key);
    }

    /** 读取指定成员对应属性印记的当前等级。 */
    private static int elementMark(MutableBattleState st, String key, int memberIndex) {
        return switch (key) {
            case "FireMark" -> st.fireMark(memberIndex);
            case "IceMark" -> st.iceMark(memberIndex);
            case "ThunderMark" -> st.thunderMark(memberIndex);
            case "LightMark" -> st.lightMark(memberIndex);
            case "DarkMark" -> st.darkMark(memberIndex);
            default -> 0;
        };
    }

    /** 写入指定成员对应属性印记的等级。 */
    private static void setElementMark(MutableBattleState st, String key, int memberIndex, int level) {
        switch (key) {
            case "FireMark" -> st.setFireMark(memberIndex, level);
            case "IceMark" -> st.setIceMark(memberIndex, level);
            case "ThunderMark" -> st.setThunderMark(memberIndex, level);
            case "LightMark" -> st.setLightMark(memberIndex, level);
            case "DarkMark" -> st.setDarkMark(memberIndex, level);
            default -> {
            }
        }
    }

    /**
     * 进入沉浸（强化模式）：校验未重复进入，属性优先取来源选取属性，缺省时取部位首项属性。
     */
    private void applyReinforcedMode(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part) {
        String chosenElement = resolveReinforcedElement(part, source);
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            if (st.reinforcedMode(target)) {
                throw new IllegalArgumentException("成员已处于沉浸状态，不能重复进入: " + target);
            }
            st.setReinforcedMode(target, true, chosenElement);
        }
    }

    /**
     * 解析沉浸属性：非空白的来源选取属性优先，否则取部位属性首项；部位属性非空时必须命中并规范为标准大小写。
     */
    private static String resolveReinforcedElement(CompiledSkillPart part, EffectSource source) {
        List<String> elements = part.elements() == null ? List.of() : part.elements();
        String selected = source.selectedElement();
        String chosen;
        if (selected != null && !selected.isBlank()) {
            chosen = selected;
        } else {
            chosen = elements.isEmpty() ? "" : elements.getFirst();
        }
        if (chosen == null) {
            chosen = "";
        }
        if (elements.isEmpty()) {
            return chosen;
        }
        for (String element : elements) {
            if (element == null || element.isBlank()) {
                continue;
            }
            if (element.equalsIgnoreCase(chosen)) {
                return element;
            }
        }
        throw new IllegalArgumentException("沉浸属性不在技能属性列表中: " + chosen);
    }

    /**
     * 施加铭刻状态：允许作用于敌方目标，且不重置已累积的铭刻伤害与命中数。
     */
    private void applyInscription(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part) {
        SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, "Inscription");
        String label = status == null ? "SpecialStatus.Inscription" : status.label();
        int id = status == null ? 244000223 : status.id();
        String category = status == null ? "Inscription" : status.limitCategory();
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            applyStatus(ctx, st, new StatusApplication(
                    id,
                    label,
                    1.0,
                    0,
                    source.ownerIndex(),
                    target,
                    source.fromPassive(),
                    EffectExitCond.ETERNAL,
                    category,
                    partElementMask(part)));
        }
    }

    /**
     * 防御辅助效果：覆盖全部 15 种 {@link DefenseUtilityMode}，按生命周期写入状态池。
     */
    private void applyDefenseUtility(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.DefenseUtility primitive) {
        DefenseUtilityMode mode = primitive.mode();
        if (mode == DefenseUtilityMode.TAKEN_DAMAGE_LIMIT) {
            SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, "TakenDamageLimit");
            String label = status == null ? "SpecialStatus.TakenDamageLimit" : status.label();
            int id = status == null ? 244000112 : status.id();
            String category = status == null ? "TakenDamageLimit" : status.limitCategory();
            double value = interpolatedPower(part, source);
            EffectExitCond exitCond = exitCondFromLifecycle(part);
            int remaining = remainingFromLifecycle(part);
            List<Integer> targetList = resolveTargets(ctx, st, source, part);
            for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
                int target = targetList.get(targetIdx);
                applyStatus(ctx, st, new StatusApplication(
                        id,
                        label,
                        value,
                        remaining,
                        source.ownerIndex(),
                        target,
                        source.fromPassive(),
                        exitCond,
                        category,
                        partElementMask(part)));
            }
            return;
        }
        if (mode == DefenseUtilityMode.FORCE_ONE_DAMAGE_BY_HIT) {
            SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, "ForceOneDamageByHit");
            String label = status == null ? "SpecialStatus.ForceOneDamageByHit" : status.label();
            int id = status == null ? 244000209 : status.id();
            String category = status == null ? "ForceOneDamageByHit" : status.limitCategory();
            List<Integer> targetList = resolveTargets(ctx, st, source, part);
            for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
                int target = targetList.get(targetIdx);
                applyStatus(ctx, st, new StatusApplication(
                        id,
                        label,
                        1.0,
                        0,
                        source.ownerIndex(),
                        target,
                        source.fromPassive(),
                        EffectExitCond.ETERNAL,
                        category,
                        partElementMask(part)));
            }
            return;
        }
        String type = defenseUtilityType(mode);
        int fallbackId = defenseUtilityFallbackId(mode);
        SpecialStatusIr status = resolveStatus(ctx.statusCatalog(), part, type);
        String label = status == null ? "SpecialStatus." + type : status.label();
        int id = status == null ? fallbackId : status.id();
        String category = status == null ? type : status.limitCategory();
        double value = interpolatedPower(part, source);
        if (mode == DefenseUtilityMode.BARRIER) {
            // Barrier 编译数据形如 power=[0.0, 0.0], value=[1.0, 0.0]；单测则可能直接传 power=[5000.0]，且不按百分比缩放。
            if (value <= 0.0 && part.value() != null && !part.value().isEmpty() && part.value().getFirst() != null) {
                value = part.value().getFirst();
            }
        } else if (value == 0.0) {
            value = 1.0;
        }
        EffectExitCond exitCond = exitCondFromLifecycle(part);
        int remaining = remainingFromLifecycle(part);
        if (exitCond != EffectExitCond.ETERNAL && exitCond != EffectExitCond.NONE && remaining <= 0) {
            remaining = 1;
        }
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            applyStatus(ctx, st, new StatusApplication(
                    id,
                    label,
                    value,
                    remaining,
                    source.ownerIndex(),
                    target,
                    source.fromPassive(),
                    exitCond,
                    category,
                    partElementMask(part)));
        }
    }

    private static String defenseUtilityType(DefenseUtilityMode mode) {
        return switch (mode) {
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
    }

    private static int defenseUtilityFallbackId(DefenseUtilityMode mode) {
        return switch (mode) {
            case PROVOKE -> 244000012;
            case INVINCIBLE -> 244000015;
            case SUPER_ILLUSION -> 244000029;
            case SUPER_AVOIDANCE -> 244000037;
            case IMMORTALITY -> 244000056;
            case COVER -> 244000057;
            case IMMORTALITY_DP -> 244000071;
            case SUPER_COVER -> 244000100;
            case DEBUFF_GUARD -> 244000111;
            case BREAK_GUARD -> 244000114;
            case DODGE -> 244000122;
            case BARRIER -> 244000184;
            case EA_GUARD -> 244000211;
            case TAKEN_DAMAGE_LIMIT -> 244000112;
            case FORCE_ONE_DAMAGE_BY_HIT -> 244000209;
        };
    }

    private void applyAmplifier(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.BuffDebuffAmplifier amplifier) {
        String type = title(amplifier.mode().name());
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            applyStatus(ctx, st, buildApplication(ctx, source, part, target, type, type, false));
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
            // 被动来源写入被动技能编号，便于 DefaultTurnFlow 识别注册该触发器的被动技能。
            val = source.fromPassive() && source.skillId() > 0 ? (double) source.skillId() : 1.0;
        }
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            applyStatus(ctx, st, new StatusApplication(
                    id, label, val, remainingFromLifecycle(part), source.ownerIndex(), target,
                    source.fromPassive(), exitCondFromLifecycle(part), category, partElementMask(part)));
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
            List<Integer> targetList = resolveTargets(ctx, st, source, part);
            for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
                int target = targetList.get(targetIdx);
                if (!BattleRuntimeState.isEnemyTarget(target)) {
                    continue;
                }
                int slot = BattleRuntimeState.enemySlotFromTargetIndex(target);
                if (slot >= 0 && slot < BattleRuntimeState.MAX_ENEMY_SLOTS
                        && st.enemyAlive(slot) && st.enemyDp(slot) > 0.0) {
                    st.setEnemyDp(slot, 0.0);
                    st.setEnemyBroken(slot, true);
                }
            }
            return;
        }
        if ("FIXED_HP_DAMAGE_RATE".equals(mode)) {
            double rate = Math.max(0.0, interpolatedPower(part, source));
            List<Integer> targetList = resolveTargets(ctx, st, source, part);
            for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
                int target = targetList.get(targetIdx);
                if (!BattleRuntimeState.isEnemyTarget(target)) {
                    continue;
                }
                int slot = BattleRuntimeState.enemySlotFromTargetIndex(target);
                if (slot >= 0 && slot < BattleRuntimeState.MAX_ENEMY_SLOTS && st.enemyAlive(slot)) {
                    st.setEnemyHp(slot, Math.max(0.0, st.enemyHp(slot) * (1.0 - rate)));
                }
            }
            return;
        }
        String type = destructionType(mode);
        boolean scaleByToken = primitive.mode() == DestructionModMode.RATE_UP_PER_TOKEN;
        int ownerTokens = scaleByToken ? tokenCount(ctx, st, source.ownerIndex()) : 1;
        if (scaleByToken && ownerTokens == 0) {
            // 施法者 Token 数为 0 时不施加破坏率增益。
            return;
        }
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            StatusApplication app = buildApplication(ctx, source, part, target, type, type, true);
            if (scaleByToken) {
                app = scaleValue(app, ownerTokens);
            }
            applyStatus(ctx, st, app);
        }
    }

    private void applyAdditionalTurn(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part) {
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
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
            applyStatus(ctx, st, new StatusApplication(
                    id,
                    label,
                    interpolatedPower(part, source),
                    remainingFromLifecycle(part),
                    source.ownerIndex(),
                    target,
                    source.fromPassive(),
                    exitCond,
                    category,
                    partElementMask(part)));
        }
    }

    private void applyTokenEffect(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.TokenEffect primitive) {
        if (primitive.mode() == TokenModMode.CHANGE_TIMELINE) {
            // 时间轴切换属纯演出，不增减 Token，也不挂状态。
            return;
        }
        String mode = primitive.mode().name();
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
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
                applyStatus(ctx, st, buildApplication(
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
        int owner = source.ownerIndex();
        int healOrb = (owner >= 0 && owner < ctx.partySize())
                ? ctx.party().get(owner).orbEnhancement().healOrb()
                : 0;
        double healMultiplier = (owner >= 0 && DefaultStatusEngine.isHighBoostActive(ctx, st, owner))
                ? DefaultStatusEngine.HIGH_BOOST_HEAL_MULTIPLIER
                : 1.0;
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            PartyMember member = ctx.party().get(target);
            double maxDp = member.stats().maxDp();
            if ("FLAT".equals(mode) || "REVIVE_FLAT".equals(mode)) {
                // 编译数据中 HealDp(FLAT/REVIVE_FLAT) 的数值存放在 power，value 常为 [0.0, 0.0]；优先取插值 power，仅在 <=0 时回退 value。
                double value = interpolatedPower(part, source);
                if (value <= 0.0 && part.value() != null && !part.value().isEmpty() && part.value().getFirst() != null) {
                    value = part.value().getFirst();
                }
                if (owner >= 0 && owner < ctx.partySize() && (part.diffForMax() > 0 || healOrb > 0) && value > 0.0) {
                    double wis = ctx.party().get(owner).stats().wis();
                    double casterWhiteBonus = DefaultStatusEngine.memberWhiteStatBonus(ctx, st, owner);
                    double baseMin = part.power().isEmpty() || part.power().getFirst() == null ? value : part.power().getFirst();
                    double baseMax = part.power().size() >= 2 && part.power().get(1) != null && part.power().get(1) > 0.0
                            ? part.power().get(1) : value;
                    double border = Math.max(0, part.diffForMax());
                    int effectiveLevel = Boolean.TRUE.equals(part.extraEffect()) ? 1 : Math.max(1, source.skillLevel());
                    // 按指南第 03/04 节口径计算回复量（回复宝珠每级 +6%、额外差值 +60，超差 +0.0005*max）。
                    value = com.hbr.planner.core.damage.DamageCalculator.calcActiveHealPower(
                            baseMin, baseMax, border, wis, casterWhiteBonus, healOrb, effectiveLevel);
                }
                value *= healMultiplier;
                st.setDp(target, Math.min(maxDp, st.dp(target) + value));
                if ("REVIVE_FLAT".equals(mode) && st.hp(target) <= 0.0) {
                    st.setHp(target, 1.0);
                }
            } else if ("RATE".equals(mode) || "REVIVE_RATE".equals(mode)) {
                double value = maxDp * interpolatedPower(part, source) * healMultiplier;
                st.setDp(target, Math.min(maxDp, st.dp(target) + value));
                if ("REVIVE_RATE".equals(mode) && st.hp(target) <= 0.0) {
                    st.setHp(target, Math.max(1.0, member.stats().maxHp() * 0.1));
                }
            } else if (!"BY_DAMAGE".equals(mode) && !"HYDE_FEELER_HEAL".equals(mode)) {
                applyStatus(ctx, st, buildApplication(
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
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            applyStatus(ctx, st, buildApplication(ctx, source, part, target, type, type, scalePercent));
        }
    }

    private void applyDispel(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.DispelEffect primitive) {
        int maxCount = Integer.MAX_VALUE;
        if (!part.strval().isEmpty() && part.strval().getFirst() != null) {
            maxCount = part.strval().getFirst();
        } else if (!part.value().isEmpty() && part.value().getFirst() != null) {
            maxCount = (int) Math.round(part.value().getFirst());
        }
        int limit = Math.max(0, maxCount);
        int owner = source.ownerIndex();
        boolean validOwner = owner >= 0 && owner < ctx.partySize();
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
            switch (primitive.mode()) {
                case REMOVE_BUFF -> statusEngine.dispel(ctx, st, target, true, false, limit);
                case REMOVE_DEBUFF -> {
                    int removed = statusEngine.dispel(ctx, st, target, false, true, limit);
                    if (removed > 0 && validOwner) {
                        incrementRemoveDebuffCount(st, owner, removed);
                    }
                }
                default -> {
                    // 全驱散先结算减益并累计驱散计数，再按剩余上限驱散增益。
                    int debuffRemoved = statusEngine.dispel(ctx, st, target, false, true, limit);
                    if (debuffRemoved > 0 && validOwner) {
                        incrementRemoveDebuffCount(st, owner, debuffRemoved);
                    }
                    if (limit == Integer.MAX_VALUE || debuffRemoved < limit) {
                        int buffLimit = limit == Integer.MAX_VALUE ? Integer.MAX_VALUE : limit - debuffRemoved;
                        statusEngine.dispel(ctx, st, target, true, false, buffLimit);
                    }
                }
            }
        }
    }

    /** 按实际驱散减益数量累加指定成员的驱散计数。 */
    private static void incrementRemoveDebuffCount(MutableBattleState st, int owner, int removed) {
        for (int i = 0; i < removed; i++) {
            st.incrementRemoveDebuffCount(owner);
        }
    }

    private void applySkillCount(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            EffectPrimitive.SkillCountModifier primitive) {
        String mode = primitive.mode().name();
        List<Integer> targetList = resolveTargets(ctx, st, source, part);
        for (int targetIdx = 0; targetIdx < targetList.size(); targetIdx++) {
            int target = targetList.get(targetIdx);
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
            } else if (primitive.mode() == SkillCountMode.LIMIT_COUNT_UP) {
                // 仅提升属性匹配的有限次数技能，忽略无限次数（-1 等）技能。
                int delta = Math.max(1, (int) Math.round(interpolatedPower(part, source)));
                PartyMember member = ctx.party().get(target);
                for (int skillIndex = 0; skillIndex < member.skills().size(); skillIndex++) {
                    SkillLoadout loadout = member.skills().get(skillIndex);
                    int use = st.skillUse(target, skillIndex);
                    if (use < 0) {
                        continue;
                    }
                    if (!skillMatchesElements(loadout.skill(), part.elements())) {
                        continue;
                    }
                    st.setSkillUse(target, skillIndex, use + delta);
                }
            } else {
                applyStatus(ctx, st, buildApplication(
                        ctx, source, part, target, "SkillCount" + title(mode), "SkillCount" + title(mode)));
            }
        }
    }

    /**
     * 判断技能任意部位（含 SKILL_SWITCH 等嵌套分支）是否带有指定属性。
     *
     * @param skill            待判定技能，允许为 {@code null}
     * @param requiredElements 要求的属性列表，为空时视为不限制
     * @return 命中任意非空属性（大小写不敏感）时返回 {@code true}
     */
    private static boolean skillMatchesElements(CompiledSkill skill, List<String> requiredElements) {
        if (requiredElements == null || requiredElements.isEmpty()) {
            return true;
        }
        if (skill == null) {
            return false;
        }
        return partsMatchElements(skill.preEffects(), requiredElements)
                || partsMatchElements(skill.attackParts(), requiredElements)
                || partsMatchElements(skill.postEffects(), requiredElements);
    }

    /** 递归检查部位列表及其嵌套分支中的属性。 */
    private static boolean partsMatchElements(
            List<CompiledSkillPart> parts, List<String> requiredElements) {
        if (parts == null || parts.isEmpty()) {
            return false;
        }
        for (CompiledSkillPart part : parts) {
            if (part == null) {
                continue;
            }
            List<String> elements = part.elements();
            if (elements != null) {
                for (String element : elements) {
                    if (element == null || element.isEmpty()) {
                        continue;
                    }
                    for (String required : requiredElements) {
                        if (required != null && element.equalsIgnoreCase(required)) {
                            return true;
                        }
                    }
                }
            }
            for (CompiledSkill branch : part.branches()) {
                if (skillMatchesElements(branch, requiredElements)) {
                    return true;
                }
            }
        }
        return false;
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
                category,
                partElementMask(part));
    }

    /** 从部位属性列表推导属性位掩码（iconElement 为布尔标记，不能作为属性名解析）。 */
    private static int partElementMask(CompiledSkillPart part) {
        return StatusCatalog.elementMaskFromNames(part.elements());
    }

    private static SpecialStatusIr resolveStatus(
            StatusCatalog catalog,
            CompiledSkillPart part,
            String type) {
        List<String> labels = part.specialStatusLabels();
        for (int i = 0; i < labels.size(); i++) {
            String label = labels.get(i);
            SpecialStatusIr byLabel = catalog.rawByLabel(label);
            if (byLabel != null) {
                return byLabel;
            }
            SpecialStatusIr byType = catalog.firstByType(label);
            if (byType != null) {
                return byType;
            }
        }
        SpecialStatusIr byLabel = catalog.rawByLabel(prefixedStatusLabel(type));
        if (byLabel != null) {
            return byLabel;
        }
        return catalog.firstByType(type);
    }

    /** 线程局部缓存 "SpecialStatus." + type 前缀拼接结果，避免每次状态解析分配拼接字符串。 */
    private static final ThreadLocal<java.util.HashMap<String, String>> STATUS_LABEL_PREFIX_CACHE =
            ThreadLocal.withInitial(() -> new java.util.HashMap<>(128));

    private static String prefixedStatusLabel(String type) {
        java.util.HashMap<String, String> cache = STATUS_LABEL_PREFIX_CACHE.get();
        String cached = cache.get(type);
        if (cached != null) {
            return cached;
        }
        String built = "SpecialStatus." + type;
        if (cache.size() < 1024) {
            cache.put(type, built);
        }
        return built;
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

    /** 白虎攻击技能双动状态（ByakkoDoubleActionAttackSkill）的合成状态编号。 */
    public static final int DOUBLE_ACTION_ATTACK_STATUS_ID = fallbackStatusId("ByakkoDoubleActionAttackSkill");

    private void applyDoubleActionAttackStatus(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part) {
        List<Integer> targets = resolveTargets(ctx, st, source, part);
        for (int i = 0; i < targets.size(); i++) {
            int target = targets.get(i);
            if (target < 0 || target >= ctx.partySize()) {
                continue;
            }
            applyStatus(ctx, st, new StatusApplication(
                    DOUBLE_ACTION_ATTACK_STATUS_ID,
                    "SpecialStatus.ByakkoDoubleActionAttackSkill",
                    1.0,
                    1,
                    source.ownerIndex(),
                    target,
                    source.fromPassive(),
                    EffectExitCond.PLAYER_TURN_END,
                    "ByakkoDoubleActionAttackSkill",
                    partElementMask(part)));
        }
    }

    private static int fallbackStatusId(String type) {
        return Math.abs(type.hashCode()) % 100_000 + 900_000;
    }

    /** 读取指定成员当前 Token 数；敌方或越界索引视为 0。 */
    private static int tokenCount(BattleContext ctx, MutableBattleState st, int memberIndex) {
        return (memberIndex >= 0 && memberIndex < ctx.partySize()) ? Math.max(0, st.token(memberIndex)) : 0;
    }

    /** 按倍数缩放状态数值，其余字段（含属性位掩码）保持不变。 */
    private static StatusApplication scaleValue(StatusApplication app, double multiplier) {
        return new StatusApplication(
                app.statusId(),
                app.statusLabel(),
                app.value() * multiplier,
                app.remaining(),
                app.ownerIndex(),
                app.targetIndex(),
                app.passive(),
                app.exitCond(),
                app.limitCategory(),
                app.elementMask());
    }

    /**
     * 对具备 diffForMax 或宝珠强化等级的主动增益/减益调用 hbr-core 白值与超差公式重算最终数值（百分点口径）。
     */
    private static StatusApplication applyOrbAndOverDiff(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part,
            String type,
            StatusApplication app) {
        int owner = source.ownerIndex();
        if (owner < 0 || owner >= ctx.partySize()) {
            return app;
        }
        PartyMember caster = ctx.party().get(owner);
        int border = part.diffForMax();
        boolean isBuff = type.startsWith("AttackUp") || "Charge".equals(type) || "BuffCharge".equals(type);
        boolean isCritRate = "CriticalRateUp".equals(type) || "ElementCriticalRateUp".equals(type);
        int orb = isBuff
                ? caster.orbEnhancement().attackBuffOrb()
                : (isCritRate
                        ? caster.orbEnhancement().critRateOrb()
                        : caster.orbEnhancement().debuffOrb());
        if (border <= 0 && orb <= 0) {
            return app;
        }
        List<Double> power = part.power();
        double minPct = (!power.isEmpty() && power.getFirst() != null ? power.getFirst() : 0.0) * 100.0;
        double maxPct = (power.size() >= 2 && power.get(1) != null && power.get(1) > 0.0 ? power.get(1) : (minPct / 100.0)) * 100.0;
        if (maxPct <= 0.0) {
            return app;
        }
        int effectiveLevel = Boolean.TRUE.equals(part.extraEffect()) ? 1 : Math.max(1, source.skillLevel());
        double casterWhiteBonus = DefaultStatusEngine.memberWhiteStatBonus(ctx, st, owner);
        double computed;
        if (isBuff) {
            double wis = caster.stats().wis();
            boolean isCommand = "Command".equals(type) || "Charge".equals(type) || "BuffCharge".equals(type);
            computed = com.hbr.planner.core.damage.DamageCalculator.calcActiveBuffPower(
                    minPct, maxPct, border, wis, casterWhiteBonus, orb, effectiveLevel, isCommand);
        } else if (isCritRate) {
            double luk = caster.stats().luk();
            computed = com.hbr.planner.core.damage.DamageCalculator.calcActiveCritRatePower(
                    minPct, maxPct, border, luk, casterWhiteBonus, orb, effectiveLevel);
        } else {
            double wis = caster.stats().wis();
            double luk = caster.stats().luk();
            double weighted = "Fragile".equals(type)
                    ? (wis + 2.0 * luk) / 3.0
                    : (2.0 * wis + luk) / 3.0;
            double enemyWhiteDebuff = DefaultStatusEngine.enemyWhiteStatDebuff(ctx, st, app.targetIndex());
            double effectiveEnemyAttr = Math.max(0.0, ctx.enemy().paramBorder() + st.paramBorderBonus() - enemyWhiteDebuff);
            computed = com.hbr.planner.core.damage.DamageCalculator.calcActiveDebuffPower(
                    minPct, maxPct, border, weighted, casterWhiteBonus, effectiveEnemyAttr, orb, effectiveLevel);
        }
        return new StatusApplication(
                app.statusId(), app.statusLabel(), computed, app.remaining(),
                app.ownerIndex(), app.targetIndex(), app.passive(), app.exitCond(),
                app.limitCategory(), app.elementMask());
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
        // 额外效果不随技能等级提升，直接取基础值。
        if (part.extraEffect()) {
            return first;
        }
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
        List<Integer> candidates = resolveTargetCandidates(ctx, st, source, part);
        String targetCondition = part.targetCondition();
        if (targetCondition == null || targetCondition.isBlank()) {
            return candidates;
        }
        // 统一在候选列表上按目标条件过滤；纯求值不修改状态，复用同一 SubjectScope 避免逐目标重建全量快照。
        List<Integer> filtered = new ArrayList<>(candidates.size());
        DslStateAdapter.SubjectScope scope = DslStateAdapter.openScope(ctx, st);
        for (int i = 0; i < candidates.size(); i++) {
            int target = candidates.get(i);
            if (DSL_EVALUATOR.evaluate(targetCondition, scope.stateFor(target))) {
                filtered.add(target);
            }
        }
        return filtered;
    }

    private static List<Integer> resolveTargetCandidates(
            BattleContext ctx,
            MutableBattleState st,
            EffectSource source,
            CompiledSkillPart part) {
        TargetType targetType = part.targetType();
        if (targetType == TargetType.ALL
                && part.primitive() instanceof EffectPrimitive.ResourceGaugeBuff gaugeBuff
                && "Inscription".equalsIgnoreCase(gaugeBuff.gaugeKey())) {
            // 铭刻的 ALL 目标固定指向所有存活敌方，不能被常规 ALL 分支解析为空列表。
            return aliveEnemyTargets(st);
        }
        if (targetType == TargetType.SELF) {
            if (source.ownerIndex() >= 0 && source.ownerIndex() < ctx.partySize()) {
                return List.of(source.ownerIndex());
            }
            if (BattleRuntimeState.isEnemyTarget(source.ownerIndex())) {
                return List.of(source.ownerIndex());
            }
            return List.of(BattleRuntimeState.ENEMY_SLOT_0);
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
            if (isDebuff(part) || BattleRuntimeState.isEnemyTarget(source.ownerIndex())) {
                if (targetType == TargetType.ALL) {
                    return aliveEnemyTargets(st);
                }
                if (targetType == TargetType.SINGLE) {
                    return resolveSingleEnemyTarget(st, source.targetIndex());
                }
                return List.of(BattleRuntimeState.isEnemyTarget(source.ownerIndex())
                        ? source.ownerIndex()
                        : BattleRuntimeState.ENEMY_SLOT_0);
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
        return List.of(BattleRuntimeState.ENEMY_SLOT_0);
    }

    private static List<Integer> aliveEnemyTargets(MutableBattleState st) {
        List<Integer> targets = new ArrayList<>(BattleRuntimeState.MAX_ENEMY_SLOTS);
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (st.enemyAlive(slot)) {
                targets.add(BattleRuntimeState.targetIndexForEnemySlot(slot));
            }
        }
        return targets.isEmpty() ? List.of(BattleRuntimeState.ENEMY_SLOT_0) : targets;
    }

    private static List<Integer> resolveSingleEnemyTarget(MutableBattleState st, int requestedTarget) {
        if (BattleRuntimeState.isEnemyTarget(requestedTarget)) {
            int slot = BattleRuntimeState.enemySlotFromTargetIndex(requestedTarget);
            if (st.enemyAlive(slot)) {
                return List.of(requestedTarget);
            }
        }
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (st.enemyAlive(slot)) {
                return List.of(BattleRuntimeState.targetIndexForEnemySlot(slot));
            }
        }
        return List.of(BattleRuntimeState.ENEMY_SLOT_0);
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
