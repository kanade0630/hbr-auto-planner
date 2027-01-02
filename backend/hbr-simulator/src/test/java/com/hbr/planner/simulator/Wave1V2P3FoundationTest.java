package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.BuffSkillInput;
import com.hbr.planner.core.damage.DebuffSkillInput;
import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.dsl.BattleUnitView;
import com.hbr.planner.dsl.ConditionExpr;
import com.hbr.planner.dsl.ConditionParser;
import com.hbr.planner.dsl.DslFunctionRegistry;
import com.hbr.planner.dsl.DslFunctionSpec;
import com.hbr.planner.dsl.DslParamType;
import com.hbr.planner.dsl.DslReturnType;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.ActionDslContext;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.DslStateAdapter;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * V2-P3 Wave 1 基础契约综合单元测试。
 *
 * <p>覆盖概率模式、零装箱写时复制扩展、状态属性位掩码、W1 独立双层分桶、属性兼容消耗、
 * OVER_DRIVE_END 与 ONE_SHOT 生命周期，以及全部 56 个内置 DSL 函数的上下文接线与求值。</p>
 */
class Wave1V2P3FoundationTest {

    /** 主敌方槽位对应的状态池目标索引。 */
    private static final int ENEMY = BattleRuntimeState.ENEMY_TARGET_INDEX;

    /** 默认状态引擎实例。 */
    private static final DefaultStatusEngine ENGINE = new DefaultStatusEngine();

    /** DSL 求值器实例。 */
    private static final BattleDslEvaluator EVALUATOR = new BattleDslEvaluator();

    // ------------------------------------------------------------------ 公共夹具

    /** 加载真实编译数据中的状态目录。 */
    private static StatusCatalog catalog() {
        return CompiledDataFixtures.statusCatalog();
    }

    /** 按完整标签查询状态 ID。 */
    private static int statusId(String label) {
        return catalog().findByLabel(label).orElseThrow().id();
    }

    /** 按完整标签查询状态类型编号。 */
    private static int typeId(String label) {
        return catalog().findByLabel(label).orElseThrow().typeId();
    }

    /** 按状态类型名查询首个状态 ID。 */
    private static int statusIdByType(String type) {
        List<SpecialStatusIr> matches = catalog().findByType(type);
        assertFalse(matches.isEmpty(), "编译数据缺少状态类型: " + type);
        return matches.getFirst().id();
    }

    /** 构造带真实状态目录与指定概率模式的测试上下文。 */
    private static BattleContext contextWith(EnemySetup enemy, List<PartyMember> party, ProbabilisticMode mode) {
        BattleContext base = BattleContext.dummy(BattleMode.EX, 10, 10_000.0, 20_000.0);
        return new BattleContext(
                base.mode(),
                base.config(),
                party == null ? base.party() : party,
                enemy == null ? base.enemy() : enemy,
                base.activeRules(),
                catalog(),
                base.maxTurns(),
                Map.of(),
                SynchroConfig.NONE,
                IncomingDamageMode.AVERAGE,
                mode);
    }

    /** 初始化可变战斗状态。 */
    private static MutableBattleState newState(BattleContext ctx) {
        return new BattleSimulator().initialState(ctx).toMutable();
    }

    /** 构造指定属性与目标索引的非普通攻击技能配置。 */
    private static AttackProfile skill(String element, int targetIndex) {
        return new AttackProfile(1001, "slash", element == null ? List.of() : List.of(element), 1, false, targetIndex);
    }

    /** 构造多属性攻击配置。 */
    private static AttackProfile multiSkill(List<String> elements, int targetIndex) {
        return new AttackProfile(1002, "slash", elements, 1, false, targetIndex);
    }

    /** 构造带属性掩码的状态施加参数。 */
    private static StatusApplication app(
            int statusId,
            double value,
            int remaining,
            int targetIndex,
            boolean passive,
            EffectExitCond exitCond,
            int elementMask) {
        return new StatusApplication(
                statusId, "", value, remaining, 0, targetIndex, passive, exitCond, "", elementMask);
    }

