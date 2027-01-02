package com.hbr.planner.simulator.status;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.BuffSkillInput;
import com.hbr.planner.core.damage.CritDamageConfig;
import com.hbr.planner.core.damage.DamageCalculator;
import com.hbr.planner.core.damage.DebuffSkillInput;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import com.hbr.planner.simulator.spi.AttackProfile;
import com.hbr.planner.simulator.spi.ModifierSnapshot;
import com.hbr.planner.simulator.spi.StatusApplication;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * {@link DefaultStatusEngine} 单元测试。
 *
 * <p>全部用例基于真实编译数据夹具或显式构造的合成目录，验证叠层、单独发动、领域唯一、
 * 四类生命周期、精准驱散、修正量聚合以及写时复制与确定性。</p>
 */
class DefaultStatusEngineTest {

    private static final int ENEMY = BattleRuntimeState.ENEMY_TARGET_INDEX;

    private static final String ATTACK_UP = "SpecialStatus.AttackUp";
    private static final String ATTACK_UP_ONLY_NORMAL = "SpecialStatus.AttackUpOnlyNormal";
    private static final String ATTACK_UP_INCLUDE_NORMAL = "SpecialStatus.AttackUpIncludeNormal";
    private static final String DEFENSE_DOWN = "SpecialStatus.DefenseDown";
    private static final String FRAGILE = "SpecialStatus.Fragile";
    private static final String RESIST_DOWN = "SpecialStatus.ResistDown";
    private static final String CRITICAL_DAMAGE_UP = "SpecialStatus.CriticalDamageUp";
    private static final String CRITICAL_RATE_UP = "SpecialStatus.CriticalRateUp";
    private static final String FUNNEL = "SpecialStatus.Funnel";
    private static final String MIND_EYE = "SpecialStatus.MindEye";
    private static final String BUFF_CHARGE = "SpecialStatus.BuffCharge";
    private static final String DAMAGE_RATE_UP = "SpecialStatus.DamageRateUp";
    private static final String DAMAGE_RATE_RESIST_DOWN = "SpecialStatus.DamageRateResistDown";
    private static final String OD_RISE = "SpecialStatus.OverDrivePointPerHitUp";
    private static final String POWER_UP_VALUE = "SpecialStatus.PowerUpValue";
    private static final String FIGHTING_SPIRIT = "SpecialStatus.FightingSpirit";
    private static final String VENOM = "SpecialStatus.Venom";
    private static final String ZONE = "SpecialStatus.Zone";
    private static final String RICE_FIELD_ZONE = "SpecialStatus.RiceFieldZone";
    private static final String SAND_STORM_ZONE = "SpecialStatus.SandStormZone";
    private static final String REVIVE_TERRITORY = "SpecialStatus.ReviveTerritory";
    private static final String TAKEN_DAMAGE_LIMIT = "SpecialStatus.TakenDamageLimit";

    private final DefaultStatusEngine engine = new DefaultStatusEngine();

    // ------------------------------------------------------------------ 夹具

    private static StatusCatalog catalog() {
        return CompiledDataFixtures.statusCatalog();
    }

    private static int id(String label) {
        return catalog().findByLabel(label).orElseThrow().id();
    }

    private static BattleContext contextWith(StatusCatalog statusCatalog) {
        BattleContext base = BattleContext.dummy(BattleMode.EX, 10, 1_000.0, 2_000.0);
        return new BattleContext(
                base.mode(),
                base.config(),
                base.party(),
                base.enemy(),
                base.activeRules(),
                statusCatalog,
                base.maxTurns());
    }

    private static BattleContext realContext() {
        return contextWith(catalog());
    }

    private static MutableBattleState newState(BattleContext ctx) {
        return new BattleSimulator().initialState(ctx).toMutable();
    }

    private static StatusApplication app(
            int statusId,
            double value,
            int remaining,
            int owner,
            int target,
            boolean passive,
            EffectExitCond exitCond) {
        return new StatusApplication(statusId, "", value, remaining, owner, target, passive, exitCond, "");
    }

    private static AttackProfile skillProfile() {
        return new AttackProfile(1, "slash", List.of("Fire"), 1, false, ENEMY);
    }

    private static AttackProfile normalProfile() {
        return new AttackProfile(0, "slash", List.of("Fire"), 1, true, ENEMY);
    }

    private static List<Double> poolValues(MutableBattleState st) {
        List<Double> values = new ArrayList<>();
        for (int index = 0; index < st.statusCount(); index++) {
            values.add(st.statusValue(index));
        }
        return values;
    }

    private static List<Double> buffValues(List<BuffSkillInput> rows) {
        return rows.stream().map(BuffSkillInput::maxPower).toList();
    }

    private static List<Double> debuffValues(List<DebuffSkillInput> rows) {
        return rows.stream().map(DebuffSkillInput::maxPower).toList();
    }

