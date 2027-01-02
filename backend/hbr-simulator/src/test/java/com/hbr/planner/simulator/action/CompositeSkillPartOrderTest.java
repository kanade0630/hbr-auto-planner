package com.hbr.planner.simulator.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.DefenseUtilityMode;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.pipeline.normalize.PartOrderOverride;
import com.hbr.planner.pipeline.normalize.SkillNormalizer;
import com.hbr.planner.pipeline.util.JsonSupport;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.ActionLog;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnLogEntry;
import com.hbr.planner.simulator.TurnResult;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.ActionOutcome;
import com.hbr.planner.simulator.spi.EffectApplier;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import com.hbr.planner.simulator.turn.DefaultTurnFlow;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.core.type.TypeReference;

/** 复合技能前后置段顺序覆写与后置降防时序回归测试。 */
class CompositeSkillPartOrderTest {

    @Test
    void tojoSkill08AppliesTwoDefenseDownBeforeFireAttack() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill skill = findByLabel(data.skills(), "TTojoSkill08");

        assertEquals(2, skill.preEffects().size(), "TTojoSkill08 preEffects 应为 2 段");
        for (CompiledSkillPart part : skill.preEffects()) {
            assertTrue(part.primitive() instanceof EffectPrimitive.DefenseModifier dm
                            && "DEFENSE_DOWN".equals(dm.mode().name()),
                    "TTojoSkill08 preEffects 应为 DefenseDown，实际=" + part.primitive());
        }
        assertEquals(1, skill.attackParts().size(), "TTojoSkill08 attackParts 应为 1 段");
        CompiledSkillPart attackPart = skill.attackParts().getFirst();
        assertTrue(attackPart.primitive() instanceof EffectPrimitive.SkillAttack
                        && attackPart.elements().contains("Fire"),
                "TTojoSkill08 attackParts 应为火属性攻击");
        assertEquals(1, skill.postEffects().size(), "TTojoSkill08 postEffects 应为 1 段");
        CompiledSkillPart postPart = skill.postEffects().getFirst();
        assertTrue(postPart.primitive() instanceof EffectPrimitive.StatusAilment sa
                        && "ConfusionRandom".equals(sa.sourceSkillType()),
                "TTojoSkill08 postEffects 应为 ConfusionRandom");

        BattleSimulator simulator = new BattleSimulator();
        EnemySetup enemy = enemy(Map.of(), 10_000_000L, 10_000_000L);
        BattleContext ctx = context(data, skill, 10, enemy, "Fire");

        MutableBattleState st = simulator.initialState(ctx).toMutable();
        st.setSp(0, 30);
        ActionOutcome outcome = simulator.actionResolver().resolve(
                ctx, st, new ActionChoice(0, skill.id(), -1), new ArrayList<>());
        assertTrue(outcome.valid(), "TTojoSkill08 应施放成功: " + outcome.reason());
        assertTrue(outcome.totalDamage() > 0.0, "TTojoSkill08 攻击应产生正伤害");
        int defenseDownAfter = countStatusType(st, ctx.statusCatalog(), "DefenseDown");
        assertTrue(defenseDownAfter >= 1, "技能完成后敌方状态池应存在 DefenseDown");