    /** 提取状态池中匹配条件的数值列表并升序排序。 */
    private static List<Double> poolValues(
            MutableBattleState st, int statusId, int elementMask, boolean eternal, boolean passive) {
        List<Double> values = new ArrayList<>();
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusId(index) == statusId
                    && st.statusElementMask(index) == elementMask
                    && ((st.statusExitCond(index) == EffectExitCond.ETERNAL.ordinal()) == eternal)
                    && st.statusPassive(index) == passive) {
                values.add(st.statusValue(index));
            }
        }
        values.sort(Double::compare);
        return values;
    }

    /** 统计指定状态 ID 在池中的槽位数。 */
    private static int countSlots(MutableBattleState st, int statusId) {
        int count = 0;
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusId(index) == statusId) {
                count++;
            }
        }
        return count;
    }

    /** 查询指定状态 ID 的首个剩余持续次数（不存在时返回 -1）。 */
    private static int remainingOf(MutableBattleState st, int statusId) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusId(index) == statusId) {
                return st.statusRemaining(index);
            }
        }
        return -1;
    }

    /** 提取攻击增益行的数值并排序。 */
    private static List<Double> buffPowers(ModifierSnapshot snapshot) {
        return snapshot.buffs().stream().map(BuffSkillInput::maxPower).sorted(Double::compare).toList();
    }

    /** 提取减益行的数值并排序。 */
    private static List<Double> debuffPowers(List<DebuffSkillInput> rows) {
        return rows.stream().map(DebuffSkillInput::maxPower).sorted(Double::compare).toList();
    }

    // ------------------------------------------------------------------ 1. 属性位掩码与异常目录辅助

    /** 验证属性位掩码常量、转换函数、虚属性匹配与异常状态判定辅助。 */
    @Test
    void statusCatalogElementAndAilmentHelpers() {
        assertEquals(0, StatusCatalog.ELEMENT_NONE);
        assertEquals(1, StatusCatalog.ELEMENT_FIRE);
        assertEquals(2, StatusCatalog.ELEMENT_ICE);
        assertEquals(4, StatusCatalog.ELEMENT_THUNDER);
        assertEquals(8, StatusCatalog.ELEMENT_LIGHT);
        assertEquals(16, StatusCatalog.ELEMENT_DARK);
        assertEquals(32, StatusCatalog.ELEMENT_VOID);
        assertEquals(31, StatusCatalog.ELEMENT_FIVE_MASK);
        assertEquals(63, StatusCatalog.ELEMENT_ALL_MASK);

        assertEquals(StatusCatalog.ELEMENT_FIRE, StatusCatalog.elementMaskFromName("Fire"));
        assertEquals(StatusCatalog.ELEMENT_ICE, StatusCatalog.elementMaskFromName("ice"));
        assertEquals(StatusCatalog.ELEMENT_THUNDER, StatusCatalog.elementMaskFromName("THUNDER"));
        assertEquals(StatusCatalog.ELEMENT_LIGHT, StatusCatalog.elementMaskFromName("Light"));
        assertEquals(StatusCatalog.ELEMENT_DARK, StatusCatalog.elementMaskFromName("Dark"));
        assertEquals(StatusCatalog.ELEMENT_VOID, StatusCatalog.elementMaskFromName("void"));
        assertEquals(StatusCatalog.ELEMENT_NONE, StatusCatalog.elementMaskFromName(null));
        assertEquals(StatusCatalog.ELEMENT_NONE, StatusCatalog.elementMaskFromName(""));
        assertEquals(StatusCatalog.ELEMENT_NONE, StatusCatalog.elementMaskFromName("Slash"));
        assertEquals(
                StatusCatalog.ELEMENT_FIRE | StatusCatalog.ELEMENT_ICE,
                StatusCatalog.elementMaskFromNames(List.of("Fire", "Ice")));
        assertEquals(StatusCatalog.ELEMENT_NONE, StatusCatalog.elementMaskFromNames(null));
        assertEquals(
                StatusCatalog.ELEMENT_THUNDER | StatusCatalog.ELEMENT_DARK,
                StatusCatalog.elementMaskFromNames(Arrays.asList("Thunder", null, "Dark", "Unknown")));

        // 显式属性优先；无显式属性时仅在 iconElement 为真时从标签/类型文本识别元素名。
        SpecialStatusIr iconIr = new SpecialStatusIr(
                999001, 9001, "SpecialStatus.FireAttackUp", "FireAttackUp", "Buff", "", "AttackUp",
                false, false, false, true, false, false);
        assertEquals(
                StatusCatalog.ELEMENT_ICE,
                StatusCatalog.elementMaskFromStatus(iconIr, List.of("Ice")));
        assertEquals(
                StatusCatalog.ELEMENT_FIRE,
                StatusCatalog.elementMaskFromStatus(iconIr, List.of()));
        assertEquals(
                StatusCatalog.ELEMENT_NONE,
                StatusCatalog.elementMaskFromStatus(null, null));
        SpecialStatusIr nonIconIr = new SpecialStatusIr(
                999002, 9002, "SpecialStatus.FireAttackUp", "FireAttackUp", "Buff", "", "AttackUp",
                false, false, false, false, false, false);
        assertEquals(StatusCatalog.ELEMENT_NONE, StatusCatalog.elementMaskFromStatus(nonIconIr, List.of()));

        // 无属性状态匹配一切攻击；无属性攻击掩码不匹配带元素的状态；虚属性双向桥接五元素。
        assertTrue(StatusCatalog.elementMatchesAttack(StatusCatalog.ELEMENT_NONE, StatusCatalog.ELEMENT_FIRE));
        assertTrue(StatusCatalog.elementMatchesAttack(StatusCatalog.ELEMENT_NONE, StatusCatalog.ELEMENT_NONE));
        assertTrue(StatusCatalog.elementMatchesAttack(StatusCatalog.ELEMENT_FIRE, StatusCatalog.ELEMENT_FIRE));
        assertFalse(StatusCatalog.elementMatchesAttack(StatusCatalog.ELEMENT_FIRE, StatusCatalog.ELEMENT_ICE));
        assertFalse(StatusCatalog.elementMatchesAttack(StatusCatalog.ELEMENT_FIRE, StatusCatalog.ELEMENT_NONE));
        assertTrue(StatusCatalog.elementMatchesAttack(StatusCatalog.ELEMENT_FIRE, StatusCatalog.ELEMENT_VOID));
        assertTrue(StatusCatalog.elementMatchesAttack(StatusCatalog.ELEMENT_ICE, StatusCatalog.ELEMENT_VOID));
        assertTrue(StatusCatalog.elementMatchesAttack(StatusCatalog.ELEMENT_VOID, StatusCatalog.ELEMENT_LIGHT));
        assertTrue(StatusCatalog.elementMatchesAttack(StatusCatalog.ELEMENT_VOID, StatusCatalog.ELEMENT_DARK));
        assertTrue(StatusCatalog.elementMatchesAttack(StatusCatalog.ELEMENT_VOID, StatusCatalog.ELEMENT_VOID));

        assertEquals(
                List.of("Fire", "Void"),
                StatusCatalog.elementNamesFromMask(StatusCatalog.ELEMENT_FIRE | StatusCatalog.ELEMENT_VOID | 0x100));
        assertEquals(List.of(), StatusCatalog.elementNamesFromMask(0));
        assertEquals(6, StatusCatalog.elementNamesFromMask(StatusCatalog.ELEMENT_ALL_MASK).size());
        assertThrows(UnsupportedOperationException.class,
                () -> StatusCatalog.elementNamesFromMask(StatusCatalog.ELEMENT_FIRE).add("Ice"));

        for (String type : List.of(
                "Stun", "SuperStun", "Bind", "Confusion", "Virus", "FearOfDevil",
                "SuppressSp", "Infantilized", "Venom", "ContinuousSpDamage")) {
            assertTrue(StatusCatalog.isAilmentType(type), type);
            List<SpecialStatusIr> found = catalog().findByType(type);
            SpecialStatusIr ir = found.isEmpty()
                    ? new SpecialStatusIr(1, 1, "x", type, "", "", "", false, false, false, false, false, false)
                    : found.getFirst();
            assertTrue(StatusCatalog.isAilmentStatus(ir), type);
        }
        for (String type : List.of("Stun", "SuperStun", "Bind", "Confusion", "SuppressSp")) {
            assertTrue(StatusCatalog.isActionRestrictingAilmentType(type), type);
        }
        for (String type : Arrays.asList("Venom", "Infantilized", "Virus", "AttackUp", "", null)) {
            assertFalse(StatusCatalog.isActionRestrictingAilmentType(type), String.valueOf(type));
        }
        assertFalse(StatusCatalog.isAilmentType("AttackUp"));
        assertFalse(StatusCatalog.isAilmentType(null));
        assertFalse(StatusCatalog.isAilmentStatus(null));

        assertTrue(StatusCatalog.isWeaknessImplantType("ResistDownOverwrite"));
        assertTrue(StatusCatalog.isWeaknessImplantType("ResistDownGimmick"));
        assertFalse(StatusCatalog.isWeaknessImplantType("ResistDown"));
        assertFalse(StatusCatalog.isWeaknessImplantType(null));

        // StatusApplication 兼容 9 参构造器并归一化属性掩码。
        StatusApplication legacy = new StatusApplication(
                1, null, 10.0, 2, 0, 0, false, EffectExitCond.COUNT, null);
        assertEquals(StatusCatalog.ELEMENT_NONE, legacy.elementMask());
        assertEquals("", legacy.statusLabel());
        assertEquals("", legacy.limitCategory());
        StatusApplication masked = new StatusApplication(
                1, "", 10.0, 2, 0, 0, false, EffectExitCond.COUNT, "", 0x8000 | StatusCatalog.ELEMENT_FIRE);
        assertEquals(StatusCatalog.ELEMENT_FIRE, masked.elementMask());
    }

    // ------------------------------------------------------------------ 2. W1 独立双层分桶

    /** 验证 W1 限类按 属性桶 × 持续类别（永久/非永久） 独立保留 2 层，并与主动/被动隔离。 */
    @Test
    void w1IndependentTwoLayerBucketingAcrossElementAndDuration() {
        BattleContext ctx = contextWith(null, null, ProbabilisticMode.PESSIMISTIC);

        // ---- AttackUp：6 个桶（3 属性 × 2 持续类别）各施加 3 层，每桶独立保留 top-2 ----
        MutableBattleState st = newState(ctx);
        int attackUpId = statusId("SpecialStatus.AttackUp");
        double[][] buckets = {
                {11, 12, 13}, {21, 22, 23}, {31, 32, 33}, {41, 42, 43}, {51, 52, 53}, {61, 62, 63}
        };
        int[] masks = {
                StatusCatalog.ELEMENT_FIRE, StatusCatalog.ELEMENT_FIRE,
                StatusCatalog.ELEMENT_ICE, StatusCatalog.ELEMENT_ICE,
                StatusCatalog.ELEMENT_NONE, StatusCatalog.ELEMENT_NONE
        };
        boolean[] eternals = {false, true, false, true, false, true};
        for (int b = 0; b < buckets.length; b++) {
            for (double value : buckets[b]) {
                ENGINE.apply(ctx, st, app(
                        attackUpId, value, 5, 0, false,
                        eternals[b] ? EffectExitCond.ETERNAL : EffectExitCond.COUNT, masks[b]));
            }
        }
        assertEquals(12, countSlots(st, attackUpId));
        for (int b = 0; b < buckets.length; b++) {
            assertEquals(
                    List.of(buckets[b][1], buckets[b][2]),
                    poolValues(st, attackUpId, masks[b], eternals[b], false),
                    "桶 " + b + " 应保留最高的两层");
        }
        assertEquals(
                List.of(12.0, 13.0, 22.0, 23.0, 52.0, 53.0, 62.0, 63.0),
                buffPowers(ENGINE.modifiersFor(ctx, st, 0, skill("Fire", ENEMY))));
        assertEquals(
                List.of(32.0, 33.0, 42.0, 43.0, 52.0, 53.0, 62.0, 63.0),
                buffPowers(ENGINE.modifiersFor(ctx, st, 0, skill("Ice", ENEMY))));
        assertEquals(
                List.of(52.0, 53.0, 62.0, 63.0),
                buffPowers(ENGINE.modifiersFor(ctx, st, 0, skill("Thunder", ENEMY))));
        assertEquals(12, buffPowers(ENGINE.modifiersFor(ctx, st, 0, skill("Void", ENEMY))).size());

        // 主动与被动加攻互不挤占层数。
        ENGINE.apply(ctx, st, app(attackUpId, 200.0, 0, 0, true, EffectExitCond.ETERNAL, StatusCatalog.ELEMENT_FIRE));
        ENGINE.apply(ctx, st, app(attackUpId, 300.0, 0, 0, true, EffectExitCond.ETERNAL, StatusCatalog.ELEMENT_FIRE));
        assertEquals(14, countSlots(st, attackUpId));
        assertEquals(500.0, ENGINE.modifiersFor(ctx, st, 0, skill("Fire", ENEMY)).passiveAtk());

        // ---- CriticalRateUp：暴击率同样按属性与永久/非永久独立双层 ----
        MutableBattleState critRateState = newState(ctx);
        int critRateId = statusId("SpecialStatus.CriticalRateUp");
        double[][] critBuckets = {{10, 11, 12}, {20, 21, 22}, {30, 31, 32}, {50, 51, 52}};
        int[] critMasks = {
                StatusCatalog.ELEMENT_FIRE, StatusCatalog.ELEMENT_FIRE,
                StatusCatalog.ELEMENT_ICE, StatusCatalog.ELEMENT_NONE
        };
        boolean[] critEternal = {false, true, false, false};
        for (int b = 0; b < critBuckets.length; b++) {
            for (double value : critBuckets[b]) {
                ENGINE.apply(ctx, critRateState, app(
                        critRateId, value, 3, 0, false,
                        critEternal[b] ? EffectExitCond.ETERNAL : EffectExitCond.COUNT, critMasks[b]));
            }
        }
        assertEquals(8, countSlots(critRateState, critRateId));
        assertEquals(11 + 12 + 21 + 22 + 51 + 52,
                ENGINE.modifiersFor(ctx, critRateState, 0, skill("Fire", ENEMY)).critRateBonus());
        assertEquals(31 + 32 + 51 + 52,
                ENGINE.modifiersFor(ctx, critRateState, 0, skill("Ice", ENEMY)).critRateBonus());
        assertEquals(51 + 52,
                ENGINE.modifiersFor(ctx, critRateState, 0, skill("Thunder", ENEMY)).critRateBonus());

        // ---- CriticalDamageUp：主动按桶双层，被动全量保留 ----
        MutableBattleState critDmgState = newState(ctx);
        int critDmgId = statusId("SpecialStatus.CriticalDamageUp");
        for (double v : new double[]{11, 12, 13}) {
            ENGINE.apply(ctx, critDmgState, app(
                    critDmgId, v, 3, 0, false, EffectExitCond.COUNT, StatusCatalog.ELEMENT_FIRE));
        }
        for (double v : new double[]{21, 22, 23}) {
            ENGINE.apply(ctx, critDmgState, app(
                    critDmgId, v, 0, 0, false, EffectExitCond.ETERNAL, StatusCatalog.ELEMENT_FIRE));
        }
        assertEquals(List.of(12.0, 13.0), poolValues(
                critDmgState, critDmgId, StatusCatalog.ELEMENT_FIRE, false, false));
        assertEquals(List.of(22.0, 23.0), poolValues(
                critDmgState, critDmgId, StatusCatalog.ELEMENT_FIRE, true, false));
        assertEquals(12 + 13 + 22 + 23,
                ENGINE.modifiersFor(ctx, critDmgState, 0, skill("Fire", ENEMY)).critDamage().extraCritDmg());

        for (double v : new double[]{100, 200, 300, 400}) {
            ENGINE.apply(ctx, critDmgState, app(
                    critDmgId, v, 0, 1, true, EffectExitCond.ETERNAL, StatusCatalog.ELEMENT_FIRE));
        }
        assertEquals(4, poolValues(critDmgState, critDmgId, StatusCatalog.ELEMENT_FIRE, true, true).size());
        assertEquals(1000.0,
                ENGINE.modifiersFor(ctx, critDmgState, 1, skill("Fire", ENEMY)).critDamage().extraCritDmg());

        // ---- DefenseDown（敌方目标）：按属性与永久/非永久独立双层，并在 modifiersFor 中按攻击属性过滤 ----
        MutableBattleState defState = newState(ctx);
        int defDownId = statusId("SpecialStatus.DefenseDown");
        applyTriplet(ENGINE, ctx, defState, defDownId, ENEMY, 10, 3, false, StatusCatalog.ELEMENT_FIRE);
        applyTriplet(ENGINE, ctx, defState, defDownId, ENEMY, 20, 3, true, StatusCatalog.ELEMENT_FIRE);
        applyTriplet(ENGINE, ctx, defState, defDownId, ENEMY, 30, 3, false, StatusCatalog.ELEMENT_ICE);
        applyTriplet(ENGINE, ctx, defState, defDownId, ENEMY, 50, 3, false, StatusCatalog.ELEMENT_NONE);
        assertEquals(8, countSlots(defState, defDownId));
        assertEquals(
                List.of(11.0, 12.0, 21.0, 22.0, 51.0, 52.0),
                debuffPowers(ENGINE.modifiersFor(ctx, defState, 0, skill("Fire", ENEMY)).debuffs()));
        assertEquals(
                List.of(31.0, 32.0, 51.0, 52.0),
                debuffPowers(ENGINE.modifiersFor(ctx, defState, 0, skill("Ice", ENEMY)).debuffs()));

        // ---- ResistDown 与 Fragile 各自保持独立的属性 × 持续类别 双层桶 ----
        MutableBattleState resState = newState(ctx);
        int resistDownId = statusId("SpecialStatus.ResistDown");
        int fragileId = statusId("SpecialStatus.Fragile");
        applyTriplet(ENGINE, ctx, resState, resistDownId, ENEMY, 10, 3, false, StatusCatalog.ELEMENT_FIRE);
        applyTriplet(ENGINE, ctx, resState, resistDownId, ENEMY, 20, 3, true, StatusCatalog.ELEMENT_FIRE);
        applyTriplet(ENGINE, ctx, resState, resistDownId, ENEMY, 30, 3, false, StatusCatalog.ELEMENT_ICE);
        applyTriplet(ENGINE, ctx, resState, fragileId, ENEMY, 40, 3, false, StatusCatalog.ELEMENT_FIRE);
        applyTriplet(ENGINE, ctx, resState, fragileId, ENEMY, 60, 3, true, StatusCatalog.ELEMENT_FIRE);
        assertEquals(6, countSlots(resState, resistDownId));
        assertEquals(4, countSlots(resState, fragileId));
        assertEquals(
                List.of(11.0, 12.0, 21.0, 22.0),
                debuffPowers(ENGINE.modifiersFor(ctx, resState, 0, skill("Fire", ENEMY)).weaknesses()));
        assertEquals(
                List.of(41.0, 42.0, 61.0, 62.0),
                debuffPowers(ENGINE.modifiersFor(ctx, resState, 0, skill("Fire", ENEMY)).fragiles()));
        assertEquals(
                List.of(31.0, 32.0),
                debuffPowers(ENGINE.modifiersFor(ctx, resState, 0, skill("Ice", ENEMY)).weaknesses()));

        // ---- selectSlots 防御性路径：绕过 apply 直写池时同样按 W1 分桶取 top-2 ----
        MutableBattleState rawState = newState(ctx);
        for (double v : new double[]{10, 20, 30}) {
            rawState.addStatus(attackUpId, v, 3, 0, 0, false, EffectExitCond.COUNT, StatusCatalog.ELEMENT_FIRE);
        }
        assertEquals(List.of(20.0, 30.0), buffPowers(ENGINE.modifiersFor(ctx, rawState, 0, skill("Fire", ENEMY))));
    }

    /** 向指定目标施加同一限类的 3 层数值（起始值 base 到 base+2），供分桶测试复用。 */
    private static void applyTriplet(
            DefaultStatusEngine engine,
            BattleContext ctx,
            MutableBattleState st,
            int statusId,
            int targetIndex,
            double base,
            int remaining,
            boolean eternal,
            int mask) {
        for (int offset = 0; offset < 3; offset++) {
            engine.apply(ctx, st, app(
                    statusId, base + offset, remaining, targetIndex, false,
                    eternal ? EffectExitCond.ETERNAL : EffectExitCond.COUNT, mask));
        }
    }

    // ------------------------------------------------------------------ 3. 属性兼容与消耗

    /** 验证跨属性攻击不享受也不消耗对应属性增益，虚属性攻击匹配并消耗五元素状态。 */
    @Test
    void elementCompatibilityInModifiersAndConsumption() {
        BattleContext ctx = contextWith(null, null, ProbabilisticMode.PESSIMISTIC);
        MutableBattleState st = newState(ctx);
        int attackUpId = statusId("SpecialStatus.AttackUp");

        // 同一状态 ID 不同属性桶独立分桶共存，直接写入多条以精确跟踪剩余次数。
        ENGINE.apply(ctx, st, app(attackUpId, 40.0, 3, 0, false, EffectExitCond.COUNT, StatusCatalog.ELEMENT_FIRE));
        st.addStatus(attackUpId, 50.0, 3, 0, 0, false, EffectExitCond.COUNT, StatusCatalog.ELEMENT_ICE);
        st.addStatus(attackUpId, 60.0, 3, 0, 0, false, EffectExitCond.COUNT, StatusCatalog.ELEMENT_NONE);
        st.addStatus(attackUpId, 33.0, 0, 0, 0, true, EffectExitCond.ETERNAL, StatusCatalog.ELEMENT_FIRE);

        ModifierSnapshot fireMod = ENGINE.modifiersFor(ctx, st, 0, skill("Fire", ENEMY));
        assertEquals(List.of(40.0, 60.0), buffPowers(fireMod));
        assertEquals(33.0, fireMod.passiveAtk());

        ModifierSnapshot iceMod = ENGINE.modifiersFor(ctx, st, 0, skill("Ice", ENEMY));
        assertEquals(List.of(50.0, 60.0), buffPowers(iceMod));
        assertEquals(0.0, iceMod.passiveAtk());

        ModifierSnapshot voidMod = ENGINE.modifiersFor(ctx, st, 0, skill("Void", ENEMY));
        assertEquals(List.of(40.0, 50.0, 60.0), buffPowers(voidMod));
        assertEquals(33.0, voidMod.passiveAtk());

        ModifierSnapshot thunderMod = ENGINE.modifiersFor(ctx, st, 0, skill("Thunder", ENEMY));
        assertEquals(List.of(60.0), buffPowers(thunderMod));
        assertEquals(0.0, thunderMod.passiveAtk());

        // 无属性攻击（或空 profile）只匹配无属性状态，不匹配带元素状态。
        assertEquals(List.of(60.0), buffPowers(ENGINE.modifiersFor(ctx, st, 0, multiSkill(List.of(), ENEMY))));
        assertEquals(List.of(60.0), buffPowers(ENGINE.modifiersFor(ctx, st, 0, null)));

        // 普通攻击不会触发 onAttackSkillUsed 消耗。
        AttackProfile normalFire = new AttackProfile(0, "slash", List.of("Fire"), 1, true, ENEMY);
        ENGINE.onAttackSkillUsed(ctx, st, 0, normalFire);
        assertEquals(3, remainingOfValue(st, 40.0));

        // 使用冰技能：火 COUNT 不扣减，冰与无属性 COUNT 各扣 1 次。
        ENGINE.onAttackSkillUsed(ctx, st, 0, skill("Ice", ENEMY));
        assertEquals(3, remainingOfValue(st, 40.0));
        assertEquals(2, remainingOfValue(st, 50.0));
        assertEquals(2, remainingOfValue(st, 60.0));

        // 使用雷技能：火、冰均不扣减，无属性扣减至 1。
        ENGINE.onAttackSkillUsed(ctx, st, 0, skill("Thunder", ENEMY));
        assertEquals(3, remainingOfValue(st, 40.0));
        assertEquals(2, remainingOfValue(st, 50.0));
        assertEquals(1, remainingOfValue(st, 60.0));

        // 使用虚技能：匹配火与冰并各扣 1 次，无属性扣减至 0 移除。
        ENGINE.onAttackSkillUsed(ctx, st, 0, skill("Void", ENEMY));
        assertEquals(2, remainingOfValue(st, 40.0));
        assertEquals(1, remainingOfValue(st, 50.0));
        assertEquals(-1, remainingOfValue(st, 60.0));
        assertEquals(3, st.statusCount());

        // 使用火技能：火扣至 1，冰保持 1，被动 ETERNAL 不受影响。
        ENGINE.onAttackSkillUsed(ctx, st, 0, skill("Fire", ENEMY));
        assertEquals(1, remainingOfValue(st, 40.0));
        assertEquals(1, remainingOfValue(st, 50.0));
        assertEquals(1, countPassiveSlots(st, attackUpId));

        // 敌方减益同样按属性匹配与消耗。
        MutableBattleState enemyState = newState(ctx);
        int defenseDownId = statusId("SpecialStatus.DefenseDown");
        enemyState.addStatus(defenseDownId, 30.0, 2, 0, ENEMY, false, EffectExitCond.COUNT, StatusCatalog.ELEMENT_FIRE);
        enemyState.addStatus(defenseDownId, 25.0, 2, 0, ENEMY, false, EffectExitCond.COUNT, StatusCatalog.ELEMENT_ICE);
        assertEquals(List.of(30.0),
                debuffPowers(ENGINE.modifiersFor(ctx, enemyState, 0, skill("Fire", ENEMY)).debuffs()));
        assertEquals(List.of(25.0),
                debuffPowers(ENGINE.modifiersFor(ctx, enemyState, 0, skill("Ice", ENEMY)).debuffs()));
        ENGINE.onAttackSkillUsed(ctx, enemyState, 0, skill("Fire", ENEMY));
        assertEquals(1, remainingOfValue(enemyState, 30.0));
        assertEquals(2, remainingOfValue(enemyState, 25.0));
    }

    /** 按状态数值查找槽位剩余持续次数。 */
    private static int remainingOfValue(MutableBattleState st, double value) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (Double.compare(st.statusValue(index), value) == 0) {
                return st.statusRemaining(index);
            }
        }
        return -1;
    }

    /** 统计指定状态 ID 的被动状态槽位数。 */
    private static int countPassiveSlots(MutableBattleState st, int statusId) {
        int count = 0;
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusId(index) == statusId && st.statusPassive(index)) {
                count++;
            }
        }
        return count;
    }

    // ------------------------------------------------------------------ 4. OVER_DRIVE_END / ONE_SHOT 生命周期

    /** 验证 OVER_DRIVE_END 清理（含领域属性清空）与 ONE_SHOT 首次有效触发即移除。 */
    @Test
    void overDriveEndAndOneShotLifecycleCleanup() throws Exception {
        BattleContext ctx = contextWith(null, null, ProbabilisticMode.PESSIMISTIC);
        assertTrue(com.hbr.planner.simulator.spi.StatusEngine.class
                .getMethod("onOverDriveEnd", BattleContext.class, MutableBattleState.class)
                .isDefault());

        // ---- OVER_DRIVE_END ----
        MutableBattleState st = newState(ctx);
        int zoneId = statusId("SpecialStatus.RiceFieldZone");
        st.setZoneElement("RiceFieldZone");
        st.addStatus(zoneId, 1.25, 5, 0, 0, false, EffectExitCond.OVER_DRIVE_END);
        int attackUpId = statusId("SpecialStatus.AttackUp");
        st.addStatus(attackUpId, 40.0, 4, 0, 0, false, EffectExitCond.OVER_DRIVE_END);
        st.addStatus(attackUpId, 20.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END);
        st.addStatus(attackUpId, 30.0, 3, 0, 0, false, EffectExitCond.ETERNAL);

        ENGINE.onOverDriveEnd(ctx, st);
        assertEquals("", st.zoneElement());
        assertEquals(2, st.statusCount());
        assertEquals(List.of(2, 3), List.of(st.statusRemaining(0), st.statusRemaining(1)));

        // 非领域 OVER_DRIVE_END 清理不应误清仍保留领域的 zoneElement。
        MutableBattleState nonZoneOd = newState(ctx);
        nonZoneOd.setZoneElement("RiceFieldZone");
        nonZoneOd.addStatus(attackUpId, 40.0, 4, 0, 0, false, EffectExitCond.OVER_DRIVE_END);
        ENGINE.onOverDriveEnd(ctx, nonZoneOd);
        assertEquals("RiceFieldZone", nonZoneOd.zoneElement());

        // ---- ONE_SHOT 首次有效消耗即移除，跨属性不触发 ----
        MutableBattleState oneShot = newState(ctx);
        oneShot.addStatus(attackUpId, 40.0, 5, 0, 0, false, EffectExitCond.ONE_SHOT, StatusCatalog.ELEMENT_FIRE);
        assertEquals(1, countSlots(oneShot, attackUpId));
        assertEquals(5, remainingOfValue(oneShot, 40.0));

        ENGINE.onAttackSkillUsed(ctx, oneShot, 0, skill("Ice", ENEMY));
        assertEquals(5, remainingOfValue(oneShot, 40.0), "冰技能不应消耗火属性 ONE_SHOT");

        ENGINE.onAttackSkillUsed(ctx, oneShot, 0, skill("Fire", ENEMY));
        assertEquals(0, oneShot.statusCount(), "火属性 ONE_SHOT 首次匹配即整体移除，即使 remaining=5");

        // 虚属性攻击也可触发火属性 ONE_SHOT 移除。
        oneShot.addStatus(attackUpId, 41.0, 5, 0, 0, false, EffectExitCond.ONE_SHOT, StatusCatalog.ELEMENT_FIRE);
        ENGINE.onAttackSkillUsed(ctx, oneShot, 0, skill("Void", ENEMY));
        assertEquals(0, oneShot.statusCount());

        // onAdditionalEnemyHit 同样立即移除敌方目标身上的 ONE_SHOT。
        int defDownId = statusId("SpecialStatus.DefenseDown");
        oneShot.addStatus(defDownId, 25.0, 7, 0, ENEMY, false, EffectExitCond.ONE_SHOT, StatusCatalog.ELEMENT_ICE);
        oneShot.addStatus(defDownId, 30.0, 2, 0, ENEMY, false, EffectExitCond.COUNT, StatusCatalog.ELEMENT_ICE);
        ENGINE.onAdditionalEnemyHit(ctx, oneShot, ENEMY);
        assertEquals(1, oneShot.statusCount());
        assertEquals(1, remainingOfValue(oneShot, 30.0));

        // 敌方目标作为 profile.targetIndex 时，onAttackSkillUsed 也处理敌方 ONE_SHOT 与元素匹配。
        oneShot.addStatus(defDownId, 26.0, 4, 0, -2, false, EffectExitCond.ONE_SHOT, StatusCatalog.ELEMENT_ICE);
        ENGINE.onAttackSkillUsed(ctx, oneShot, 0, skill("Fire", -2));
        assertEquals(2, countSlots(oneShot, defDownId), "冰属性敌方 ONE_SHOT 不被火技能移除");
        ENGINE.onAttackSkillUsed(ctx, oneShot, 0, skill("Ice", -2));
        assertEquals(1, countSlots(oneShot, defDownId));

        // consumeAndComputeAmplifier 对 ONE_SHOT 放大器直接移除而非递减。
        int giveBuffUpId = statusIdByType("GiveAttackBuffUp");
        oneShot.addStatus(giveBuffUpId, 0.25, 5, 0, 0, false, EffectExitCond.ONE_SHOT);
        int beforeAmplifier = oneShot.statusCount();
        DefaultStatusEngine.AmplifierEffect effect =
                DefaultStatusEngine.consumeAndComputeAmplifier(ctx, oneShot, 0, true, false, false);
        assertEquals(1.25, effect.valueMultiplier(), 1e-9);
        assertEquals(beforeAmplifier - 1, oneShot.statusCount());
        assertEquals(-1, remainingOfValue(oneShot, 0.25));
    }

    /** 统计指定状态槽位数并返回其首个剩余次数的校验辅助（存在多条返回 -1）。 */
    // ------------------------------------------------------------------ 5. 运行时技能形态覆盖 COW

    /** 验证运行时技能形态覆盖表的写时复制隔离、清理与相等性/哈希契约。 */
    @Test
    void skillFormOverrideCowAndStateContract() {
        BattleContext ctx = contextWith(null, null, ProbabilisticMode.PESSIMISTIC);
        MutableBattleState st = newState(ctx);
        assertEquals(0, st.skillFormOverrideCount());
        assertEquals(0, st.skillFormOverride(0, 101));
        assertEquals(0, st.skillFormOverrideKeys().length);

        st.setSkillFormOverride(0, 101, 9001);
        st.setSkillFormOverride(1, 102, 9002);
        st.setSkillFormOverride(0, 103, 9003);
        assertEquals(3, st.skillFormOverrideCount());
        assertEquals(MutableBattleState.skillFormKey(0, 101), st.rawSkillFormOverrideKeys()[0]);

        BattleRuntimeState snap = st.freeze();
        assertEquals(9001, snap.skillFormOverride(0, 101));
        assertEquals(9002, snap.skillFormOverride(1, 102));
        assertEquals(9003, snap.skillFormOverride(0, 103));
        assertEquals(3, snap.skillFormOverrideCount());
        assertEquals(3, snap.skillFormOverrideKeys().length);
        assertArrayEquals(new int[]{
                MutableBattleState.skillFormKey(0, 101),
                MutableBattleState.skillFormKey(1, 102),
                MutableBattleState.skillFormKey(0, 103)
        }, snap.skillFormOverrideKeys());
        assertArrayEquals(new int[]{9001, 9002, 9003}, snap.skillFormOverrideValues());

        // 同一逻辑前缀但尾部容量不同，不影响 equals/hashCode/stateHash。
        MutableBattleState branch = snap.toMutable();
        assertEquals(snap, branch.freeze());
        assertEquals(snap.hashCode(), branch.freeze().hashCode());
        assertEquals(snap.stateHash(), branch.freeze().stateHash());

        // 在 branch 上更新、追加、删除，snap 完全不受影响。
        branch.setSkillFormOverride(0, 101, 7777);
        branch.setSkillFormOverride(0, 104, 8888);
        branch.clearSkillFormOverride(1, 102);
        assertEquals(9001, snap.skillFormOverride(0, 101));
        assertEquals(9002, snap.skillFormOverride(1, 102));
        assertEquals(3, snap.skillFormOverrideCount());
        assertEquals(7777, branch.skillFormOverride(0, 101));
        assertEquals(8888, branch.skillFormOverride(0, 104));
        assertEquals(0, branch.skillFormOverride(1, 102));
        assertEquals(3, branch.skillFormOverrideCount());
        assertNotEquals(snap, branch.freeze());
        assertNotEquals(snap.stateHash(), branch.freeze().stateHash());

        // overrideSkillId <= 0 等价于移除该键。
        branch.setSkillFormOverride(0, 101, 0);
        assertEquals(0, branch.skillFormOverride(0, 101));
        assertEquals(2, branch.skillFormOverrideCount());

        // 派生快照 copy 保持相等。
        BattleRuntimeState branchSnap = branch.freeze();
        BattleRuntimeState copied = branchSnap.copy();
        assertEquals(branchSnap, copied);
        assertEquals(branchSnap.hashCode(), copied.hashCode());
        assertEquals(branchSnap.stateHash(), copied.stateHash());

        // 清空全部覆盖后回到空状态并等价于从未写入的新状态。
        branch.clearSkillFormOverrides();
        assertEquals(0, branch.skillFormOverrideCount());
        assertEquals(0, branch.skillFormOverrideKeys().length);
        assertEquals(newState(ctx).freeze(), branch.freeze());
        assertEquals(newState(ctx).freeze().stateHash(), branch.freeze().stateHash());
    }

    // ------------------------------------------------------------------ 6. RoleAbility 标记与异常/图标辅助

    /** 验证鬼神/全体攻击运行时标记、无法行动判定与图标计数辅助。 */
    @Test
    void roleAbilityFlagsAndAilmentAndIconHelpers() {
        BattleContext ctx = contextWith(null, null, ProbabilisticMode.PESSIMISTIC);
        MutableBattleState st = newState(ctx);

        assertEquals(0, st.ogreModeMask());
        assertEquals(0, st.ogreRecoilMask());
        assertFalse(st.allOutAttackAvailable());
        assertFalse(st.allOutAttackUsed());

        st.setOgreMode(1, true);
        st.setOgreMode(3, true);
        st.setOgreRecoil(2, true);
        st.setOgreRecoilMask(st.ogreRecoilMask() | (1 << 4));
        st.setAllOutAttackAvailable(true);
        st.setAllOutAttackUsed(true);

        BattleRuntimeState snap = st.freeze();
        assertEquals(0b1010, snap.ogreModeMask());
        assertTrue(snap.ogreMode(1));
        assertTrue(snap.ogreMode(3));
        assertFalse(snap.ogreMode(0));
        assertEquals((1 << 2) | (1 << 4), snap.ogreRecoilMask());
        assertTrue(snap.ogreRecoil(2));
        assertTrue(snap.ogreRecoil(4));
        assertTrue(snap.allOutAttackAvailable());
        assertTrue(snap.allOutAttackUsed());

        st.setOgreMode(1, false);
        st.setOgreRecoil(2, false);
        st.setAllOutAttackAvailable(false);
        assertTrue(snap.ogreMode(1), "冻结快照的标记不受后续可变写入影响");
        assertTrue(snap.ogreRecoil(2));
        assertTrue(snap.allOutAttackAvailable());
        assertFalse(st.allOutAttackAvailable());
        assertTrue(st.allOutAttackUsed());

        // ---- 无法行动与异常状态判定 ----
        assertFalse(ENGINE.isActionRestricted(ctx, st, 0));
        assertFalse(ENGINE.isActionRestricted(ctx, st, -1));
        assertFalse(ENGINE.isActionRestricted(ctx, st, ctx.partySize()));

        // 鬼神反噬直接限制行动。
        assertTrue(ENGINE.isActionRestricted(ctx, st, 4), "成员 4 带有 ogreRecoil 位");

        // 毒（Venom）属于异常但不限制行动。
        int venomId = statusIdByType("Venom");
        st.addStatus(venomId, 1.0, 3, 0, 0, false, EffectExitCond.COUNT);
        assertTrue(ENGINE.isAilmentStatus(ctx, venomId));
        assertFalse(ENGINE.isActionRestricted(ctx, st, 0));
        assertTrue(ENGINE.isActionRestricted(ctx, st, 4));

        // 眩晕、强眩晕、束缚、混乱、SP 抑制均限制行动。
        int[] restrictMembers = {0, 1, 2, 3, 5};
        String[] restrictTypes = {"Stun", "SuperStun", "Bind", "Confusion", "SuppressSp"};
        for (int i = 0; i < restrictTypes.length; i++) {
            int target = restrictMembers[i];
            st.setOgreRecoil(target, false);
            st.removeStatusesForTarget(target);
            int ailmentId = statusIdByType(restrictTypes[i]);
            st.addStatus(ailmentId, 1.0, 2, 0, target, false, EffectExitCond.COUNT);
            assertTrue(ENGINE.isAilmentStatus(ctx, ailmentId), restrictTypes[i]);
            assertTrue(ENGINE.isActionRestricted(ctx, st, target), restrictTypes[i] + " 应限制行动");
        }
        st.removeStatusesForTarget(2);
        assertFalse(ENGINE.isActionRestricted(ctx, st, 2));

        // ---- 图标计数：被动状态仅在 showIconFromPassive 为真时计入 ----
        MutableBattleState iconState = newState(ctx);
        int attackUpId = statusId("SpecialStatus.AttackUp");
        int attackUpTypeId = typeId("SpecialStatus.AttackUp");
        int fragileId = statusId("SpecialStatus.Fragile");
        int fragileTypeId = typeId("SpecialStatus.Fragile");
        iconState.addStatus(attackUpId, 10.0, 2, 0, 0, false, EffectExitCond.COUNT);
        iconState.addStatus(attackUpId, 10.0, 2, 0, 0, true, EffectExitCond.ETERNAL);
        iconState.addStatus(attackUpId, 10.0, 2, 0, 0, true, EffectExitCond.ETERNAL);
        iconState.addStatus(fragileId, 10.0, 2, 0, ENEMY, true, EffectExitCond.ETERNAL);

        assertEquals(1, ENGINE.countSpecialStatusIconsByType(ctx, iconState, 0, attackUpTypeId));
        assertEquals(1, ENGINE.countSpecialStatusIconsByType(ctx, iconState, ENEMY, fragileTypeId));
        assertEquals(0, ENGINE.countSpecialStatusIconsByType(ctx, iconState, 1, attackUpTypeId));

        BattleDslEvaluator evaluator = EVALUATOR;
        BattleDslState playerDsl = DslStateAdapter.toDslState(ctx, iconState, 0);
        assertEquals(1.0, evaluator.evaluateNumber(
                new ConditionExpr.FunctionCall("SpecialStatusIconCountByType", List.of(String.valueOf(attackUpTypeId))),
                playerDsl));
        assertEquals(3.0, evaluator.evaluateNumber(
                new ConditionExpr.FunctionCall("SpecialStatusCountByType", List.of(String.valueOf(attackUpTypeId))),
                playerDsl));
        BattleDslState enemyDsl = DslStateAdapter.toDslState(ctx, iconState.freeze(), ENEMY);
        assertEquals(1.0, evaluator.evaluateNumber(
                new ConditionExpr.FunctionCall(
                        "SpecialStatusIconCountByType", List.of(String.valueOf(fragileTypeId))),
                enemyDsl));
    }

    // ------------------------------------------------------------------ 7. DSL / 机制计数器 COW 与契约

    /** 验证状态属性掩码、追击计数与机制计数数组的写时复制、null 等价全零及清理重置语义。 */
    @Test
    void dslAndGimmickCountersCowEqualsHashAndEnemyCountdownReset() {
        BattleContext ctx = contextWith(null, null, ProbabilisticMode.PESSIMISTIC);
        MutableBattleState st = newState(ctx);

        // 初始未写入时懒数组保持 null，equals/hashCode/stateHash 与全零数组等价。
        MutableBattleState touched = newState(ctx);
        touched.setBreakHitCount(0, 3);
        touched.setBreakHitCount(0, 0);
        touched.setRemoveDebuffCount(1, 2);
        touched.setRemoveDebuffCount(1, 0);
        touched.setEnemyCountdownTurn(0, 5);
        touched.setEnemyCountdownTurn(0, -9);
        touched.setInfantilizedLevel(0, 4);
        touched.setInfantilizedLevel(0, -1);
        assertEquals(0, touched.enemyCountdownTurn(0));
        assertEquals(0, touched.infantilizedLevel(0));
        assertEquals(st.freeze(), touched.freeze());
        assertEquals(st.freeze().hashCode(), touched.freeze().hashCode());
        assertEquals(st.freeze().stateHash(), touched.freeze().stateHash());

        // ---- statusElementMasks：7 参默认 0、8 参显式指定、COW、removeStatus 平移清零 ----
        int attackUpId = statusId("SpecialStatus.AttackUp");
        st.addStatus(attackUpId, 10.0, 2, 0, 0, false, EffectExitCond.COUNT);
        assertEquals(0, st.statusElementMask(0));
        assertEquals(0, st.rawStatusElementMasks()[0]);
        int secondIndex = st.addStatus(
                attackUpId, 20.0, 2, 0, 0, false, EffectExitCond.COUNT.ordinal(), StatusCatalog.ELEMENT_ICE);
        assertEquals(1, secondIndex);
        assertEquals(StatusCatalog.ELEMENT_ICE, st.statusElementMask(1));
        st.setStatusElementMask(0, StatusCatalog.ELEMENT_FIRE | 0x4000);
        assertEquals(StatusCatalog.ELEMENT_FIRE, st.statusElementMask(0));

        BattleRuntimeState maskSnap = st.freeze();
        assertArrayEquals(new int[]{StatusCatalog.ELEMENT_FIRE, StatusCatalog.ELEMENT_ICE}, maskSnap.statusElementMasks());
        assertEquals(StatusCatalog.ELEMENT_FIRE, maskSnap.statusElementMask(0));

        MutableBattleState maskBranch = maskSnap.toMutable();
        maskBranch.setStatusElementMask(0, StatusCatalog.ELEMENT_THUNDER);
        maskBranch.removeStatus(1);
        assertEquals(1, maskBranch.statusCount());
        assertEquals(StatusCatalog.ELEMENT_THUNDER, maskBranch.statusElementMask(0));
        assertEquals(0, maskBranch.rawStatusElementMasks()[1], "移除槽位后尾部数组应清零");
        assertEquals(StatusCatalog.ELEMENT_FIRE, maskSnap.statusElementMask(0), "冻结快照属性掩码不受修改影响");
        assertEquals(2, maskSnap.statusCount());
        assertNotEquals(maskSnap.stateHash(), maskBranch.freeze().stateHash());

        // ---- breakHitCounts / removeDebuffCounts 写时复制 ----
        st.setBreakHitCount(0, 2);
        st.incrementBreakHitCount(0);
        st.setRemoveDebuffCount(1, 4);
        st.incrementRemoveDebuffCount(1);
        assertEquals(3, st.breakHitCount(0));
        assertEquals(5, st.removeDebuffCount(1));

        BattleRuntimeState countersSnap = st.freeze();
        MutableBattleState counterBranch = countersSnap.toMutable();
        counterBranch.incrementBreakHitCount(0);
        counterBranch.incrementRemoveDebuffCount(1);
        counterBranch.setEnemyCountdownTurn(1, 6);
        counterBranch.setInfantilizedLevel(0, 3);
        counterBranch.setInfantilizedLevel(ENEMY, 4);
        counterBranch.setInfantilizedLevel(-2, 5);
        counterBranch.setInfantilizedLevel(-3, 6);

        assertEquals(3, countersSnap.breakHitCount(0));
        assertEquals(5, countersSnap.removeDebuffCount(1));
        assertEquals(0, countersSnap.enemyCountdownTurn(1));
        assertEquals(0, countersSnap.infantilizedLevel(0));
        assertEquals(0, countersSnap.infantilizedLevel(ENEMY));

        assertEquals(4, counterBranch.breakHitCount(0));
        assertEquals(6, counterBranch.removeDebuffCount(1));
        assertEquals(6, counterBranch.enemyCountdownTurn(1));
        assertEquals(3, counterBranch.infantilizedLevel(0));
        assertEquals(4, counterBranch.infantilizedLevel(ENEMY));
        assertEquals(4, counterBranch.infantilizedLevel(-1));
        assertEquals(5, counterBranch.infantilizedLevel(-2));
        assertEquals(6, counterBranch.infantilizedLevel(-3));
        assertEquals(4, counterBranch.infantilizedLevels()[ctx.partySize()], "敌方 -1 对应 partySize + 0 下标");
        assertNotEquals(countersSnap, counterBranch.freeze());
        assertNotEquals(countersSnap.hashCode(), counterBranch.freeze().hashCode());
        assertNotEquals(countersSnap.stateHash(), counterBranch.freeze().stateHash());

        // 外部直接修改返回的拷贝不影响内部状态。
        int[] externalCopy = counterBranch.breakHitCounts();
        externalCopy[0] = 999;
        assertEquals(4, counterBranch.breakHitCount(0));

        // resetEnemyAiState 与 summonEnemy 对 enemyCountdownTurns 清零保持写时复制隔离。
        MutableBattleState countdownState = countersSnap.toMutable();
        countdownState.setEnemyCountdownTurn(1, 7);
        BattleRuntimeState countdownSnap = countdownState.freeze();
        countdownState.resetEnemyAiState(1);
        assertEquals(0, countdownState.enemyCountdownTurn(1));
        assertEquals(7, countdownSnap.enemyCountdownTurn(1), "resetEnemyAiState 不得破坏共享快照的倒计时数组");

        countdownState.setEnemyCountdownTurn(1, 8);
        EnemySetup summonSetup = new EnemySetup(
                "summon-target", 100, 1.0, 0, 0, 1.0,
                EnemyResistancesIr.fromRaw(Map.of(), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 500, "main", false)),
                List.of(new EnemyBarIr("hp", 500, "main", false)),
                null, 100.0, 300.0, 1, 100);
        int summonedSlot = countdownState.summonEnemy(summonSetup);
        if (summonedSlot >= 0) {
            assertEquals(0, countdownState.enemyCountdownTurn(summonedSlot));
        }

        // ---- additionalHitCounts 紧凑键值表 ----
        MutableBattleState hitState = newState(ctx);
        assertEquals(0, hitState.additionalHitCountSize());
        hitState.setAdditionalHitCount(0, 13, 5);
        hitState.incrementAdditionalHitCount(0, 13);
        hitState.incrementAdditionalHitCount(1, 13);
        assertEquals(6, hitState.additionalHitCount(0, 13));
        assertEquals(1, hitState.additionalHitCount(1, 13));
        assertEquals(2, hitState.additionalHitCountSize());

        BattleRuntimeState hitSnap = hitState.freeze();
        assertEquals(6, hitSnap.additionalHitCount(0, 13));
        assertEquals(2, hitSnap.additionalHitCountSize());
        assertEquals(2, hitSnap.additionalHitCountKeys().length);

        // 增删后恢复相同逻辑前缀：未使用的底层数组容量不影响相等性与哈希。
        MutableBattleState prefixBranch = hitSnap.toMutable();
        prefixBranch.setAdditionalHitCount(2, 14, 99);
        prefixBranch.setAdditionalHitCount(2, 14, 0);
        assertEquals(hitSnap, prefixBranch.freeze());
        assertEquals(hitSnap.hashCode(), prefixBranch.freeze().hashCode());
        assertEquals(hitSnap.stateHash(), prefixBranch.freeze().stateHash());

        prefixBranch.incrementAdditionalHitCount(0, 13);
        assertEquals(6, hitSnap.additionalHitCount(0, 13));
        assertEquals(7, prefixBranch.additionalHitCount(0, 13));
        prefixBranch.setAdditionalHitCount(0, 13, 0);
        assertEquals(0, prefixBranch.additionalHitCount(0, 13));
        assertEquals(1, prefixBranch.additionalHitCountSize());
        assertEquals(6, hitSnap.additionalHitCount(0, 13));
    }

    // ------------------------------------------------------------------ 8. 概率模式与 Random()

    /** 验证 BattleContext 各构造器的概率模式默认值与 Random() 在悲观/乐观模式下的 DSL 语义。 */
    @Test
    void probabilisticModeDefaultsAndRandomDsl() {
        BattleContext base = contextWith(null, null, ProbabilisticMode.PESSIMISTIC);
        assertEquals(ProbabilisticMode.PESSIMISTIC, base.probabilisticMode());

        BattleContext c7 = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(), base.activeRules(), base.statusCatalog(), 10);
        BattleContext c8 = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(), base.activeRules(), base.statusCatalog(), 10,
                Map.of());
        BattleContext c9 = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(), base.activeRules(), base.statusCatalog(), 10,
                Map.of(), SynchroConfig.NONE);
        BattleContext c10 = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(), base.activeRules(), base.statusCatalog(), 10,
                Map.of(), SynchroConfig.NONE, IncomingDamageMode.AVERAGE);
        BattleContext c11Null = new BattleContext(
                base.mode(), base.config(), base.party(), base.enemy(), base.activeRules(), base.statusCatalog(), 10,
                Map.of(), SynchroConfig.NONE, IncomingDamageMode.AVERAGE, null);
        assertEquals(ProbabilisticMode.PESSIMISTIC, c7.probabilisticMode());
        assertEquals(ProbabilisticMode.PESSIMISTIC, c8.probabilisticMode());
        assertEquals(ProbabilisticMode.PESSIMISTIC, c9.probabilisticMode());
        assertEquals(ProbabilisticMode.PESSIMISTIC, c10.probabilisticMode());
        assertEquals(ProbabilisticMode.PESSIMISTIC, c11Null.probabilisticMode());
        assertEquals(ProbabilisticMode.PESSIMISTIC,
                BattleContext.dummy(BattleMode.EX, 10, 100, 100).probabilisticMode());

        MutableBattleState st = newState(base);
        BattleDslState pessimisticDsl = DslStateAdapter.toDslState(base, st, 0);
        assertTrue(pessimisticDsl.randomValue() >= 0.0 && pessimisticDsl.randomValue() < 1.0);
        assertFalse(EVALUATOR.evaluate("Random() < 0.3", pessimisticDsl));
        assertFalse(EVALUATOR.evaluate("Random() < 0.9999999999999998", pessimisticDsl));
        assertTrue(EVALUATOR.evaluate("Random() < 1.0", pessimisticDsl));

        BattleContext optimisticCtx = contextWith(null, null, ProbabilisticMode.OPTIMISTIC);
        assertEquals(ProbabilisticMode.OPTIMISTIC, optimisticCtx.probabilisticMode());
        BattleDslState optimisticDsl = DslStateAdapter.toDslState(optimisticCtx, st.freeze(), 0);
        assertEquals(0.0, optimisticDsl.randomValue());
        assertTrue(EVALUATOR.evaluate("Random() < 0.3", optimisticDsl));
        assertTrue(EVALUATOR.evaluate("Random() <= 0.0", optimisticDsl));

        // 不破坏 BattleDslState.Builder.randomValue 的 [0.0, 1.0) 边界校验。
        assertThrows(IllegalArgumentException.class, () -> BattleDslState.builder()
                .subject(optimisticDsl.subject())
                .allUnits(optimisticDsl.allUnits())
                .randomValue(1.0)
                .build());
    }

    // ------------------------------------------------------------------ 9. ActionDslContext 与 DSL 接线细节

    /** 验证 ActionDslContext 不可变性及全部扩展字段在 Mutable 与 Runtime 路径下的 DSL 求值。 */
    @Test
    void dslStateAdapterWiresActionAndGimmickFieldsAndDynamicWeaknesses() {
        // ActionDslContext 对集合做不可变拷贝并兼容 null。
        Set<String> mutableSet = new HashSet<>(Set.of("Dark"));
        ActionDslContext copiedCtx = new ActionDslContext(false, 0, false, mutableSet, -1);
        mutableSet.add("Fire");
        assertEquals(Set.of("Dark"), copiedCtx.targetWeakNatureElements());
        assertEquals(0, copiedCtx.conquestBikeLevel());
        ActionDslContext nullSetCtx = new ActionDslContext(false, 0, false, null, -1, 0);
        assertEquals(Set.of(), nullSetCtx.targetWeakNatureElements());
        assertEquals(ActionDslContext.NONE, new ActionDslContext(false, 0, false, Set.of(), -1, 0));

        BattleContext base = contextWith(null, null, ProbabilisticMode.PESSIMISTIC);
        PartyMember template0 = base.party().get(0);
        PartyMember member0 = new PartyMember(
                0, "CReaper", template0.styleId(), BattleUnitView.ROLE_ATTACKER, "Fire", "slash",
                template0.stats(), List.of(), List.of(), template0.equipment(), 0, 0, "T31A", List.of("Fire"));
        PartyMember template1 = base.party().get(1);
        PartyMember member1 = new PartyMember(
                1, "CIce", template1.styleId(), BattleUnitView.ROLE_BLASTER, "Ice", "slash",
                template1.stats(), List.of(), List.of(), template1.equipment(), 0, 0, "T30G", List.of("Ice"));
        List<PartyMember> party = List.of(member0, member1);

        // 基础弱点为 Fire（Fire 耐性 -50 转化为正弱点加成；Ice 耐性 +20 不为弱点）。
        ElementShieldIr shield = new ElementShieldIr(0.5, 50_000L, List.of("Light", "Dark"));
        EnemySetup enemy = new EnemySetup(
                "WeakBoss", 100, 1.0, 0, 0, 1.0,
                EnemyResistancesIr.fromRaw(Map.of("Fire", -50, "Ice", 20), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 1_000, "main", false)),
                List.of(new EnemyBarIr("hp", 2_000, "main", false)),
                shield, 100.0, 300.0, 1, 100);
        BattleContext ctx = contextWith(enemy, party, ProbabilisticMode.PESSIMISTIC);
        MutableBattleState st = newState(ctx);
        assertEquals(2, st.enemyElementShieldRemaining(0), "初始属性护盾层数等于护盾属性个数");

        // 领域与场地正交：同时存在时分别写入 territory 与 zone，互不覆盖。
        int zoneId = statusId("SpecialStatus.RiceFieldZone");
        int territoryId = statusId("SpecialStatus.ReviveTerritory");
        st.setZoneElement("");
        st.addStatus(zoneId, 1.3, 5, 0, 0, false, EffectExitCond.ETERNAL);
        st.addStatus(territoryId, 1.0, 5, 0, 0, false, EffectExitCond.ETERNAL);

        // 敌方弱点植入（雷属性）+ 激活中的属性护盾（光、暗）+ 基础弱点（火）。
        int implantId = statusIdByType("ResistDownOverwrite");
        st.addStatus(implantId, 1.0, 3, 0, ENEMY, false, EffectExitCond.COUNT, StatusCatalog.ELEMENT_THUNDER);

        // 机制与 DSL 计数。
        st.setBreakHitCount(0, 3);
        st.setBreakHitCount(1, 5);
        st.setRemoveDebuffCount(0, 2);
        st.setRemoveDebuffCount(1, 4);
        st.setInfantilizedLevel(0, 3);
        st.setInfantilizedLevel(ENEMY, 4);
        int funnelTypeId = typeId("SpecialStatus.Funnel");
        st.setAdditionalHitCount(0, funnelTypeId, 7);

        ActionDslContext actionCtx = new ActionDslContext(true, 6, true, Set.of("Dark"), 0, 4);
        BattleDslState mutableDsl = DslStateAdapter.toDslState(ctx, st, 0, actionCtx);
        BattleDslState runtimeDsl = DslStateAdapter.toDslState(ctx, st.freeze(), 0, actionCtx);
        assertRichDslValues(mutableDsl, funnelTypeId);
        assertRichDslValues(runtimeDsl, funnelTypeId);

        // 未提供显式目标弱点属性集合时回退到目标敌人的动态弱点集合。
        ActionDslContext fallbackCtx = new ActionDslContext(true, 6, true, Set.of(), 0, 4);
        for (BattleDslState fallbackDsl : List.of(
                DslStateAdapter.toDslState(ctx, st, 0, fallbackCtx),
                DslStateAdapter.toDslState(ctx, st.freeze(), 0, fallbackCtx))) {
            assertTrue(EVALUATOR.evaluate("IsTargetWeakNatureElement(Fire)", fallbackDsl));
            assertTrue(EVALUATOR.evaluate("IsTargetWeakNatureElement(Thunder)", fallbackDsl));
            assertTrue(EVALUATOR.evaluate("IsTargetWeakNatureElement(Light)", fallbackDsl));
            assertTrue(EVALUATOR.evaluate("IsTargetWeakNatureElement(Dark)", fallbackDsl));
            assertFalse(EVALUATOR.evaluate("IsTargetWeakNatureElement(Ice)", fallbackDsl));
        }

        // 敌方主体的弱点集合动态合并与护盾失效剔除。
        assertDynamicEnemyWeaknesses(ctx, st, true);
        st.setEnemyElementShieldRemaining(0, 0);
        assertDynamicEnemyWeaknesses(ctx, st, false);

        // 敌方主体读取敌方 InfantilizedLevel，并汇总全队 BreakHitCount / RemoveDebuffCount。
        for (BattleDslState enemySubjectDsl : List.of(
                DslStateAdapter.toDslState(ctx, st, ENEMY, actionCtx),
                DslStateAdapter.toDslState(ctx, st.freeze(), ENEMY, actionCtx))) {
            assertEquals(4.0, EVALUATOR.evaluateNumber(
                    new ConditionExpr.FunctionCall("InfantilizedLevel", List.of()), enemySubjectDsl));
            assertEquals(8.0, EVALUATOR.evaluateNumber(
                    new ConditionExpr.FunctionCall("BreakHitCount", List.of()), enemySubjectDsl));
            assertEquals(6.0, EVALUATOR.evaluateNumber(
                    new ConditionExpr.FunctionCall("RemoveDebuffCount", List.of()), enemySubjectDsl));
            // 非玩家主体不携带行动期 attackNormal / consumeSp 字段，但 CountBC 统计全体单位时主体玩家各自身份正确。
            assertFalse(EVALUATOR.evaluate("IsAttackNormal()", enemySubjectDsl));
        }

        // 默认 3 参重载与 null ActionDslContext 回退为 ActionDslContext.NONE。
        for (BattleDslState defaultDsl : List.of(
                DslStateAdapter.toDslState(ctx, st, 0),
                DslStateAdapter.toDslState(ctx, st.freeze(), 0),
                DslStateAdapter.toDslState(ctx, st, 0, null),
                DslStateAdapter.toDslState(ctx, st.freeze(), 0, (ActionDslContext) null))) {
            assertFalse(EVALUATOR.evaluate("IsAttackNormal()", defaultDsl));
            assertFalse(EVALUATOR.evaluate("IsHitWeak()", defaultDsl));
            assertEquals(0.0, EVALUATOR.evaluateNumber(
                    new ConditionExpr.FunctionCall("ConsumeSp", List.of()), defaultDsl));
            assertEquals(0.0, EVALUATOR.evaluateNumber(
                    new ConditionExpr.FunctionCall("ConquestBikeLevel", List.of()), defaultDsl));
        }

        // 非主体成员不携带主体行动期标记。
        assertTrue(EVALUATOR.evaluate("IsTeam(T30G)",
                DslStateAdapter.toDslState(ctx, st, 1, actionCtx)));
        BattleDslState member0WhenSubjectIsOne = DslStateAdapter.toDslState(ctx, st, 1, actionCtx)
                .withSubject(DslStateAdapter.toDslState(ctx, st, 1, actionCtx).allUnits().get(0));
        assertFalse(EVALUATOR.evaluate("IsAttackNormal()", member0WhenSubjectIsOne));
        assertEquals(0.0, EVALUATOR.evaluateNumber(
                new ConditionExpr.FunctionCall("ConsumeSp", List.of()), member0WhenSubjectIsOne));
    }

    /** 对单个 DSL 视图断言非默认接线字段的真实取值。 */
    private static void assertRichDslValues(BattleDslState dsl, int funnelTypeId) {
        assertEquals("ReviveTerritory", dsl.territory());
        assertEquals("RiceFieldZone", dsl.zone());
        assertTrue(EVALUATOR.evaluate("IsTeam(T31A)", dsl));
        assertFalse(EVALUATOR.evaluate("IsTeam(T30G)", dsl));
        assertTrue(EVALUATOR.evaluate("IsTerritory(ReviveTerritory)", dsl));
        assertFalse(EVALUATOR.evaluate("IsTerritory(RiceFieldZone)", dsl));
        assertTrue(EVALUATOR.evaluate("IsZone(RiceFieldZone)", dsl));
        assertFalse(EVALUATOR.evaluate("IsZone(ReviveTerritory)", dsl));
        assertTrue(EVALUATOR.evaluate("IsAttackNormal()", dsl));
        assertTrue(EVALUATOR.evaluate("IsHitWeak()", dsl));
        assertEquals(6.0, EVALUATOR.evaluateNumber(new ConditionExpr.FunctionCall("ConsumeSp", List.of()), dsl));
        assertTrue(EVALUATOR.evaluate("IsTargetWeakNatureElement(Dark)", dsl));
        assertFalse(EVALUATOR.evaluate("IsTargetWeakNatureElement(Fire)", dsl));
        assertEquals(3.0, EVALUATOR.evaluateNumber(new ConditionExpr.FunctionCall("BreakHitCount", List.of()), dsl));
        assertEquals(2.0, EVALUATOR.evaluateNumber(new ConditionExpr.FunctionCall("RemoveDebuffCount", List.of()), dsl));
        assertEquals(7.0, EVALUATOR.evaluateNumber(
                new ConditionExpr.FunctionCall("AdditionalHitCount", List.of("Funnel")), dsl));
        assertEquals(7.0, EVALUATOR.evaluateNumber(
                new ConditionExpr.FunctionCall("AdditionalHitCount", List.of(String.valueOf(funnelTypeId))), dsl));
        assertEquals(4.0, EVALUATOR.evaluateNumber(
                new ConditionExpr.FunctionCall("ConquestBikeLevel", List.of()), dsl));
        assertEquals(3.0, EVALUATOR.evaluateNumber(
                new ConditionExpr.FunctionCall("InfantilizedLevel", List.of()), dsl));
        assertTrue(EVALUATOR.evaluate("IsCharacter(CReaper)", dsl));
        assertTrue(EVALUATOR.evaluate("IsNatureElement(Fire)", dsl));
        assertEquals(2.0, EVALUATOR.evaluateNumber(
                ConditionParser.parse("CountBC(IsPlayer())"), dsl));
        assertEquals(1.0, EVALUATOR.evaluateNumber(
                ConditionParser.parse("CountBC(IsAttackNormal())"), dsl));
    }

    /** 断言敌方 0 槽位主体的动态弱点属性集合（基础 Fire + 植入 Thunder，护盾生效时额外含 Light/Dark）。 */
    private static void assertDynamicEnemyWeaknesses(
            BattleContext ctx, MutableBattleState st, boolean shieldActive) {
        for (BattleDslState enemyDsl : List.of(
                DslStateAdapter.toDslState(ctx, st, ENEMY),
                DslStateAdapter.toDslState(ctx, st.freeze(), ENEMY))) {
            assertTrue(EVALUATOR.evaluate("IsWeakElement(Fire)", enemyDsl), "基础弱点 Fire 始终存在");
            assertTrue(EVALUATOR.evaluate("IsWeakElement(Thunder)", enemyDsl), "植入弱点 Thunder 存在");
            assertFalse(EVALUATOR.evaluate("IsWeakElement(Ice)", enemyDsl), "高耐性 Ice 不是弱点");
            assertEquals(shieldActive, EVALUATOR.evaluate("IsWeakElement(Light)", enemyDsl));
            assertEquals(shieldActive, EVALUATOR.evaluate("IsWeakElement(Dark)", enemyDsl));
            assertEquals(shieldActive, enemyDsl.subject().weakElements().contains("Light"));
        }
    }

    /** 验证小写弱点键与护盾元素在 Mutable 与 Runtime 快照上均归一化为 TitleCase 后可被 DSL 正确命中。 */
    @Test
    void weakElementNamesNormalizeLowercaseToTitleCase() {
        ElementShieldIr shield = new ElementShieldIr(0.5, 50_000L, List.of("ice"));
        EnemySetup enemy = new EnemySetup(
                "LowercaseWeakBoss", 100, 1.0, 0, 0, 1.0,
                new EnemyResistancesIr(
                        Map.of(),
                        Map.of("dark", 50.0, "fire", 50.0, "light", 50.0),
                        Map.of(),
                        Map.of(),
                        false,
                        List.of()),
                List.of(new EnemyBarIr("dp", 1_000, "main", false)),
                List.of(new EnemyBarIr("hp", 2_000, "main", false)),
                shield, 100.0, 300.0, 1, 100);
        BattleContext ctx = contextWith(enemy, null, ProbabilisticMode.PESSIMISTIC);
        MutableBattleState st = newState(ctx);

        for (BattleDslState enemyDsl : List.of(
                DslStateAdapter.toDslState(ctx, st, ENEMY),
                DslStateAdapter.toDslState(ctx, st.freeze(), ENEMY))) {
            assertEquals(Set.of("Dark", "Fire", "Light", "Ice"), enemyDsl.subject().weakElements());
            assertTrue(EVALUATOR.evaluate("IsWeakElement(Dark)", enemyDsl));
            assertTrue(EVALUATOR.evaluate("IsWeakElement(Fire)", enemyDsl));
            assertTrue(EVALUATOR.evaluate("IsWeakElement(Light)", enemyDsl));
            assertTrue(EVALUATOR.evaluate("IsWeakElement(Ice)", enemyDsl));
        }

        for (BattleDslState playerDsl : List.of(
                DslStateAdapter.toDslState(ctx, st, 0),
                DslStateAdapter.toDslState(ctx, st.freeze(), 0))) {
            assertTrue(EVALUATOR.evaluate("IsTargetWeakNatureElement(Dark)", playerDsl));
        }
    }

    // ------------------------------------------------------------------ 10. 56 内置函数覆盖门禁

    /** 从 BattleDslEvaluator 源码提取全部内置函数名并与注册表核对，确保源码 switch 与注册表一致。 */
    private static Set<String> evaluatorSwitchFunctionNames() throws IOException {
        List<Path> candidates = List.of(
                Path.of("../hbr-dsl/src/main/java/com/hbr/planner/dsl/BattleDslEvaluator.java"),
                Path.of("backend/hbr-dsl/src/main/java/com/hbr/planner/dsl/BattleDslEvaluator.java"));
        Path source = null;
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                source = candidate;
                break;
            }
        }
        assertNotNull(source, "未找到 BattleDslEvaluator.java 源码路径，当前目录: " + Path.of("").toAbsolutePath());
        String text = Files.readString(source);
        Matcher matcher = Pattern.compile("case\\s+\"([^\"]+)\"").matcher(text);
        Set<String> names = new TreeSet<>();
        while (matcher.find()) {
            names.add(matcher.group(1));
        }
        names.add("CountBC");
        return names;
    }

    /** 验证全部 59 个内置函数在 DslStateAdapter 输出上均可求值，且求值器 switch 与注册表完全对齐。 */
    @Test
    void all56BuiltInDslFunctionsEvaluateAndMatchEvaluatorSwitch() throws Exception {
        Set<String> switchNames = evaluatorSwitchFunctionNames();
        List<DslFunctionSpec> specs = DslFunctionRegistry.defaultRegistry().allFunctions();
        Set<String> registryNames = new TreeSet<>(DslFunctionRegistry.defaultRegistry().allFunctionNames());
        assertEquals(59, DslFunctionRegistry.EXPECTED_FUNCTION_COUNT);
        assertEquals(59, switchNames.size(), "BattleDslEvaluator 源码 switch 应包含 59 个内置函数");
        assertEquals(switchNames, registryNames, "注册表函数名集合必须与 BattleDslEvaluator switch 完全一致");
        assertEquals(59, specs.size());

        // 构造带丰富状态与 ActionDslContext 的战斗状态用于全函数求值。
        BattleContext base = contextWith(null, null, ProbabilisticMode.PESSIMISTIC);
        PartyMember template0 = base.party().get(0);
        PartyMember member0 = new PartyMember(
                0, "CReaper", template0.styleId(), BattleUnitView.ROLE_ATTACKER, "Fire", "slash",
                template0.stats(), List.of(), List.of(), template0.equipment(), 0, 0, "T31A", List.of("Fire"));
        List<PartyMember> party = List.of(member0, base.party().get(1));
        EnemySetup enemy = new EnemySetup(
                "BossAll", 100, 1.0, 0, 0, 1.0,
                EnemyResistancesIr.fromRaw(Map.of("Fire", -50), Map.of(), false, List.of()),
                List.of(new EnemyBarIr("dp", 1_000, "main", false)),
                List.of(new EnemyBarIr("hp", 2_000, "main", false)),
                null, 100.0, 300.0, 1, 100);
        BattleContext ctx = contextWith(enemy, party, ProbabilisticMode.PESSIMISTIC);
        MutableBattleState st = newState(ctx);
        st.setZoneElement("");
        st.addStatus(statusId("SpecialStatus.RiceFieldZone"), 1.2, 5, 0, 0, false, EffectExitCond.ETERNAL);
        st.addStatus(statusId("SpecialStatus.ReviveTerritory"), 1.0, 5, 0, 0, false, EffectExitCond.ETERNAL);
        st.addStatus(statusId("SpecialStatus.AttackUp"), 20.0, 3, 0, 0, false, EffectExitCond.COUNT,
                StatusCatalog.ELEMENT_FIRE);
        st.setBreakHitCount(0, 2);
        st.setRemoveDebuffCount(0, 1);
        st.setAdditionalHitCount(0, typeId("SpecialStatus.Funnel"), 3);
        st.setInfantilizedLevel(0, 2);

        ActionDslContext actionCtx = new ActionDslContext(true, 5, true, Set.of("Fire"), 0, 2);
        List<BattleDslState> states = List.of(
                DslStateAdapter.toDslState(ctx, st, 0, actionCtx),
                DslStateAdapter.toDslState(ctx, st.freeze(), 0, actionCtx));

        for (BattleDslState dsl : states) {
            for (DslFunctionSpec spec : specs) {
                if ("CountBC".equals(spec.name())) {
                    ConditionExpr predicate = new ConditionExpr.PredicateFunctionCall(
                            spec.name(), List.of(new ConditionExpr.FunctionCall("IsPlayer", List.of())));
                    double count = EVALUATOR.evaluateNumber(predicate, dsl);
                    assertEquals(2.0, count, "CountBC(IsPlayer()) 应统计 2 名我方成员");
                    assertEquals(count, EVALUATOR.evaluateNumber(ConditionParser.parse("CountBC(IsPlayer())"), dsl));
                    continue;
                }

                List<String> args = sampleArguments(spec);
                ConditionExpr.FunctionCall call = new ConditionExpr.FunctionCall(spec.name(), args);
                Object directResult;
                if (spec.returnType() == DslReturnType.BOOLEAN) {
                    boolean value = EVALUATOR.evaluate(call, dsl);
                    assertEquals(value, EVALUATOR.evaluateNumber(call, dsl) != 0.0);
                    directResult = value;
                } else {
                    double value = EVALUATOR.evaluateNumber(call, dsl);
                    assertTrue(Double.isFinite(value), spec.name() + " 应返回有限数值，实际为 " + value);
                    directResult = value;
                }

                // 字符串源码解析回环也必须得到相同结果。
                String source = spec.name() + "(" + String.join(", ", args) + ")";
                ConditionExpr parsed = ConditionParser.parse(source);
                if (spec.returnType() == DslReturnType.BOOLEAN) {
                    assertEquals(directResult, EVALUATOR.evaluate(parsed, dsl), "解析回环结果不一致: " + source);
                } else {
                    assertEquals(directResult, EVALUATOR.evaluateNumber(parsed, dsl), "解析回环结果不一致: " + source);
                }
            }
        }
    }

    /** 为每个 DSL 函数形参生成合法且有代表性的标量实参，确保求值走真实分支。 */
    private static List<String> sampleArguments(DslFunctionSpec spec) {
        List<String> args = new ArrayList<>();
        for (int index = 0; index < spec.paramTypes().size(); index++) {
            DslParamType paramType = spec.paramTypes().get(index);
            String arg = switch (paramType) {
                case INT -> "1";
                case IDENTIFIER -> switch (spec.name()) {
                    case "IsTeam" -> "T31A";
                    case "IsTerritory" -> "ReviveTerritory";
                    case "IsZone" -> "RiceFieldZone";
                    case "IsCharacter" -> "CReaper";
                    case "IsRole" -> BattleUnitView.ROLE_ATTACKER;
                    case "AdditionalHitCount" -> "Funnel";
                    default -> "Fire";
                };
                default -> "Fire";
            };
            if (paramType != DslParamType.PREDICATE) {
                assertTrue(paramType.matchesScalar(arg), "示例实参不符合形参类型: " + spec.name() + " -> " + arg);
            }
            args.add(arg);
        }
        return args;
    }
}