    private static int remainingOf(MutableBattleState st, int statusId) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusId(index) == statusId) {
                return st.statusRemaining(index);
            }
        }
        return -1;
    }

    private static double valueOf(MutableBattleState st, int statusId) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusId(index) == statusId) {
                return st.statusValue(index);
            }
        }
        return Double.NaN;
    }

    private static int countOf(MutableBattleState st, int statusId) {
        int count = 0;
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusId(index) == statusId) {
                count++;
            }
        }
        return count;
    }

    /** 按状态数值定位槽位剩余层数，用于区分同 ID 的多条记录；不存在时返回 -1。 */
    private static int remainingOfValue(MutableBattleState st, double value) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusValue(index) == value) {
                return st.statusRemaining(index);
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------ 叠层上限

    @Test
    void layerLimitKeepsTopTwoValuesAndIgnoresLowerFourth() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);

        engine.apply(ctx, st, app(attackUp, 30.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(attackUp, 80.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(attackUp, 50.0, 5, 0, 0, false, EffectExitCond.NONE));

        assertEquals(2, st.statusCount());
        assertEquals(List.of(80.0, 50.0), poolValues(st));
        assertEquals(
                List.of(80.0, 50.0),
                buffValues(engine.modifiersFor(ctx, st, 0, skillProfile()).buffs()));

        engine.apply(ctx, st, app(attackUp, 20.0, 5, 0, 0, false, EffectExitCond.NONE));

        assertEquals(2, st.statusCount());
        assertEquals(List.of(80.0, 50.0), poolValues(st));
        assertEquals(
                List.of(80.0, 50.0),
                buffValues(engine.modifiersFor(ctx, st, 0, skillProfile()).buffs()));
    }

    @Test
    void activeAndPassiveLayersAreCountedSeparately() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);

        engine.apply(ctx, st, app(attackUp, 80.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(attackUp, 50.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(attackUp, 40.0, 5, 0, 0, true, EffectExitCond.NONE));

        assertEquals(3, st.statusCount());
        ModifierSnapshot snapshot = engine.modifiersFor(ctx, st, 0, skillProfile());
        assertEquals(List.of(80.0, 50.0), buffValues(snapshot.buffs()));
        assertEquals(40.0, snapshot.passiveAtk());

        engine.apply(ctx, st, app(attackUp, 60.0, 5, 0, 0, false, EffectExitCond.NONE));

        assertEquals(3, st.statusCount());
        ModifierSnapshot after = engine.modifiersFor(ctx, st, 0, skillProfile());
        assertEquals(List.of(80.0, 60.0), buffValues(after.buffs()));
        assertEquals(40.0, after.passiveAtk());
    }

    @Test
    void nonPositiveRemainingIsRejectedUnlessEternal() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);

        engine.apply(ctx, st, app(attackUp, 10.0, 0, 0, 0, false, EffectExitCond.NONE));
        assertEquals(0, st.statusCount());

        engine.apply(ctx, st, app(attackUp, 10.0, 0, 0, 0, false, EffectExitCond.ETERNAL));
        assertEquals(1, st.statusCount());
    }

    // ------------------------------------------------------------------ 单独发动

    @Test
    void forcedOneKeepsSingleLayerAndRefreshesDuration() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int buffCharge = id(BUFF_CHARGE);

        engine.apply(ctx, st, app(buffCharge, 10.0, 2, 0, 0, false, EffectExitCond.COUNT));
        assertEquals(1, st.statusCount());
        assertEquals(2, st.statusRemaining(0));

        // 同值重复施加只刷新持续时间。
        engine.apply(ctx, st, app(buffCharge, 10.0, 5, 0, 0, false, EffectExitCond.COUNT));
        assertEquals(1, st.statusCount());
        assertEquals(10.0, st.statusValue(0));
        assertEquals(5, st.statusRemaining(0));

        // 更高值覆盖旧值与持续时间。
        engine.apply(ctx, st, app(buffCharge, 20.0, 3, 0, 0, false, EffectExitCond.COUNT));
        assertEquals(1, st.statusCount());
        assertEquals(20.0, st.statusValue(0));
        assertEquals(3, st.statusRemaining(0));

        // 更低值不降级。
        engine.apply(ctx, st, app(buffCharge, 5.0, 9, 0, 0, false, EffectExitCond.COUNT));
        assertEquals(1, st.statusCount());
        assertEquals(20.0, st.statusValue(0));
        assertEquals(3, st.statusRemaining(0));
    }

    @Test
    void forcedOneCoversFightingSpiritAndVenom() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int fightingSpirit = id(FIGHTING_SPIRIT);
        int venom = id(VENOM);

        engine.apply(ctx, st, app(fightingSpirit, 30.0, 4, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(fightingSpirit, 45.0, 4, 0, 0, false, EffectExitCond.NONE));
        assertEquals(1, countOf(st, fightingSpirit));
        assertEquals(45.0, valueOf(st, fightingSpirit));

        engine.apply(ctx, st, app(venom, 12.0, 4, 0, ENEMY, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(venom, 8.0, 4, 0, ENEMY, false, EffectExitCond.NONE));
        assertEquals(1, countOf(st, venom));
        assertEquals(12.0, valueOf(st, venom));
    }

    @Test
    void forcedOneMarkInLabelCollapsesOrdinaryStatus() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);

        engine.apply(ctx, st, new StatusApplication(
                attackUp, ATTACK_UP + "[单独发动]", 30.0, 5, 0, 0, false, EffectExitCond.NONE, ""));
        engine.apply(ctx, st, new StatusApplication(
                attackUp, ATTACK_UP + "[单独发动]", 50.0, 5, 0, 0, false, EffectExitCond.NONE, ""));
        engine.apply(ctx, st, new StatusApplication(
                attackUp, ATTACK_UP + "[单独发动]", 40.0, 5, 0, 0, false, EffectExitCond.NONE, ""));

        assertEquals(1, st.statusCount());
        assertEquals(50.0, st.statusValue(0));
    }

    @Test
    void forcedOneSameValueKeepsEternalWhenEitherSideIsEternal() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int buffCharge = id(BUFF_CHARGE);

        engine.apply(ctx, st, app(buffCharge, 10.0, 3, 0, 0, false, EffectExitCond.ETERNAL));
        engine.apply(ctx, st, app(buffCharge, 10.0, 6, 0, 0, false, EffectExitCond.COUNT));

        assertEquals(1, st.statusCount());
        assertEquals(EffectExitCond.ETERNAL.ordinal(), st.statusExitCond(0));
        assertEquals(6, st.statusRemaining(0));
    }

    // ------------------------------------------------------------------ 领域唯一

    @Test
    void zoneSlotIsGloballyUniqueAndReplacedByLatest() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);

        engine.apply(ctx, st, app(id(ZONE), 1.0, 3, 0, 0, false, EffectExitCond.ETERNAL));
        assertEquals(1, st.statusCount());
        assertEquals("Zone", engine.modifiersFor(ctx, st, 0, skillProfile()).zone());

        engine.apply(ctx, st, app(id(RICE_FIELD_ZONE), 1.0, 3, 1, 1, false, EffectExitCond.ETERNAL));
        assertEquals(1, st.statusCount());
        assertEquals("RiceFieldZone", engine.modifiersFor(ctx, st, 0, skillProfile()).zone());

        engine.apply(ctx, st, app(id(SAND_STORM_ZONE), 1.0, 3, 2, 2, false, EffectExitCond.ETERNAL));
        assertEquals(1, st.statusCount());
        assertEquals("SandStormZone", engine.modifiersFor(ctx, st, 0, skillProfile()).zone());

        engine.apply(ctx, st, app(id(REVIVE_TERRITORY), 1.0, 3, 3, 3, false, EffectExitCond.ETERNAL));
        assertEquals(1, st.statusCount());
        assertEquals(id(REVIVE_TERRITORY), st.statusId(0));
        assertEquals("ReviveTerritory", engine.modifiersFor(ctx, st, 0, skillProfile()).zone());

        // 常规驱散不会误删领域槽。
        assertEquals(0, engine.dispel(ctx, st, 3, true, true, -1));
        assertEquals(1, st.statusCount());
    }

    @Test
    void zoneSlotCoexistsWithOrdinaryStatuses() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);

        engine.apply(ctx, st, app(id(ATTACK_UP), 80.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(ZONE), 1.0, 3, 0, 0, false, EffectExitCond.ETERNAL));

        assertEquals(2, st.statusCount());
        ModifierSnapshot snapshot = engine.modifiersFor(ctx, st, 0, skillProfile());
        assertEquals("Zone", snapshot.zone());
        assertEquals(List.of(80.0), buffValues(snapshot.buffs()));
    }

    @Test
    void unoverwritableZoneIsNotReplaced() {
        SpecialStatusIr immutableZone = new SpecialStatusIr(
                900_001, 900_001, "SpecialStatus.UnoverwritableZone", "UnoverwritableZone",
                "None", "", "", false, false, false, false, false, true);
        SpecialStatusIr plainZone = new SpecialStatusIr(
                900_002, 900_002, "SpecialStatus.PlainZone", "PlainZone",
                "None", "", "", false, false, false, false, false, true);
        BattleContext ctx = contextWith(StatusCatalog.from(List.of(immutableZone, plainZone)));
        MutableBattleState st = newState(ctx);

        engine.apply(ctx, st, app(900_001, 1.0, 3, 0, 0, false, EffectExitCond.ETERNAL));
        engine.apply(ctx, st, app(900_002, 1.0, 3, 1, 1, false, EffectExitCond.ETERNAL));

        assertEquals(1, st.statusCount());
        assertEquals(900_001, st.statusId(0));
        assertEquals("UnoverwritableZone", engine.modifiersFor(ctx, st, 0, skillProfile()).zone());
    }

    // ------------------------------------------------------------------ 生命周期

    @Test
    void countLifecycleSkipsNormalAttackAndOtherMembers() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);
        int defenseDown = id(DEFENSE_DOWN);
        int mindEye = id(MIND_EYE);

        engine.apply(ctx, st, app(attackUp, 10.0, 2, 0, 0, false, EffectExitCond.COUNT));
        engine.apply(ctx, st, app(defenseDown, 10.0, 1, 0, ENEMY, false, EffectExitCond.COUNT));
        engine.apply(ctx, st, app(mindEye, 10.0, 2, 1, 1, false, EffectExitCond.COUNT));

        // 普攻不消耗按次退出的状态。
        engine.onAttackSkillUsed(ctx, st, 0, normalProfile());
        assertEquals(3, st.statusCount());
        assertEquals(2, remainingOf(st, attackUp));
        assertEquals(1, remainingOf(st, defenseDown));

        // 技能攻击消耗攻击者自身与目标敌方，不影响未出手队友。
        engine.onAttackSkillUsed(ctx, st, 0, skillProfile());
        assertEquals(2, st.statusCount());
        assertEquals(1, remainingOf(st, attackUp));
        assertEquals(-1, remainingOf(st, defenseDown));
        assertEquals(2, remainingOf(st, mindEye));

        // 归零后移除。
        engine.onAttackSkillUsed(ctx, st, 0, skillProfile());
        assertEquals(1, st.statusCount());
        assertEquals(-1, remainingOf(st, attackUp));
        assertEquals(2, remainingOf(st, mindEye));
    }

    @Test
    void playerTurnEndDecaysEverythingOnNormalAndOdButOnlyMaskedActorsOnExtra() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);
        int mindEye = id(MIND_EYE);
        int defenseDown = id(DEFENSE_DOWN);
        int zone = id(ZONE);

        engine.apply(ctx, st, app(attackUp, 10.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(mindEye, 10.0, 2, 1, 1, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(defenseDown, 10.0, 2, 0, ENEMY, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(zone, 1.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END));

        engine.onPlayerTurnEnd(ctx, st, TurnKind.NORMAL, 0);
        assertEquals(4, st.statusCount());
        assertEquals(1, remainingOf(st, attackUp));
        assertEquals(1, remainingOf(st, mindEye));
        assertEquals(1, remainingOf(st, defenseDown));
        assertEquals(1, remainingOf(st, zone));

        // 追加回合只衰减掩码命中的队员，敌方、队友与全局领域槽保持不变。
        engine.onPlayerTurnEnd(ctx, st, TurnKind.EXTRA, 0b1);
        assertEquals(3, st.statusCount());
        assertEquals(-1, remainingOf(st, attackUp));
        assertEquals(1, remainingOf(st, mindEye));
        assertEquals(1, remainingOf(st, defenseDown));
        assertEquals(1, remainingOf(st, zone));

        engine.onPlayerTurnEnd(ctx, st, TurnKind.OD, 0);
        assertEquals(0, st.statusCount());
    }

    @Test
    void enemyTurnEndOnlyDecaysInEnemyHook() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int defenseDown = id(DEFENSE_DOWN);

        engine.apply(ctx, st, app(defenseDown, 10.0, 2, 0, ENEMY, false, EffectExitCond.ENEMY_TURN_END));

        engine.onPlayerTurnEnd(ctx, st, TurnKind.NORMAL, 0);
        engine.onPlayerTurnEnd(ctx, st, TurnKind.EXTRA, 0b1);
        engine.onAttackSkillUsed(ctx, st, 0, skillProfile());
        assertEquals(2, remainingOf(st, defenseDown));

        engine.onEnemyTurnEnd(ctx, st);
        assertEquals(1, remainingOf(st, defenseDown));

        engine.onEnemyTurnEnd(ctx, st);
        assertEquals(0, st.statusCount());
    }

    @Test
    void eternalNeverDecaysAndOnlyDispelRemovesIt() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);

        engine.apply(ctx, st, app(attackUp, 10.0, 0, 0, 0, false, EffectExitCond.ETERNAL));
        assertEquals(1, st.statusCount());

        engine.onAttackSkillUsed(ctx, st, 0, skillProfile());
        engine.onPlayerTurnEnd(ctx, st, TurnKind.NORMAL, 0);
        engine.onPlayerTurnEnd(ctx, st, TurnKind.OD, 0);
        engine.onPlayerTurnEnd(ctx, st, TurnKind.EXTRA, 0b1);
        engine.onEnemyTurnEnd(ctx, st);

        assertEquals(1, st.statusCount());
        assertEquals(0, st.statusRemaining(0));
        assertEquals(EffectExitCond.ETERNAL.ordinal(), st.statusExitCond(0));

        assertEquals(1, engine.dispel(ctx, st, 0, true, false, -1));
        assertEquals(0, st.statusCount());
    }

    @Test
    void otherExitConditionsAreUntouchedByLifecycleHooks() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);

        engine.apply(ctx, st, app(id(ATTACK_UP), 10.0, 2, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(CRITICAL_RATE_UP), 10.0, 2, 0, 0, false, EffectExitCond.OVER_DRIVE_END));
        engine.apply(ctx, st, app(id(MIND_EYE), 10.0, 2, 0, 0, false, EffectExitCond.ENEMY_TURN_START));
        engine.apply(ctx, st, app(id(FUNNEL), 10.0, 2, 0, 0, false, EffectExitCond.ONE_SHOT));

        engine.onAttackSkillUsed(ctx, st, 0, skillProfile());
        engine.onPlayerTurnEnd(ctx, st, TurnKind.NORMAL, 0);
        engine.onPlayerTurnEnd(ctx, st, TurnKind.EXTRA, 0b1);
        engine.onEnemyTurnEnd(ctx, st);

        // ONE_SHOT 在首次技能攻击时立即移除；其余三类退出条件不受上述生命周期钩子影响。
        assertEquals(3, st.statusCount());
        for (int index = 0; index < st.statusCount(); index++) {
            assertEquals(2, st.statusRemaining(index));
        }

        engine.onOverDriveEnd(ctx, st);
        assertEquals(2, st.statusCount());
        for (int index = 0; index < st.statusCount(); index++) {
            assertEquals(2, st.statusRemaining(index));
        }
    }

    // ------------------------------------------------------------------ 驱散

    @Test
    void dispelRespectsTargetCategoryLimitPassiveAndUnknownIds() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);
        int defenseDown = id(DEFENSE_DOWN);

        engine.apply(ctx, st, app(attackUp, 10.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(attackUp, 10.0, 5, 0, 0, true, EffectExitCond.NONE));
        engine.apply(ctx, st, app(attackUp, 10.0, 5, 0, 1, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(defenseDown, 10.0, 5, 0, ENEMY, false, EffectExitCond.NONE));
        st.addStatus(999_999, 10.0, 5, 0, 0, false, EffectExitCond.NONE);

        assertEquals(5, st.statusCount());

        // 被动与未知状态 ID 均不被驱散。
        assertEquals(1, engine.dispel(ctx, st, 0, true, false, -1));
        assertEquals(4, st.statusCount());
        assertEquals(1, countOf(st, 999_999));

        // 目标隔离：队员 1 与敌方各自独立。
        assertEquals(1, engine.dispel(ctx, st, 1, true, false, -1));
        assertEquals(3, st.statusCount());

        // 分类隔离：敌方只有减防，按增益驱散不命中，按减益驱散才命中。
        assertEquals(0, engine.dispel(ctx, st, ENEMY, true, false, -1));
        assertEquals(3, st.statusCount());
        assertEquals(1, engine.dispel(ctx, st, ENEMY, false, true, -1));
        assertEquals(2, st.statusCount());
    }

    @Test
    void dispelHonoursMaxCountAndEmptySelectors() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);

        engine.apply(ctx, st, app(id(ATTACK_UP), 10.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(CRITICAL_RATE_UP), 10.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(MIND_EYE), 10.0, 5, 0, 0, false, EffectExitCond.NONE));

        assertEquals(0, engine.dispel(ctx, st, 0, true, true, 0));
        assertEquals(0, engine.dispel(ctx, st, 0, false, false, -1));
        assertEquals(3, st.statusCount());

        assertEquals(2, engine.dispel(ctx, st, 0, true, true, 2));
        assertEquals(1, st.statusCount());

        assertEquals(1, engine.dispel(ctx, st, 0, true, true, -1));
        assertEquals(0, st.statusCount());
    }

    // ------------------------------------------------------------------ 修正量聚合

    @Test
    void modifiersAggregateEveryMappedFieldAndFeedDamageCalculator() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);

        engine.apply(ctx, st, app(id(ATTACK_UP), 80.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(ATTACK_UP), 40.0, 5, 0, 0, true, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(CRITICAL_DAMAGE_UP), 20.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(CRITICAL_DAMAGE_UP), 10.0, 5, 0, 0, true, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(CRITICAL_RATE_UP), 60.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(CRITICAL_RATE_UP), 40.0, 5, 0, 0, true, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(FUNNEL), 2.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(FUNNEL), 1.0, 5, 0, 0, true, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(MIND_EYE), 1.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(BUFF_CHARGE), 1.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(DAMAGE_RATE_UP), 30.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(OD_RISE), 15.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(POWER_UP_VALUE), 12.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(ZONE), 1.0, 5, 0, 0, false, EffectExitCond.ETERNAL));

        engine.apply(ctx, st, app(id(DEFENSE_DOWN), 25.0, 5, 0, ENEMY, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(DEFENSE_DOWN), 15.0, 5, 0, ENEMY, true, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(FRAGILE), 35.0, 5, 0, ENEMY, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(RESIST_DOWN), 45.0, 5, 0, ENEMY, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(DAMAGE_RATE_RESIST_DOWN), 10.0, 5, 0, ENEMY, false, EffectExitCond.NONE));

        ModifierSnapshot snapshot = engine.modifiersFor(ctx, st, 0, skillProfile());

        assertEquals(List.of(80.0), buffValues(snapshot.buffs()));
        assertEquals(40.0, snapshot.passiveAtk());
        assertEquals(List.of(25.0), debuffValues(snapshot.debuffs()));
        assertEquals(15.0, snapshot.passiveDef());
        assertEquals(List.of(35.0), debuffValues(snapshot.fragiles()));
        assertEquals(List.of(45.0), debuffValues(snapshot.weaknesses()));
        assertEquals(CritDamageConfig.standard(30.0), snapshot.critDamage());
        assertEquals(120.0, snapshot.critRateBonus());
        assertTrue(snapshot.forceCrit());
        assertEquals(0, snapshot.superChain());
        assertEquals(2, snapshot.bigChain());
        assertEquals(0, snapshot.midChain());
        assertEquals(1, snapshot.smallChain());
        assertTrue(snapshot.mindEye());
        assertTrue(snapshot.charged());
        assertEquals(40.0, snapshot.breakRateBonus());
        assertEquals(1.0, snapshot.tokenMultiplier());
        assertEquals(1.0, snapshot.specialMultiplier());
        assertEquals(12.0, snapshot.whiteBonus());
        assertEquals(15.0, snapshot.odRiseBonus());
        assertEquals("Zone", snapshot.zone());

        // 与 hbr-core 伤害内核联动：finalPower 恒等于入池数值。
        assertEquals(80.0, DamageCalculator.calcBuffTotal(snapshot.buffs()));
        assertEquals(25.0, DamageCalculator.calcDebuffTotal(snapshot.debuffs(), 100.0));
        assertEquals(35.0, DamageCalculator.calcDebuffTotal(snapshot.fragiles(), 100.0));
        assertEquals(45.0, DamageCalculator.calcWeaknessTotal(snapshot.weaknesses(), 100.0));
    }

    @Test
    void normalAttackOnlyStatusesFollowIncludeAndOnlyNormalRules() {
        BattleContext ctx = realContext();

        MutableBattleState onlyNormal = newState(ctx);
        engine.apply(ctx, onlyNormal, app(id(ATTACK_UP_ONLY_NORMAL), 50.0, 5, 0, 0, false, EffectExitCond.NONE));
        assertEquals(
                List.of(),
                buffValues(engine.modifiersFor(ctx, onlyNormal, 0, skillProfile()).buffs()));
        assertEquals(
                List.of(50.0),
                buffValues(engine.modifiersFor(ctx, onlyNormal, 0, normalProfile()).buffs()));

        MutableBattleState includeNormal = newState(ctx);
        engine.apply(ctx, includeNormal, app(id(ATTACK_UP_INCLUDE_NORMAL), 30.0, 5, 0, 0, false, EffectExitCond.NONE));
        assertEquals(
                List.of(30.0),
                buffValues(engine.modifiersFor(ctx, includeNormal, 0, skillProfile()).buffs()));
        assertEquals(
                List.of(30.0),
                buffValues(engine.modifiersFor(ctx, includeNormal, 0, normalProfile()).buffs()));
    }

    @Test
    void modifiersIgnoreOtherMembersAndUnknownStatuses() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);

        engine.apply(ctx, st, app(id(ATTACK_UP), 80.0, 5, 1, 1, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(id(DEFENSE_DOWN), 25.0, 5, 1, 1, false, EffectExitCond.NONE));
        st.addStatus(999_999, 10.0, 5, 0, 0, false, EffectExitCond.NONE);

        ModifierSnapshot snapshot = engine.modifiersFor(ctx, st, 0, skillProfile());

        assertEquals(List.of(), buffValues(snapshot.buffs()));
        assertEquals(List.of(), debuffValues(snapshot.debuffs()));
        assertEquals(0.0, snapshot.passiveAtk());
        assertEquals(0.0, snapshot.passiveDef());
        assertEquals(CritDamageConfig.DEFAULT, snapshot.critDamage());
        assertFalse(snapshot.forceCrit());
    }

    @Test
    void modifiersDefensivelyApplyTopTwoWhenPoolIsWrittenDirectly() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);

        // 绕过 apply 直接写池，modifiersFor 仍需按分组做 top-2 筛选。
        st.addStatus(attackUp, 30.0, 5, 0, 0, false, EffectExitCond.NONE);
        st.addStatus(attackUp, 80.0, 5, 0, 0, false, EffectExitCond.NONE);
        st.addStatus(attackUp, 50.0, 5, 0, 0, false, EffectExitCond.NONE);

        assertEquals(3, st.statusCount());
        assertEquals(
                List.of(80.0, 50.0),
                buffValues(engine.modifiersFor(ctx, st, 0, skillProfile()).buffs()));
    }

    @Test
    void modifiersRejectNullContextAndState() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);

        assertThrows(NullPointerException.class, () -> engine.modifiersFor(null, st, 0, skillProfile()));
        assertThrows(NullPointerException.class, () -> engine.modifiersFor(ctx, null, 0, skillProfile()));
        assertThrows(NullPointerException.class, () -> engine.apply(null, st, app(1, 1.0, 1, 0, 0, false, EffectExitCond.NONE)));
        assertThrows(NullPointerException.class, () -> engine.apply(ctx, null, app(1, 1.0, 1, 0, 0, false, EffectExitCond.NONE)));
        assertThrows(NullPointerException.class, () -> engine.apply(ctx, st, null));
        assertThrows(NullPointerException.class, () -> engine.onAttackSkillUsed(ctx, st, 0, null));
        assertThrows(NullPointerException.class, () -> engine.onPlayerTurnEnd(ctx, st, null, 0));
        assertThrows(NullPointerException.class, () -> engine.onEnemyTurnEnd(null, st));
    }

    // ------------------------------------------------------------------ 真实编译数据

    @Test
    void realCatalogExposesExpectedStatuses() {
        StatusCatalog statusCatalog = catalog();

        assertEquals(226, statusCatalog.size());
        assertEquals("AttackUp", statusCatalog.findByLabel(ATTACK_UP).orElseThrow().type());
        assertEquals("DefenseDown", statusCatalog.findByLabel(DEFENSE_DOWN).orElseThrow().type());
        assertEquals("Fragile", statusCatalog.findByLabel(FRAGILE).orElseThrow().type());
        assertEquals("CriticalDamageUp", statusCatalog.findByLabel(CRITICAL_DAMAGE_UP).orElseThrow().type());
        assertEquals("CriticalRateUp", statusCatalog.findByLabel(CRITICAL_RATE_UP).orElseThrow().type());
        assertEquals("MindEye", statusCatalog.findByLabel(MIND_EYE).orElseThrow().type());
        assertEquals("Funnel", statusCatalog.findByLabel(FUNNEL).orElseThrow().type());
        assertTrue(statusCatalog.findByLabel(BUFF_CHARGE).orElseThrow().forcedOne());
        assertTrue(statusCatalog.findByLabel(ZONE).orElseThrow().forcedOne());
        assertTrue(statusCatalog.findByLabel(RICE_FIELD_ZONE).orElseThrow().forcedOne());

        // 领域判定：分类为空且类型为 Zone / *Zone / *Territory 的条目恰好 5 条。
        long zoneCount = statusCatalog.all().stream()
                .filter(ir -> ir.category().isEmpty()
                        && (ir.type().equals("Zone") || ir.type().endsWith("Zone") || ir.type().endsWith("Territory")))
                .count();
        assertEquals(5, zoneCount);

        // ZoneUp / ZoneUpEternal / AdditionalHitOnZone 属于增益，不能被误判为领域。
        assertEquals("Buff", statusCatalog.findByType("ZoneUp").getFirst().category());
        assertEquals("Buff", statusCatalog.findByType("ZoneUpEternal").getFirst().category());
        assertEquals("Buff", statusCatalog.findByType("AdditionalHitOnZone").getFirst().category());
    }

    @Test
    void realCatalogResolvesNonStandardTypeLabelsToCanonicalIds() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);

        engine.apply(ctx, st, new StatusApplication(0, "Virus", 10.0, 5, 0, ENEMY, false, EffectExitCond.NONE, ""));
        engine.apply(ctx, st, new StatusApplication(0, "DefenseDown", 20.0, 5, 0, ENEMY, false, EffectExitCond.NONE, ""));
        engine.apply(ctx, st, new StatusApplication(0, "Venom", 30.0, 5, 0, ENEMY, false, EffectExitCond.NONE, ""));
        engine.apply(ctx, st, new StatusApplication(0, "Restraint", 40.0, 5, 0, ENEMY, false, EffectExitCond.NONE, ""));

        assertEquals(4, st.statusCount());
        assertEquals(id("SpecialStatus.Virus"), st.statusId(0));
        assertEquals(id(DEFENSE_DOWN), st.statusId(1));
        assertEquals(id(VENOM), st.statusId(2));
        assertEquals(id("SpecialStatus.Restraint"), st.statusId(3));
    }

    @Test
    void resolutionStripsSpecialStatusPrefixBeforeTypeLookup() {
        SpecialStatusIr custom = new SpecialStatusIr(
                900_010, 900_010, "CustomLabel", "CustomType", "Buff", "Buff", "CustomLimit",
                true, false, false, false, false, false);
        BattleContext ctx = contextWith(StatusCatalog.from(List.of(custom)));
        MutableBattleState st = newState(ctx);

        engine.apply(ctx, st, new StatusApplication(
                0, "SpecialStatus.CustomType", 12.0, 3, 0, 0, false, EffectExitCond.NONE, ""));

        assertEquals(1, st.statusCount());
        assertEquals(900_010, st.statusId(0));
        assertEquals(12.0, st.statusValue(0));
    }

    // ------------------------------------------------------------------ 写时复制与确定性

    @Test
    void frozenSnapshotIsIsolatedFromLaterEngineMutations() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);
        int defenseDown = id(DEFENSE_DOWN);

        engine.apply(ctx, st, app(attackUp, 80.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(defenseDown, 25.0, 5, 0, ENEMY, false, EffectExitCond.NONE));

        BattleRuntimeState frozen = st.freeze();
        long frozenHash = frozen.stateHash();
        int frozenCount = frozen.statusCount();

        engine.apply(ctx, st, app(attackUp, 50.0, 5, 0, 0, false, EffectExitCond.NONE));
        engine.onPlayerTurnEnd(ctx, st, TurnKind.NORMAL, 0);
        engine.dispel(ctx, st, ENEMY, false, true, -1);

        assertEquals(frozenCount, frozen.statusCount());
        assertEquals(frozenHash, frozen.stateHash());
        assertEquals(2, frozen.statusIds().length);
        assertEquals(80.0, frozen.statusValues()[0]);
        assertEquals(25.0, frozen.statusValues()[1]);
        assertNotNull(frozen.statusIds());
    }

    @Test
    void repeatedIdenticalFlowsProduceIdenticalStateHash() {
        BattleContext ctx = realContext();

        long first = runDeterministicFlow(ctx, new DefaultStatusEngine());
        long second = runDeterministicFlow(ctx, new DefaultStatusEngine());

        assertEquals(first, second);
    }

    @Test
    void replayingFlowFromFrozenSnapshotReproducesStateHash() {
        BattleContext ctx = realContext();
        long expected = runDeterministicFlow(ctx, new DefaultStatusEngine());

        // 从冻结快照还原出的可变副本执行同一流程，状态哈希保持一致。
        MutableBattleState replay = new BattleSimulator().initialState(ctx).toMutable().freeze().toMutable();
        applyDeterministicFlow(ctx, replay, new DefaultStatusEngine());

        assertEquals(expected, replay.freeze().stateHash());
    }

    @Test
    void continuingFromFrozenMidFlowSnapshotReproducesStateHash() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int attackUp = id(ATTACK_UP);
        int defenseDown = id(DEFENSE_DOWN);

        engine.apply(ctx, st, app(attackUp, 30.0, 3, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(attackUp, 80.0, 3, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(attackUp, 50.0, 3, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(defenseDown, 25.0, 2, 0, ENEMY, false, EffectExitCond.COUNT));

        BattleRuntimeState midFlow = st.freeze();
        MutableBattleState branch = midFlow.toMutable();

        DefaultStatusEngine branchEngine = new DefaultStatusEngine();
        branchEngine.onAttackSkillUsed(ctx, branch, 0, skillProfile());
        branchEngine.onPlayerTurnEnd(ctx, branch, TurnKind.NORMAL, 0);
        branchEngine.onEnemyTurnEnd(ctx, branch);
        branchEngine.dispel(ctx, branch, ENEMY, false, true, 1);

        DefaultStatusEngine directEngine = new DefaultStatusEngine();
        directEngine.onAttackSkillUsed(ctx, st, 0, skillProfile());
        directEngine.onPlayerTurnEnd(ctx, st, TurnKind.NORMAL, 0);
        directEngine.onEnemyTurnEnd(ctx, st);
        directEngine.dispel(ctx, st, ENEMY, false, true, 1);

        assertEquals(st.freeze().stateHash(), branch.freeze().stateHash());
        assertEquals(midFlow.stateHash(), midFlow.copy().stateHash());
    }

    @Test
    void passiveCriticalDamageUpKeepsAllLayersAndAggregatesAllModifiers() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int criticalDamageUp = id(CRITICAL_DAMAGE_UP);
        for (int value = 10; value <= 30; value += 10) {
            engine.apply(ctx, st, app(
                    criticalDamageUp, value, 3, 0, 0, true, EffectExitCond.PLAYER_TURN_END));
        }

        assertEquals(3, st.statusCount());
        ModifierSnapshot modifiers = engine.modifiersFor(ctx, st, 0, skillProfile());
        assertEquals(60.0, modifiers.critDamage().extraCritDmg(), 1e-9);
    }

    // ------------------------------------------------------------------ 神威连击（单独发动）

    @Test
    void divineMightSkillAttackAddsBigChainEvenWhenPoolIsEmpty() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        st.setDivineMightMode(0, true);

        assertEquals(0, st.statusCount());

        // 技能攻击：状态池为空也不能退化为空快照，神威自带大连击 3 回。
        ModifierSnapshot skill = engine.modifiersFor(ctx, st, 0, skillProfile());
        assertEquals(0, skill.superChain());
        assertEquals(3, skill.bigChain());
        assertEquals(0, skill.midChain());
        assertEquals(0, skill.smallChain());
        assertEquals(0.0, skill.takenDamageLimit());

        // 普通攻击不触发神威连击。
        assertEquals(0, engine.modifiersFor(ctx, st, 0, normalProfile()).bigChain());

        // 未开启神威时仍返回空快照语义。
        MutableBattleState plain = newState(ctx);
        assertEquals(0, engine.modifiersFor(ctx, plain, 0, skillProfile()).bigChain());
    }

    @Test
    void divineMightReplacesLowerActiveFunnelInsteadOfStacking() {
        BattleContext ctx = realContext();
        int funnel = id(FUNNEL);

        // 2 @ 0.25，总强度 0.50 < 0.75：原主动档位清零后替换为大连击 3 回。
        MutableBattleState big = newState(ctx);
        big.setDivineMightMode(0, true);
        engine.apply(ctx, big, app(
                funnel, DefaultStatusEngine.encodeFunnelValue(2, 0.25), 5, 0, 0, false, EffectExitCond.NONE));
        ModifierSnapshot bigSnapshot = engine.modifiersFor(ctx, big, 0, skillProfile());
        assertEquals(0, bigSnapshot.superChain());
        assertEquals(3, bigSnapshot.bigChain());
        assertEquals(0, bigSnapshot.midChain());
        assertEquals(0, bigSnapshot.smallChain());

        // 3 @ 0.12，总强度 0.36 < 0.75：中连击同样被整体替换，不与神威连击叠加。
        MutableBattleState mid = newState(ctx);
        mid.setDivineMightMode(0, true);
        engine.apply(ctx, mid, app(
                funnel, DefaultStatusEngine.encodeFunnelValue(3, 0.12), 5, 0, 0, false, EffectExitCond.NONE));
        ModifierSnapshot midSnapshot = engine.modifiersFor(ctx, mid, 0, skillProfile());
        assertEquals(0, midSnapshot.superChain());
        assertEquals(3, midSnapshot.bigChain());
        assertEquals(0, midSnapshot.midChain());
        assertEquals(0, midSnapshot.smallChain());
    }

    @Test
    void divineMightKeepsActiveFunnelEqualToItsOwnStrength() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        st.setDivineMightMode(0, true);

        // 3 @ 0.25 恰好等于神威强度 0.75：保留原主动连击，不叠加成 6。
        engine.apply(ctx, st, app(
                id(FUNNEL), DefaultStatusEngine.encodeFunnelValue(3, 0.25), 5, 0, 0, false, EffectExitCond.NONE));

        ModifierSnapshot snapshot = engine.modifiersFor(ctx, st, 0, skillProfile());
        assertEquals(0, snapshot.superChain());
        assertEquals(3, snapshot.bigChain());
        assertEquals(0, snapshot.midChain());
        assertEquals(0, snapshot.smallChain());
    }

    @Test
    void divineMightKeepsStrongerActiveFunnel() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        st.setDivineMightMode(0, true);

        // 2 @ 0.50，总强度 1.00 > 0.75：保留原主动连击，神威不再额外增加 bigChain。
        engine.apply(ctx, st, app(
                id(FUNNEL), DefaultStatusEngine.encodeFunnelValue(2, 0.50), 5, 0, 0, false, EffectExitCond.NONE));

        ModifierSnapshot snapshot = engine.modifiersFor(ctx, st, 0, skillProfile());
        assertEquals(2, snapshot.superChain());
        assertEquals(0, snapshot.bigChain());
        assertEquals(0, snapshot.midChain());
        assertEquals(0, snapshot.smallChain());
    }

    @Test
    void divineMightKeepsPassiveFunnelWhileReplacingActiveOne() {
        BattleContext ctx = realContext();
        int funnel = id(FUNNEL);

        // 无主动连击时：被动连击完整保留，神威连击照常生效。
        MutableBattleState passiveOnly = newState(ctx);
        passiveOnly.setDivineMightMode(0, true);
        engine.apply(ctx, passiveOnly, app(funnel, 1.0, 5, 0, 0, true, EffectExitCond.NONE));
        ModifierSnapshot passiveSnapshot = engine.modifiersFor(ctx, passiveOnly, 0, skillProfile());
        assertEquals(3, passiveSnapshot.bigChain());
        assertEquals(1, passiveSnapshot.smallChain());

        // 主动低连击被替代时：只扣除主动部分，被动连击不误删。
        MutableBattleState mixed = newState(ctx);
        mixed.setDivineMightMode(0, true);
        engine.apply(ctx, mixed, app(
                funnel, DefaultStatusEngine.encodeFunnelValue(2, 0.25), 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, mixed, app(funnel, 1.0, 5, 0, 0, true, EffectExitCond.NONE));
        ModifierSnapshot mixedSnapshot = engine.modifiersFor(ctx, mixed, 0, skillProfile());
        assertEquals(3, mixedSnapshot.bigChain());
        assertEquals(1, mixedSnapshot.smallChain());
    }

    @Test
    void divineMightReplacesAllLowActiveFunnelsButKeepsPassiveOnes() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        st.setDivineMightMode(0, true);
        int funnel = id(FUNNEL);

        // 2 @ 0.25 + 1 @ 0.12 = 0.62 < 0.75：两条主动浮游炮一并被替代。
        engine.apply(ctx, st, app(
                funnel, DefaultStatusEngine.encodeFunnelValue(2, 0.25), 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(
                funnel, DefaultStatusEngine.encodeFunnelValue(1, 0.12), 5, 0, 0, false, EffectExitCond.NONE));
        engine.apply(ctx, st, app(funnel, 1.0, 5, 0, 0, true, EffectExitCond.NONE));

        ModifierSnapshot snapshot = engine.modifiersFor(ctx, st, 0, skillProfile());
        assertEquals(0, snapshot.superChain());
        assertEquals(3, snapshot.bigChain());
        assertEquals(0, snapshot.midChain());
        assertEquals(1, snapshot.smallChain());
    }

    // ------------------------------------------------------------------ 神威增益冻结

    @Test
    void divineMightFreezesFiveActiveBuffKindsOnSkillUse() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        st.setDivineMightMode(0, true);

        engine.apply(ctx, st, app(id(ATTACK_UP), 10.0, 2, 0, 0, false, EffectExitCond.COUNT));
        engine.apply(ctx, st, app(id(FUNNEL), 1.0, 2, 0, 0, false, EffectExitCond.COUNT));
        engine.apply(ctx, st, app(id(CRITICAL_RATE_UP), 10.0, 2, 0, 0, false, EffectExitCond.COUNT));
        engine.apply(ctx, st, app(id(CRITICAL_DAMAGE_UP), 10.0, 2, 0, 0, false, EffectExitCond.COUNT));
        engine.apply(ctx, st, app(id(MIND_EYE), 10.0, 2, 0, 0, false, EffectExitCond.COUNT));

        engine.onAttackSkillUsed(ctx, st, 0, skillProfile());

        assertEquals(5, st.statusCount());
        for (int index = 0; index < st.statusCount(); index++) {
            assertEquals(2, st.statusRemaining(index));
        }
    }

    @Test
    void divineMightFreezesFiveActiveBuffKindsOnPlayerTurnEnd() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        st.setDivineMightMode(0, true);

        engine.apply(ctx, st, app(id(ATTACK_UP), 10.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(id(FUNNEL), 1.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(id(CRITICAL_RATE_UP), 10.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(id(CRITICAL_DAMAGE_UP), 10.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(id(MIND_EYE), 10.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END));

        engine.onPlayerTurnEnd(ctx, st, TurnKind.NORMAL, 0);
        engine.onPlayerTurnEnd(ctx, st, TurnKind.OD, 0);
        engine.onPlayerTurnEnd(ctx, st, TurnKind.EXTRA, 0b1);

        assertEquals(5, st.statusCount());
        for (int index = 0; index < st.statusCount(); index++) {
            assertEquals(2, st.statusRemaining(index));
        }
    }

    @Test
    void divineMightDoesNotFreezePassiveOtherKindsOrOtherMembers() {
        BattleContext ctx = realContext();

        // 按次退出：被动增益与非 5 类主动增益照常衰减，队友状态不参与本次结算。
        MutableBattleState countState = newState(ctx);
        countState.setDivineMightMode(0, true);
        engine.apply(ctx, countState, app(id(ATTACK_UP), 10.0, 2, 0, 0, true, EffectExitCond.COUNT));
        engine.apply(ctx, countState, app(id(BUFF_CHARGE), 10.0, 2, 0, 0, false, EffectExitCond.COUNT));
        engine.apply(ctx, countState, app(id(ATTACK_UP), 10.0, 2, 1, 1, false, EffectExitCond.COUNT));

        engine.onAttackSkillUsed(ctx, countState, 0, skillProfile());

        assertEquals(1, countState.statusRemaining(0));
        assertEquals(1, countState.statusRemaining(1));
        assertEquals(2, countState.statusRemaining(2));

        // 回合结束：非神威队友的主动增益同样正常衰减。
        MutableBattleState turnState = newState(ctx);
        turnState.setDivineMightMode(0, true);
        engine.apply(ctx, turnState, app(id(ATTACK_UP), 10.0, 2, 0, 0, true, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, turnState, app(id(BUFF_CHARGE), 10.0, 2, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, turnState, app(id(ATTACK_UP), 10.0, 2, 1, 1, false, EffectExitCond.PLAYER_TURN_END));

        engine.onPlayerTurnEnd(ctx, turnState, TurnKind.NORMAL, 0);

        assertEquals(1, turnState.statusRemaining(0));
        assertEquals(1, turnState.statusRemaining(1));
        assertEquals(1, turnState.statusRemaining(2));
    }

    // ------------------------------------------------------------------ 承伤上限保护

    @Test
    void takenDamageLimitAggregatesMinimumPositiveValue() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int limit = id(TAKEN_DAMAGE_LIMIT);

        // 直接写池：多条保护并存时取最小正值，非正值槽位不参与。
        st.addStatus(limit, 500.0, 2, 0, ENEMY, false, EffectExitCond.NONE);
        st.addStatus(limit, 300.0, 2, 0, ENEMY, false, EffectExitCond.NONE);
        st.addStatus(limit, 0.0, 2, 0, ENEMY, false, EffectExitCond.NONE);

        assertEquals(300.0, engine.modifiersFor(ctx, st, 0, skillProfile()).takenDamageLimit());

        // 无保护时封顶值为 0.0（表示无上限）。
        assertEquals(0.0, engine.modifiersFor(ctx, newState(ctx), 0, skillProfile()).takenDamageLimit());
    }

    @Test
    void takenDamageLimitIsFrozenOnSkillUseAndConsumedOnlyOnLimitCrash() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int limit = id(TAKEN_DAMAGE_LIMIT);

        st.addStatus(limit, 500.0, 2, 0, ENEMY, false, EffectExitCond.COUNT);
        st.addStatus(limit, 300.0, 1, 0, ENEMY, false, EffectExitCond.COUNT);
        // 其他目标上的保护不应被敌方目标的消耗波及。
        st.addStatus(limit, 100.0, 2, 0, 0, false, EffectExitCond.COUNT);

        // 常规技能使用不扣减承伤上限保护层数。
        engine.onAttackSkillUsed(ctx, st, 0, skillProfile());
        assertEquals(3, st.statusCount());
        assertEquals(2, remainingOfValue(st, 500.0));
        assertEquals(1, remainingOfValue(st, 300.0));
        assertEquals(2, remainingOfValue(st, 100.0));

        // 触发 LIMIT CRASH! 时优先扣减最小正值的槽位，归零即移除。
        assertTrue(engine.consumeTakenDamageLimit(ctx, st, ENEMY));
        assertEquals(-1, remainingOfValue(st, 300.0));
        assertEquals(2, remainingOfValue(st, 500.0));
        assertEquals(2, remainingOfValue(st, 100.0));

        assertTrue(engine.consumeTakenDamageLimit(ctx, st, ENEMY));
        assertEquals(1, remainingOfValue(st, 500.0));

        assertTrue(engine.consumeTakenDamageLimit(ctx, st, ENEMY));
        assertEquals(-1, remainingOfValue(st, 500.0));

        // 保护耗尽后返回 false，其他目标槽位保持不变。
        assertFalse(engine.consumeTakenDamageLimit(ctx, st, ENEMY));
        assertEquals(1, st.statusCount());
        assertEquals(2, remainingOfValue(st, 100.0));
    }

    @Test
    void consumeTakenDamageLimitRejectsMissingProtectionAndNullArguments() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);

        assertFalse(engine.consumeTakenDamageLimit(ctx, st, ENEMY));

        // 非保护状态与非正值保护槽位均不算保护。
        st.addStatus(id(ATTACK_UP), 10.0, 2, 0, ENEMY, false, EffectExitCond.COUNT);
        st.addStatus(id(TAKEN_DAMAGE_LIMIT), 0.0, 2, 0, ENEMY, false, EffectExitCond.COUNT);
        assertFalse(engine.consumeTakenDamageLimit(ctx, st, ENEMY));
        assertEquals(2, st.statusCount());

        assertThrows(NullPointerException.class, () -> engine.consumeTakenDamageLimit(null, st, ENEMY));
        assertThrows(NullPointerException.class, () -> engine.consumeTakenDamageLimit(ctx, null, ENEMY));
    }

    @Test
    void burstCritDamageCompetesAsForcedOneNormalCritDamage() {
        BattleContext base = BattleContext.dummy(BattleMode.EX, 10, 1_000.0, 2_000.0);
        com.hbr.planner.simulator.PartyMember m0 = base.party().getFirst();
        com.hbr.planner.simulator.PartyMember synchroMember = new com.hbr.planner.simulator.PartyMember(
                m0.index(), m0.characterLabel(), m0.styleId(), m0.role(), "Fire", m0.weaponType(),
                m0.stats(), m0.skills(), m0.passives(), m0.equipment(), m0.limitBreak(), m0.initialSpBonus(),
                "31A", List.of("Fire"));
        BattleContext ctx = new BattleContext(
                base.mode(), base.config(), List.of(synchroMember), base.enemy(), base.activeRules(),
                catalog(), base.maxTurns(), Map.of(),
                new com.hbr.planner.simulator.SynchroConfig("31A", 1000.0),
                com.hbr.planner.simulator.IncomingDamageMode.AVERAGE,
                com.hbr.planner.simulator.ProbabilisticMode.PESSIMISTIC,
                List.of(),
                new com.hbr.planner.simulator.ElementTranscendenceConfig("Fire", 100.0));
        int critDmgId = id(CRITICAL_DAMAGE_UP);

        // 同步爆裂(+100%) vs 主动普通暴伤(+50%) 取大 -> 100%
        MutableBattleState stLow = newState(ctx);
        stLow.setSynchroBurstActive(true);
        stLow.setElementTranscendenceBurstActive(false);
        stLow.addStatus(critDmgId, 50.0, 3, 0, 0, false, EffectExitCond.NONE, StatusCatalog.ELEMENT_NONE);
        assertEquals(100.0, engine.modifiersFor(ctx, stLow, 0, skillProfile()).critDamage().extraCritDmg(), 1e-9);

        // 同步爆裂(+100%) vs 主动普通暴伤(+120%) 取大 -> 120%
        MutableBattleState stHigh = newState(ctx);
        stHigh.setSynchroBurstActive(true);
        stHigh.setElementTranscendenceBurstActive(false);
        stHigh.addStatus(critDmgId, 120.0, 3, 0, 0, false, EffectExitCond.NONE, StatusCatalog.ELEMENT_NONE);
        assertEquals(120.0, engine.modifiersFor(ctx, stHigh, 0, skillProfile()).critDamage().extraCritDmg(), 1e-9);

        // 同步爆裂(+100%) + 元素超越爆裂(+100%) 同开仍为 100%
        MutableBattleState stBothBurst = newState(ctx);
        stBothBurst.setSynchroBurstActive(true);
        stBothBurst.setElementTranscendenceBurstActive(true);
        assertEquals(100.0, engine.modifiersFor(ctx, stBothBurst, 0, skillProfile()).critDamage().extraCritDmg(), 1e-9);

        // 被动暴伤(+25%)与属性暴伤(+40%)照常与爆裂(+100%)叠加 -> 165%
        MutableBattleState stStack = newState(ctx);
        stStack.setSynchroBurstActive(true);
        stStack.setElementTranscendenceBurstActive(false);
        stStack.addStatus(critDmgId, 25.0, 3, 0, 0, true, EffectExitCond.NONE, StatusCatalog.ELEMENT_NONE);
        stStack.addStatus(critDmgId, 40.0, 3, 0, 0, false, EffectExitCond.NONE, StatusCatalog.ELEMENT_FIRE);
        assertEquals(165.0, engine.modifiersFor(ctx, stStack, 0, skillProfile()).critDamage().extraCritDmg(), 1e-9);
    }

    @Test
    void consumeAndComputeAmplifierTakesOnlyHighestActiveLayerAndSumsPassiveLayers() {
        BattleContext ctx = realContext();
        MutableBattleState st = newState(ctx);
        int ampId = catalog().findByLabel("SpecialStatus.GiveAttackBuffUp").orElseThrow().id();

        // 两条主动加深（0.20 与 0.35，均为 COUNT=1）+ 一条被动加深（0.15）
        st.addStatus(ampId, 0.20, 1, 0, 0, false, EffectExitCond.COUNT);
        st.addStatus(ampId, 0.35, 1, 0, 0, false, EffectExitCond.COUNT);
        st.addStatus(ampId, 0.15, 1, 0, 0, true, EffectExitCond.ETERNAL);

        DefaultStatusEngine.AmplifierEffect first =
                DefaultStatusEngine.consumeAndComputeAmplifier(ctx, st, 0, true, false, false);
        assertEquals(1.50, first.valueMultiplier(), 1e-9, "主动加深取最高 0.35，加上被动 0.15 应为 1.50");
        // 仅消耗 0.35，保留 0.20 与永久被动 0.15
        assertEquals(2, st.statusCount());
        assertEquals(1, remainingOfValue(st, 0.20));
        assertEquals(-1, remainingOfValue(st, 0.35));

        DefaultStatusEngine.AmplifierEffect second =
                DefaultStatusEngine.consumeAndComputeAmplifier(ctx, st, 0, true, false, false);
        assertEquals(1.35, second.valueMultiplier(), 1e-9, "第二次应消耗保留的 0.20 主动加深");
        assertEquals(1, st.statusCount());
    }

    @Test
    void highBoostActivatesFromSynchroOrStatusWithoutStacking() {
        BattleContext base = BattleContext.dummy(BattleMode.EX, 10, 1_000.0, 2_000.0);
        com.hbr.planner.simulator.PartyMember m0 = base.party().getFirst();
        com.hbr.planner.simulator.PartyMember synchroMember = new com.hbr.planner.simulator.PartyMember(
                m0.index(), m0.characterLabel(), m0.styleId(), m0.role(), "Fire", m0.weaponType(),
                m0.stats(), m0.skills(), m0.passives(), m0.equipment(), m0.limitBreak(), m0.initialSpBonus(),
                "31A", List.of("Fire"));
        SpecialStatusIr highBoostIr = new SpecialStatusIr(
                990001, 990001, "SpecialStatus.TestHighBoost", "HighBoost", "Buff", "Special",
                "HighBoost", false, false, false, false, false, false);
        List<SpecialStatusIr> merged = new ArrayList<>(catalog().all());
        merged.add(highBoostIr);
        StatusCatalog extendedCatalog = StatusCatalog.from(merged);
        BattleContext ctx = new BattleContext(
                base.mode(), base.config(), List.of(synchroMember), base.enemy(), base.activeRules(),
                extendedCatalog, base.maxTurns(), Map.of(),
                new com.hbr.planner.simulator.SynchroConfig("31A", 500.0),
                com.hbr.planner.simulator.IncomingDamageMode.AVERAGE,
                com.hbr.planner.simulator.ProbabilisticMode.PESSIMISTIC,
                List.of(),
                com.hbr.planner.simulator.ElementTranscendenceConfig.NONE);

        MutableBattleState st = newState(ctx);
        assertTrue(DefaultStatusEngine.isHighBoostActive(ctx, st, 0));
        assertTrue(DefaultStatusEngine.isHighBoostActive(ctx, st.freeze(), 0));
        assertEquals(180.0, engine.modifiersFor(ctx, st, 0, skillProfile()).passiveAtk(), 1e-9);
        assertEquals(0.0, engine.modifiersFor(ctx, st, 0, normalProfile()).passiveAtk(), 1e-9,
                "普攻不享受高阶增强的技能固定加攻");
        assertEquals(1.20,
                DefaultStatusEngine.consumeAndComputeAmplifier(ctx, st, 0, true, false, false).valueMultiplier(),
                1e-9);
        assertEquals(1.20,
                DefaultStatusEngine.consumeAndComputeAmplifier(ctx, st, 0, false, false, true).valueMultiplier(),
                1e-9);

        // 叠加 HighBoost 状态时绝不重复叠加
        st.addStatus(990001, 1.0, 3, 0, 0, true, EffectExitCond.ETERNAL);
        assertEquals(180.0, engine.modifiersFor(ctx, st, 0, skillProfile()).passiveAtk(), 1e-9);
        assertEquals(1.20,
                DefaultStatusEngine.consumeAndComputeAmplifier(ctx, st, 0, true, false, false).valueMultiplier(),
                1e-9);
    }

    @Test
    void moraleClampsAndWhiteBonusesTakeMaxAndEnemyWhiteDebuffMapsCorrectly() {
        SpecialStatusIr disasterIr = new SpecialStatusIr(
                990010, 990010, "SpecialStatus.TestDisaster", "Disaster", "Debuff", "Special",
                "Disaster", false, false, false, false, false, false);
        SpecialStatusIr misfortuneIr = new SpecialStatusIr(
                990011, 990011, "SpecialStatus.TestMisfortune", "Misfortune", "Debuff", "Special",
                "Misfortune", false, false, false, false, false, false);
        SpecialStatusIr hackingIr = new SpecialStatusIr(
                990012, 990012, "SpecialStatus.TestHacking", "Hacking", "Debuff", "Special",
                "Hacking", false, false, false, false, false, false);
        List<SpecialStatusIr> merged = new ArrayList<>(catalog().all());
        merged.add(disasterIr);
        merged.add(misfortuneIr);
        merged.add(hackingIr);
        BattleContext ctx = contextWith(StatusCatalog.from(merged));
        MutableBattleState st = newState(ctx);

        // 斗志(+20) + 士气 7 层(+35 白值 / +35% 技能加攻) -> 白值取高为 35
        st.addStatus(id(FIGHTING_SPIRIT), 1.0, 3, 0, 0, false, EffectExitCond.NONE);
        st.setMorale(0, 7);
        ModifierSnapshot snap = engine.modifiersFor(ctx, st, 0, skillProfile());
        assertEquals(35.0, snap.whiteBonus(), 1e-9);
        assertEquals(35.0, snap.passiveAtk(), 1e-9);

        // 士气超过 10 层按 10 结算（+50 白值 / +50% 技能加攻）
        st.setMorale(0, 15);
        ModifierSnapshot capped = engine.modifiersFor(ctx, st, 0, skillProfile());
        assertEquals(50.0, capped.whiteBonus(), 1e-9);
        assertEquals(50.0, capped.passiveAtk(), 1e-9);
        assertEquals(0.0, engine.modifiersFor(ctx, st, 0, normalProfile()).passiveAtk(), 1e-9);

        // 敌方白值减益取最大者：Disaster(20) < Misfortune 10(70) < Hacking(100)
        st.addStatus(990010, 1.0, 2, 0, ENEMY, false, EffectExitCond.NONE);
        assertEquals(20.0, engine.modifiersFor(ctx, st, 0, skillProfile()).enemyWhiteDebuff(), 1e-9);
        st.addStatus(990011, 10.0, 2, 0, ENEMY, false, EffectExitCond.NONE);
        assertEquals(70.0, engine.modifiersFor(ctx, st, 0, skillProfile()).enemyWhiteDebuff(), 1e-9);
        st.addStatus(990012, 1.0, 2, 0, ENEMY, false, EffectExitCond.NONE);
        assertEquals(100.0, engine.modifiersFor(ctx, st, 0, skillProfile()).enemyWhiteDebuff(), 1e-9);
    }

    @Test
    void defenseUpTopTwoCapDefenseOrbAndAttackDownMultipliers() {
        SpecialStatusIr defUpIr = new SpecialStatusIr(
                990020, 990020, "SpecialStatus.TestDefUp", "DefenseUp", "Buff", "Defense",
                "DefenseUp", false, false, false, false, false, false);
        SpecialStatusIr atkDownIr = new SpecialStatusIr(
                990021, 990021, "SpecialStatus.TestAtkDown", "AttackDown", "Debuff", "Debuff",
                "AttackDown", false, false, false, false, false, false);
        List<SpecialStatusIr> merged = new ArrayList<>(catalog().all());
        merged.add(defUpIr);
        merged.add(atkDownIr);
        BattleContext base = BattleContext.dummy(BattleMode.EX, 10, 1_000.0, 2_000.0);
        com.hbr.planner.simulator.PartyMember m0 = base.party().getFirst();
        com.hbr.planner.simulator.PartyMember withOrb = new com.hbr.planner.simulator.PartyMember(
                m0.index(), m0.characterLabel(), m0.styleId(), m0.role(), m0.element(), m0.weaponType(),
                m0.stats(), m0.skills(), m0.passives(), m0.equipment(), m0.limitBreak(), m0.initialSpBonus(),
                m0.team(), m0.elements(), new com.hbr.planner.simulator.OrbEnhancementConfig(0, 0, 0, 0, 0, 2));
        BattleContext ctx = new BattleContext(
                base.mode(), base.config(), List.of(withOrb), base.enemy(), base.activeRules(),
                StatusCatalog.from(merged), base.maxTurns());
        MutableBattleState st = newState(ctx);

        // 我方 3 层主动加防（10%, 30%, 20%）只取最大 2 层（30%, 20%）+ 防御宝珠 Lv2（2 个 6%）
        st.addStatus(990020, 10.0, 2, 0, 0, false, EffectExitCond.ENEMY_TURN_END);
        st.addStatus(990020, 30.0, 2, 0, 0, false, EffectExitCond.ENEMY_TURN_END);
        st.addStatus(990020, 20.0, 2, 0, 0, false, EffectExitCond.ENEMY_TURN_END);
        double[] defs = engine.incomingDefenseFor(ctx, st, 0).extraDefUpPercents();
        assertEquals(4, defs.length);
        assertEquals(30.0, defs[0], 1e-9);
        assertEquals(20.0, defs[1], 1e-9);
        assertEquals(6.0, defs[2], 1e-9);
        assertEquals(6.0, defs[3], 1e-9);

        // 敌方加防(20%) + 我方被减攻(30%) -> 无上限乘算 0.8 * 0.7 = 0.56
        st.addStatus(990020, 0.20, 2, 0, ENEMY, false, EffectExitCond.NONE);
        st.addStatus(990021, 0.30, 2, 0, 0, false, EffectExitCond.NONE);
        assertEquals(0.56, engine.modifiersFor(ctx, st, 0, skillProfile()).outgoingDamageMultiplier(), 1e-9);

        // 敌方 3 层减攻（10%, 40%, 25%）只取最大 2 层 -> 0.6 * 0.75 = 0.45
        st.addStatus(990021, 0.10, 2, 0, ENEMY, false, EffectExitCond.NONE);
        st.addStatus(990021, 0.40, 2, 0, ENEMY, false, EffectExitCond.NONE);
        st.addStatus(990021, 0.25, 2, 0, ENEMY, false, EffectExitCond.NONE);
        assertEquals(0.45, DefaultStatusEngine.enemyAttackDownMultiplier(ctx, st, ENEMY), 1e-9);
    }

    private static long runDeterministicFlow(BattleContext ctx, DefaultStatusEngine engine) {
        MutableBattleState st = newState(ctx);
        applyDeterministicFlow(ctx, st, engine);
        return st.freeze().stateHash();
    }

    private static void applyDeterministicFlow(
            BattleContext ctx, MutableBattleState st, DefaultStatusEngine engine) {
        int attackUp = id(ATTACK_UP);
        int defenseDown = id(DEFENSE_DOWN);

        engine.apply(ctx, st, app(attackUp, 30.0, 3, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(attackUp, 80.0, 3, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(attackUp, 50.0, 3, 0, 0, false, EffectExitCond.PLAYER_TURN_END));
        engine.apply(ctx, st, app(defenseDown, 25.0, 2, 0, ENEMY, false, EffectExitCond.COUNT));
        engine.apply(ctx, st, app(id(ZONE), 1.0, 3, 0, 0, false, EffectExitCond.ETERNAL));
        engine.apply(ctx, st, app(id(RICE_FIELD_ZONE), 1.0, 3, 1, 1, false, EffectExitCond.ETERNAL));
        engine.onAttackSkillUsed(ctx, st, 0, skillProfile());
        engine.onPlayerTurnEnd(ctx, st, TurnKind.NORMAL, 0);
        engine.onEnemyTurnEnd(ctx, st);
        engine.dispel(ctx, st, ENEMY, false, true, 1);
    }
}