        // 对照组把同样的两段 DefenseDown 移到 postEffects：结束时状态池一致，但本次攻击不享受降防。
        List<CompiledSkillPart> postDefenseParts = new ArrayList<>(skill.preEffects());
        postDefenseParts.addAll(skill.postEffects());
        CompiledSkill postDefenseVariant = withParts(
                skill, List.of(), skill.attackParts(), postDefenseParts);
        BattleContext controlCtx = context(data, postDefenseVariant, 10, enemy, "Fire");
        MutableBattleState controlSt = simulator.initialState(controlCtx).toMutable();
        controlSt.setSp(0, 30);
        ActionOutcome controlOutcome = simulator.actionResolver().resolve(
                controlCtx, controlSt, new ActionChoice(0, skill.id(), -1), new ArrayList<>());
        assertTrue(controlOutcome.valid(), "对照技能应施放成功: " + controlOutcome.reason());
        assertEquals(defenseDownAfter,
                countStatusType(controlSt, controlCtx.statusCatalog(), "DefenseDown"),
                "两组在技能完成后应拥有相同的 DefenseDown 状态数量");
        assertTrue(outcome.totalDamage() > controlOutcome.totalDamage(),
                "前置降防应在本次攻击结算前生效使伤害更高: pre=" + outcome.totalDamage()
                        + ", post=" + controlOutcome.totalDamage());
    }

    @Test
    void tezukaSkill01OverrideOrdersAttackDownBeforeAttackAndProvokeAfter() throws IOException {
        Path overrideFile = dataPath("data/overrides/skill-part-order.json");
        assertTrue(Files.isRegularFile(overrideFile), "找不到覆写文件: " + overrideFile);
        Map<String, PartOrderOverride> overrides = SkillNormalizer.loadOverrides(overrideFile);
        assertEquals(Set.of("TTojoSkill08", "STezukaSkill01"), overrides.keySet(),
                "覆写文件仅允许保留 TTojoSkill08 与 STezukaSkill01，不得含未核实条目");

        PartOrderOverride override = overrides.get("STezukaSkill01");
        assertNotNull(override, "覆写文件应包含 STezukaSkill01");
        assertEquals(List.of(1), override.preEffects());
        assertEquals(List.of(0), override.attackParts());
        assertEquals(List.of(2), override.postEffects());

        List<CompiledSkill> compiledSkills = readCompiledSkillsJson();
        CompiledSkill rawSkill = findByLabel(compiledSkills, "STezukaSkill01");
        CompiledSkill reordered;
        if (rawSkill.preEffects().isEmpty()) {
            // 未覆写 skills.json：按 attackParts + postEffects 扁平顺序应用覆写下标重排。
            List<CompiledSkillPart> flatParts = new ArrayList<>();
            flatParts.addAll(rawSkill.attackParts());
            flatParts.addAll(rawSkill.postEffects());
            assertEquals(3, flatParts.size(), "STezukaSkill01 扁平部位总数应为 3");
            assertEquals(List.of("STezukaSkill01", "STezukaSkill01_2", "STezukaSkill01_3"),
                    flatParts.stream().map(CompiledSkillPart::label).toList());
            List<CompiledSkillPart> pre = pickByIndexes(flatParts, override.preEffects());
            List<CompiledSkillPart> attack = pickByIndexes(flatParts, override.attackParts());
            List<CompiledSkillPart> post = pickByIndexes(flatParts, override.postEffects());
            reordered = withParts(rawSkill, pre, attack, post);
        } else {
            // 已带 --overrides-dir 编译的 skills.json：直接验证覆写顺序已生效。
            reordered = rawSkill;
        }
        assertEquals(1, reordered.preEffects().size());
        assertEquals("STezukaSkill01_2", reordered.preEffects().getFirst().label());
        assertTrue(reordered.preEffects().getFirst().primitive() instanceof EffectPrimitive.AttackModifier am
                        && "AttackDown".equals(am.sourceSkillType()),
                "按覆写重排后 preEffects[0] 应为 AttackDown");
        assertEquals(1, reordered.attackParts().size());
        assertEquals("STezukaSkill01", reordered.attackParts().getFirst().label());
        assertTrue(reordered.attackParts().getFirst().primitive() instanceof EffectPrimitive.SkillAttack,
                "按覆写重排后 attackParts[0] 应为 SkillAttack");
        assertEquals(1, reordered.postEffects().size());
        assertEquals("STezukaSkill01_3", reordered.postEffects().getFirst().label());
        assertTrue(reordered.postEffects().getFirst().primitive() instanceof EffectPrimitive.DefenseUtility du
                        && du.mode() == DefenseUtilityMode.PROVOKE,
                "按覆写重排后 postEffects[0] 应为 Provoke");
        CompiledMasterData data = CompiledDataFixtures.load();
        EnemySetup enemy = enemy(Map.of(), 10_000_000L, 10_000_000L);
        BattleContext ctx = context(data, reordered, 10, enemy, "Thunder");

        // 只包装 EffectApplier 单方法接口并委托真实 DefaultEffectApplier，保持 DefaultStatusEngine 具体类路径不变。
        DefaultStatusEngine statusEngine = new DefaultStatusEngine();
        DefaultEffectApplier delegateApplier = new DefaultEffectApplier(statusEngine);
        MutableBattleState st = new BattleSimulator().initialState(ctx).toMutable();
        st.setSp(0, 30);
        final double initialEnemyDp = st.enemyDp();
        List<String> nonAttackOrder = new ArrayList<>();
        boolean[] attackDownWrittenBeforeAttack = {false};
        boolean[] provokeAppliedAfterAttack = {false};

        EffectApplier recordingApplier = (effectCtx, effectSt, source, part, log) -> {
            if (source.skillId() == reordered.id()
                    && part.primitive() instanceof EffectPrimitive.AttackModifier am
                    && "ATTACK_DOWN".equals(am.mode().name())) {
                boolean beforeAttackDamage = effectSt.enemyDp() >= initialEnemyDp - 1e-6;
                int beforeCount = countStatusType(effectSt, effectCtx.statusCatalog(), "AttackDown");
                nonAttackOrder.add(part.label());
                delegateApplier.applyPart(effectCtx, effectSt, source, part, log);
                int afterCount = countStatusType(effectSt, effectCtx.statusCatalog(), "AttackDown");
                if (beforeAttackDamage && afterCount > beforeCount) {
                    attackDownWrittenBeforeAttack[0] = true;
                }
                return;
            }
            if (source.skillId() == reordered.id()
                    && part.primitive() instanceof EffectPrimitive.DefenseUtility du
                    && du.mode() == DefenseUtilityMode.PROVOKE) {
                nonAttackOrder.add(part.label());
                // Provoke 部位在编译数据中 targetType=ALL 且非减益判定，运行时主要观测其效果调用时点；
                // 攻击已扣减敌方 DP 说明 Provoke 位于攻击结算之后。
                if (effectSt.enemyDp() < initialEnemyDp - 1e-6) {
                    provokeAppliedAfterAttack[0] = true;
                }
            }
            delegateApplier.applyPart(effectCtx, effectSt, source, part, log);
        };

        DefaultActionResolver actionResolver = new DefaultActionResolver(statusEngine, recordingApplier);
        BattleSimulator simulator = new BattleSimulator(
                statusEngine,
                recordingApplier,
                actionResolver,
                new DefaultTurnFlow(statusEngine, actionResolver, recordingApplier));
        ActionOutcome outcome = simulator.actionResolver().resolve(
                ctx, st, new ActionChoice(0, reordered.id(), -1), new ArrayList<>());
        assertTrue(outcome.valid(), "重排后的 STezukaSkill01 应施放成功: " + outcome.reason());
        assertTrue(outcome.totalDamage() > 0.0, "重排后的 STezukaSkill01 攻击伤害应为正");
        assertEquals(List.of("STezukaSkill01_2", "STezukaSkill01_3"), nonAttackOrder,
                "非攻击部位调用顺序应为 AttackDown 在前、Provoke 在后");
        assertTrue(attackDownWrittenBeforeAttack[0], "AttackDown 必须在攻击伤害结算前写入敌方状态池");
        assertTrue(provokeAppliedAfterAttack[0], "Provoke 必须在攻击伤害结算后应用");
        assertTrue(countStatusType(st, ctx.statusCatalog(), "AttackDown") >= 1,
                "技能完成后敌方状态池应存在 AttackDown");

        // 完整回合（含敌方回合）回归：使用默认组装根执行并确认攻击日志与敌方回合后 AttackDown 存续。
        BattleSimulator fullSimulator = new BattleSimulator();
        MutableBattleState initialMutable = fullSimulator.initialState(ctx).toMutable();
        initialMutable.setSp(0, 30);
        TurnResult turnResult = fullSimulator.stepTurn(
                ctx,
                initialMutable.freeze(),
                new TurnDecision(0, List.of(), List.of(new ActionChoice(0, reordered.id(), -1)), 0));
        ActionLog actionLog = findActionLog(turnResult, 0, reordered.id());
        assertNotNull(actionLog, "stepTurn 应产生 STezukaSkill01 的 ActionLog");
        assertTrue(actionLog.damage() > 0.0, "stepTurn 中 STezukaSkill01 攻击应造成正伤害");
        assertTrue(countStatusType(turnResult.state(), ctx.statusCatalog(), "AttackDown") >= 1,
                "完整回合结束后敌方状态池仍应保留 AttackDown");
    }

    @Test
    void kAsakuraSkill11DefenseDownStaysInPostEffectsAndDoesNotBoostOwnAttack() {
        assertPostDefenseDownSkillDoesNotBoostOwnAttack(46001527);
    }

    @Test
    void byakkoSkill07DefenseDownStaysInPostEffectsAndDoesNotBoostOwnAttack() {
        assertPostDefenseDownSkillDoesNotBoostOwnAttack(46002610);
    }

    /** 校验后置降防技能 preEffects 为空，且单独施放时本次攻击伤害与去除降防基线一致。 */
    private static void assertPostDefenseDownSkillDoesNotBoostOwnAttack(int skillId) {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill skill = data.skills().stream()
                .filter(s -> s.id() == skillId)
                .findFirst()
                .orElseThrow(() -> new AssertionError("找不到技能: " + skillId));

        assertTrue(skill.preEffects().isEmpty(), skill.label() + " preEffects 必须为空");
        assertTrue(skill.postEffects().stream().anyMatch(CompositeSkillPartOrderTest::isDefenseDown),
                skill.label() + " postEffects 应包含 DefenseDown");

        List<CompiledSkillPart> withoutDefenseDown = skill.postEffects().stream()
                .filter(part -> !isDefenseDown(part))
                .toList();
        CompiledSkill baselineSkill = withParts(
                skill, skill.preEffects(), skill.attackParts(), withoutDefenseDown);

        BattleSimulator simulator = new BattleSimulator();
        EnemySetup enemy = enemy(Map.of(), 100_000_000L, 100_000_000L);
        BattleContext ctx = context(data, skill, 10, enemy, "Dark");
        MutableBattleState st = simulator.initialState(ctx).toMutable();
        st.setSp(0, 30);
        ActionOutcome outcome = simulator.actionResolver().resolve(
                ctx, st, new ActionChoice(0, skill.id(), -1), new ArrayList<>());
        assertTrue(outcome.valid(), skill.label() + " 应施放成功: " + outcome.reason());

        BattleContext baselineCtx = context(data, baselineSkill, 10, enemy, "Dark");
        MutableBattleState baselineSt = simulator.initialState(baselineCtx).toMutable();
        baselineSt.setSp(0, 30);
        ActionOutcome baselineOutcome = simulator.actionResolver().resolve(
                baselineCtx, baselineSt, new ActionChoice(0, baselineSkill.id(), -1), new ArrayList<>());
        assertTrue(baselineOutcome.valid(), "基线技能应施放成功: " + baselineOutcome.reason());
        assertTrue(outcome.totalDamage() > 0.0, skill.label() + " 攻击应产生正伤害");

        assertEquals(baselineOutcome.totalDamage(), outcome.totalDamage(), 1e-6,
                skill.label() + " 后置降防不得提前给自己本次攻击增伤");
        assertTrue(countStatusType(st, ctx.statusCatalog(), "DefenseDown") >= 1,
                skill.label() + " 技能完成后敌方状态池应存在 DefenseDown");
        assertEquals(0, countStatusType(baselineSt, baselineCtx.statusCatalog(), "DefenseDown"),
                "去除降防基线结算后敌方状态池不应出现 DefenseDown");
    }

    private static boolean isDefenseDown(CompiledSkillPart part) {
        return part.primitive() instanceof EffectPrimitive.DefenseModifier dm
                && "DEFENSE_DOWN".equals(dm.mode().name());
    }

    private static List<CompiledSkillPart> pickByIndexes(List<CompiledSkillPart> source, List<Integer> indexes) {
        List<CompiledSkillPart> result = new ArrayList<>(indexes.size());
        for (int index : indexes) {
            result.add(source.get(index));
        }
        return result;
    }

    private static CompiledSkill withParts(
            CompiledSkill base,
            List<CompiledSkillPart> pre,
            List<CompiledSkillPart> attack,
            List<CompiledSkillPart> post) {
        return new CompiledSkill(
                base.id(),
                base.label(),
                base.name(),
                base.description(),
                base.hitCount(),
                base.targetType(),
                base.consumeType(),
                base.spCost(),
                base.maxLevel(),
                base.intervalTurn(),
                base.restricted(),
                base.advSkill(),
                base.useCountByRank(),
                base.costModifier(),
                base.cond(),
                base.iucCond(),
                base.cardForm(),
                base.skillHits(),
                pre,
                attack,
                post);
    }

    private static List<CompiledSkill> readCompiledSkillsJson() throws IOException {
        Path skillsPath = dataPath("data/compiled/skills.json");
        assertTrue(Files.isRegularFile(skillsPath), "找不到编译技能文件: " + skillsPath);
        return JsonSupport.MAPPER.readValue(
                Files.readAllBytes(skillsPath),
                new TypeReference<List<CompiledSkill>>() { });
    }

    private static Path dataPath(String relativePath) {
        Path moduleRelative = Path.of("../..", relativePath).normalize();
        Path rootRelative = Path.of(relativePath).normalize();
        return Files.exists(moduleRelative) ? moduleRelative : rootRelative;
    }

    private static CompiledSkill findByLabel(List<CompiledSkill> skills, String label) {
        return skills.stream()
                .filter(skill -> label.equals(skill.label()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("找不到技能: " + label));
    }

    private static int countStatusType(MutableBattleState st, StatusCatalog catalog, String type) {
        int count = 0;
        for (int index = 0; index < st.statusCount(); index++) {
            if (!BattleRuntimeState.isEnemyTarget(st.statusTarget(index))) {
                continue;
            }
            SpecialStatusIr ir = catalog.findById(st.statusId(index)).orElse(null);
            if (ir != null && (type.equals(ir.type()) || type.equals(ir.limitCategory()))) {
                count++;
            }
        }
        return count;
    }

    private static int countStatusType(BattleRuntimeState st, StatusCatalog catalog, String type) {
        int count = 0;
        int[] ids = st.statusIds();
        int[] targets = st.statusTargets();
        for (int index = 0; index < st.statusCount(); index++) {
            if (!BattleRuntimeState.isEnemyTarget(targets[index])) {
                continue;
            }
            SpecialStatusIr ir = catalog.findById(ids[index]).orElse(null);
            if (ir != null && (type.equals(ir.type()) || type.equals(ir.limitCategory()))) {
                count++;
            }
        }
        return count;
    }

    private static ActionLog findActionLog(TurnResult result, int memberIndex, int skillId) {
        for (TurnLogEntry entry : result.log()) {
            if (entry instanceof ActionLog log
                    && log.memberIndex() == memberIndex
                    && log.skillId() == skillId) {
                return log;
            }
        }
        return null;
    }

    private static EnemySetup enemy(Map<String, Integer> rawRes, long dp, long hp) {
        return new EnemySetup(
                "part-order-target",
                200,
                1.0,
                0,
                0,
                10.0,
                EnemyResistancesIr.fromRaw(rawRes, Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", dp, "dp", false)),
                List.of(new EnemyBarIr("hp", hp, "hp", false)),
                null,
                1.0,
                6.0,
                1,
                100);
    }

    private static BattleContext context(
            CompiledMasterData data,
            CompiledSkill skill,
            int level,
            EnemySetup enemy,
            String element) {
        BattleContext base = BattleContext.dummy(BattleMode.EX, 10, 10_000, 10_000);
        PartyMember m0 = base.party().get(0);
        PartyMember equipped = new PartyMember(
                m0.index(),
                m0.characterLabel(),
                m0.styleId(),
                "Attacker",
                element,
                "Stab",
                new MemberStats(500, 500, 300, 300, 400, 300, 10_000, 10_000),
                List.of(new SkillLoadout(skill, level, -1)),
                List.of(),
                new EquipmentConfig(false, false, false, 1),
                0);
        List<PartyMember> party = new ArrayList<>(base.party());
        party.set(0, equipped);
        return new BattleContext(
                BattleMode.EX,
                base.config(),
                party,
                enemy,
                List.of(),
                StatusCatalog.from(data.specialStatuses()),
                10);
    }
}
