package com.hbr.planner.simulator.action;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.simulator.ActionChoice;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** P2-1 {@code SkillFormControl} 运行时分支执行回归测试（使用真实编译技能数据）。 */
class SkillFormControlTest {

    @Test
    void iMinaseSkill06ExecutesBranchAttackMoraleAndAdditionalTurn() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill skill = findSkill(data, 46002211); // IMinaseSkill06 (SKILL_SWITCH: Ice / Dark)
        BattleSimulator sim = new BattleSimulator();

        EnemySetup darkWeak = enemy(Map.of("dark", -100, "ice", 0), 100_000, 100_000);
        EnemySetup iceWeak = enemy(Map.of("ice", -100, "dark", 0), 100_000, 100_000);

        BattleContext darkCtx = context(data, skill, 10, darkWeak, "Ice");
        MutableBattleState darkSt = sim.initialState(darkCtx).toMutable();
        darkSt.setSp(0, 20);
        var darkOutcome = sim.actionResolver().resolve(
                darkCtx, darkSt, new ActionChoice(0, skill.id(), -1), new ArrayList<>());
        assertTrue(darkOutcome.valid());
        assertTrue(darkOutcome.totalDamage() > 0.0, "IMinaseSkill06 应执行分支攻击造成伤害");
        assertTrue(darkSt.morale(0) > 0, "分支后置 Morale 应生效");
        assertEquals(0, darkSt.extraTurnMask(), "缺少状态类型 211 时分支后置 AdditionalTurn 不应生效");

        BattleContext iceCtx = context(data, skill, 10, iceWeak, "Dark");
        MutableBattleState iceSt = sim.initialState(iceCtx).toMutable();
        iceSt.setSp(0, 20);
        var iceOutcome = sim.actionResolver().resolve(
                iceCtx, iceSt, new ActionChoice(0, skill.id(), -1), new ArrayList<>());
        assertTrue(iceOutcome.valid());
        assertTrue(iceOutcome.totalDamage() > 0.0);
        assertEquals(darkOutcome.totalDamage(), iceOutcome.totalDamage(), 1e-6,
                "暗弱点选 b 分支、冰弱点选 a 分支，两分支倍率对称时伤害应一致");

        // 施加状态类型 211 且不存在状态类型 20 时，targetCondition 命中并触发 AdditionalTurn。
        int statusType211Id = data.specialStatuses().stream()
                .filter(ir -> ir.typeId() == 211)
                .findFirst()
                .orElseThrow()
                .id();
        MutableBattleState active211St = sim.initialState(darkCtx).toMutable();
        active211St.setSp(0, 20);
        active211St.addStatus(
                statusType211Id, 1.0, 2, 0, 0, false,
                com.hbr.planner.model.ir.EffectExitCond.PLAYER_TURN_END);
        var active211Outcome = sim.actionResolver().resolve(
                darkCtx, active211St, new ActionChoice(0, skill.id(), -1), new ArrayList<>());
        assertTrue(active211Outcome.valid());
        assertTrue((active211St.extraTurnMask() & 1) != 0,
                "存在状态类型 211 且无状态类型 20 时，分支后置 AdditionalTurn 应生效");
    }

    @Test
    void iMinaseSkill55ExecutesLv10BranchWithPreCritAndMultiHitAttack() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill skill = findSkill(data, 46002215); // IMinaseSkill55 (SKILL_SWITCH: 4 branches)
        BattleSimulator sim = new BattleSimulator();
        EnemySetup enemy = enemy(Map.of("ice", -50, "dark", -100), 1_000_000, 1_000_000);
        BattleContext ctx = context(data, skill, 10, enemy, "Ice");
        MutableBattleState st = sim.initialState(ctx).toMutable();
        st.setSp(0, 20);

        var outcome = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(0, skill.id(), -1), new ArrayList<>());
        assertTrue(outcome.valid());
        assertTrue(outcome.totalDamage() > 0.0, "IMinaseSkill55 应执行 8-hit 分支攻击");
        assertTrue(st.statusCount() > 0, "分支前置 CriticalModifier 应进入状态池");
        assertTrue(st.odGauge() > 10.0, "8-hit 分支攻击应产生多段 OD（远高于单段 2.5%）");
    }

    @Test
    void aMizuharaSkill52ExecutesConditionBranchWithDefenseDownFunnelAndAttack() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill skill = findSkill(data, 46005607); // AMizuharaSkill52 (SKILL_CONDITION)
        BattleSimulator sim = new BattleSimulator();
        EnemySetup enemy = enemy(Map.of("dark", -50), 1_000_000, 1_000_000);
        BattleContext ctx = context(data, skill, 10, enemy, "Dark");
        MutableBattleState st = sim.initialState(ctx).toMutable();
        st.setSp(0, 20);

        var outcome = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(0, skill.id(), -1), new ArrayList<>());
        assertTrue(outcome.valid());
        assertTrue(outcome.totalDamage() > 0.0, "AMizuharaSkill52 应执行分支攻击");
        assertTrue(st.statusCount() >= 1, "分支前置 DefenseDown 应保留在状态池（COUNT=1 Funnel 已随本次攻击消耗）");
        assertTrue(st.odGauge() > 12.5, "5-hit + Funnel 分支应产生超过 5-hit 基础的 OD");
    }

    @Test
    void aMizuharaSkill06SwitchesFromFirstCastToSubsequentCastViaPlayedSkillCount() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill skill = findSkill(data, 46005619); // AMizuharaSkill06 (PlayedSkillCount==0 ? +50% OD : +25% OD)
        BattleSimulator sim = new BattleSimulator();
        EnemySetup enemy = enemy(Map.of(), 100_000, 100_000);
        BattleContext ctx = context(data, skill, 1, enemy, "Dark");
        MutableBattleState st = sim.initialState(ctx).toMutable();
        st.setSp(0, 20);

        var first = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(0, skill.id(), 0), new ArrayList<>());
        assertTrue(first.valid());
        assertEquals(50.0, st.odGauge(), 1e-6, "首次释放应命中 06a 分支 (+50% OD)");
        assertEquals(0.0, first.totalDamage(), 1e-6, "SELF_DAMAGE 不应对敌方造成伤害");
        assertEquals(100_000.0, st.enemyDp(), 1e-6);

        var second = sim.actionResolver().resolve(
                ctx, st, new ActionChoice(0, skill.id(), 0), new ArrayList<>());
        assertTrue(second.valid());
        assertEquals(75.0, st.odGauge(), 1e-6, "第二次释放 PlayedSkillCount==1 应命中 06b 分支 (+25% OD)");
        assertFalse(st.broken());
    }

    @Test
    void iMinaseSkill06AllowsZeroSpWhenBranchCostModifierMatches() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill skill = findSkill(data, 46002211); // outer costModifier=null, branch overwriteCost=0 when type 211>0
        int statusType211Id = data.specialStatuses().stream()
                .filter(ir -> ir.typeId() == 211)
                .findFirst()
                .orElseThrow()
                .id();
        BattleSimulator sim = new BattleSimulator();
        EnemySetup enemy = enemy(Map.of("ice", -100), 100_000, 100_000);
        BattleContext baseCtx = context(data, skill, 10, enemy, "Ice");
        PartyMember m0 = baseCtx.party().get(0);
        PartyMember iMinase = new PartyMember(
                m0.index(), "IMinase", m0.styleId(), m0.role(), m0.element(), m0.weaponType(),
                m0.stats(), m0.skills(), m0.passives(), m0.equipment(), m0.limitBreak());
        List<PartyMember> party = new ArrayList<>(baseCtx.party());
        party.set(0, iMinase);
        BattleContext ctx = new BattleContext(
                baseCtx.mode(), baseCtx.config(), party, enemy, List.of(), baseCtx.statusCatalog(), 10);

        MutableBattleState st = sim.initialState(ctx).toMutable();
        st.setSp(0, 0);
        st.addStatus(statusType211Id, 1.0, 2, 0, 0, false, com.hbr.planner.model.ir.EffectExitCond.PLAYER_TURN_END);

        ActionChoice choice = new ActionChoice(0, skill.id(), -1);
        assertTrue(sim.actionResolver().validate(ctx, st, choice).isEmpty(),
                "分支 costModifier 将消耗覆写为 0 时，validate() 应允许 0 SP 释放");
        var outcome = sim.actionResolver().resolve(ctx, st, choice, new ArrayList<>());
        assertTrue(outcome.valid());
        assertEquals(0, st.sp(0));
        assertTrue(outcome.totalDamage() > 0.0);
    }

    @Test
    void iMinaseSkill06HonorsExplicitSelectedElementOverWeaknessHeuristic() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill skill = findSkill(data, 46002211); // IMinaseSkill06 (SKILL_SWITCH: Ice / Dark)
        BattleSimulator sim = new BattleSimulator();
        // 敌方仅弱冰：不传所选属性时启发式会选中冰分支 a。
        EnemySetup iceWeak = enemy(Map.of("ice", -100, "dark", 0), 100_000, 100_000);
        BattleContext ctx = context(data, skill, 10, iceWeak, "Ice");

        MutableBattleState heuristicSt = sim.initialState(ctx).toMutable();
        heuristicSt.setSp(0, 20);
        var heuristic = sim.actionResolver().resolve(
                ctx, heuristicSt, new ActionChoice(0, skill.id(), -1), new ArrayList<>());
        assertTrue(heuristic.valid());
        assertTrue(heuristic.totalDamage() > 0.0);

        // 显式传入 selectedElement=Dark 时应优先匹配暗分支 b，而不是回退到弱点启发式。
        MutableBattleState explicitSt = sim.initialState(ctx).toMutable();
        explicitSt.setSp(0, 20);
        ActionChoice explicit = new ActionChoice(0, skill.id(), -1, "Dark", false);
        assertTrue(sim.actionResolver().validate(ctx, explicitSt, explicit).isEmpty(),
                "显式所选属性存在于分支中时 validate() 不应报错");
        var explicitOutcome = sim.actionResolver().resolve(ctx, explicitSt, explicit, new ArrayList<>());
        assertTrue(explicitOutcome.valid());
        assertTrue(explicitOutcome.totalDamage() > 0.0, "暗分支应正常结算并造成伤害");
        assertTrue(explicitSt.morale(0) > 0, "分支后置 Morale 应生效");
        assertTrue(explicitOutcome.totalDamage() < heuristic.totalDamage(),
                "敌方仅弱冰时暗分支不享受弱点加成，伤害应低于冰分支");
    }

    @Test
    void hNaruseSkill51CastsWithoutSpInReinforcedModeAndReleasesIt() {
        CompiledMasterData data = CompiledDataFixtures.load();
        CompiledSkill skill = findSkill(data, 46009203); // HNaruseSkill51 (SKILL_CONDITION: IsReinforcedMode)
        BattleSimulator sim = new BattleSimulator();
        EnemySetup enemy = enemy(Map.of(), 10_000_000, 10_000_000);
        BattleContext ctx = context(data, skill, 10, enemy, "Dark");

        // 未进入沉浸模式时求值失败，命中次分支 b（DP 倍率 1.0）。
        MutableBattleState normalSt = sim.initialState(ctx).toMutable();
        normalSt.setSp(0, 20);
        var normal = sim.actionResolver().resolve(
                ctx, normalSt, new ActionChoice(0, skill.id(), -1), new ArrayList<>());
        assertTrue(normal.valid());

        // 沉浸模式下非 BY_SP 技能免除 SP 消耗，并命中首分支 a（DP 倍率 2.0）。
        MutableBattleState st = sim.initialState(ctx).toMutable();
        st.setSp(0, 0);
        st.setReinforcedMode(0, true, "Dark");
        ActionChoice choice = new ActionChoice(0, skill.id(), -1);
        assertTrue(sim.actionResolver().validate(ctx, st, choice).isEmpty(),
                "沉浸模式下非 BY_SP 技能应免除 SP 消耗");
        var outcome = sim.actionResolver().resolve(ctx, st, choice, new ArrayList<>());
        assertTrue(outcome.valid());
        assertTrue(outcome.totalDamage() > 0.0);
        assertTrue(outcome.totalDamage() > normal.totalDamage(),
                "沉浸模式应命中首分支（DP 倍率 2.0），伤害应高于次分支");
        assertEquals(0, st.sp(0));
        // 结算完成后应自动解除沉浸模式并清空沉浸属性。
        assertFalse(st.reinforcedMode(0), "结算后应自动解除沉浸模式");
        assertEquals("", st.reinforcedElement(0), "结算后应清空沉浸属性");
    }

    private static CompiledSkill findSkill(CompiledMasterData data, int id) {
        return data.skills().stream()
                .filter(s -> s.id() == id)
                .findFirst()
                .orElseThrow(() -> new AssertionError("Missing skill " + id));
    }

    private static EnemySetup enemy(Map<String, Integer> rawRes, long dp, long hp) {
        return new EnemySetup(
                "form-target",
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
