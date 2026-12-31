package com.hbr.planner.simulator;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 战斗模拟过程中保持不变的上下文配置。 */
public record BattleContext(
        BattleMode mode,
        BattleConfigIr config,
        List<PartyMember> party,
        EnemySetup enemy,
        List<ScoreAttackRuleIr> activeRules,
        StatusCatalog statusCatalog,
        int maxTurns,
        Map<String, EnemySetup> summonCatalog,
        SynchroConfig synchro,
        IncomingDamageMode incomingDamageMode,
        ProbabilisticMode probabilisticMode) {

    /** 兼容旧版 10 参数构造器，概率条件默认按悲观口径求值。 */
    public BattleContext(
            BattleMode mode,
            BattleConfigIr config,
            List<PartyMember> party,
            EnemySetup enemy,
            List<ScoreAttackRuleIr> activeRules,
            StatusCatalog statusCatalog,
            int maxTurns,
            Map<String, EnemySetup> summonCatalog,
            SynchroConfig synchro,
            IncomingDamageMode incomingDamageMode) {
        this(mode, config, party, enemy, activeRules, statusCatalog, maxTurns, summonCatalog, synchro,
                incomingDamageMode, ProbabilisticMode.PESSIMISTIC);
    }

    /** 兼容旧版 9 参数构造器，默认按均伤口径结算我方受击伤害并按悲观口径求值概率条件。 */
    public BattleContext(
            BattleMode mode,
            BattleConfigIr config,
            List<PartyMember> party,
            EnemySetup enemy,
            List<ScoreAttackRuleIr> activeRules,
            StatusCatalog statusCatalog,
            int maxTurns,
            Map<String, EnemySetup> summonCatalog,
            SynchroConfig synchro) {
        this(mode, config, party, enemy, activeRules, statusCatalog, maxTurns, summonCatalog, synchro,
                IncomingDamageMode.AVERAGE, ProbabilisticMode.PESSIMISTIC);
    }

    /** 兼容旧版 8 参数构造器，默认不启用部队同步率并按均伤口径结算承伤。 */
    public BattleContext(
            BattleMode mode,
            BattleConfigIr config,
            List<PartyMember> party,
            EnemySetup enemy,
            List<ScoreAttackRuleIr> activeRules,
            StatusCatalog statusCatalog,
            int maxTurns,
            Map<String, EnemySetup> summonCatalog) {
        this(mode, config, party, enemy, activeRules, statusCatalog, maxTurns, summonCatalog, SynchroConfig.NONE,
                IncomingDamageMode.AVERAGE);
    }

    /** 兼容旧版 7 参数构造器，召唤物目录默认为空映射、不启用部队同步率并按均伤口径结算承伤。 */
    public BattleContext(
            BattleMode mode,
            BattleConfigIr config,
            List<PartyMember> party,
            EnemySetup enemy,
            List<ScoreAttackRuleIr> activeRules,
            StatusCatalog statusCatalog,
            int maxTurns) {
        this(mode, config, party, enemy, activeRules, statusCatalog, maxTurns, Map.of(), SynchroConfig.NONE,
                IncomingDamageMode.AVERAGE);
    }

    public BattleContext {
        Objects.requireNonNull(mode, "mode must not be null");
        Objects.requireNonNull(config, "config must not be null");
        Objects.requireNonNull(party, "party must not be null");
        if (party.size() < 1 || party.size() > 6) {
            throw new IllegalArgumentException("队伍人数必须位于 1 到 6 之间");
        }
        Objects.requireNonNull(enemy, "enemy must not be null");
        Objects.requireNonNull(statusCatalog, "statusCatalog must not be null");
        if (maxTurns <= 0) {
            throw new IllegalArgumentException("maxTurns must be positive: " + maxTurns);
        }
        party = List.copyOf(party);
        activeRules = activeRules == null ? List.of() : List.copyOf(activeRules);
        summonCatalog = summonCatalog == null ? Map.of() : Map.copyOf(summonCatalog);
        synchro = synchro == null ? SynchroConfig.NONE : synchro;
        incomingDamageMode = incomingDamageMode == null ? IncomingDamageMode.AVERAGE : incomingDamageMode;
        probabilisticMode = probabilisticMode == null ? ProbabilisticMode.PESSIMISTIC : probabilisticMode;
    }

    /** 判断指定成员是否属于当前同步率生效部队。 */
    public boolean isSynchroMember(int memberIndex) {
        return synchro.isActive()
                && memberIndex >= 0
                && memberIndex < party.size()
                && synchro.team().equalsIgnoreCase(party.get(memberIndex).team());
    }

    /** 返回队伍人数。 */
    public int partySize() {
        return party.size();
    }

    /** 按敌方槽位标签解析对应的 {@link EnemySetup}；主 Boss 或未命中目录时回退到主 Boss 配置。 */
    public EnemySetup enemySetupForSlot(String label) {
        if (label == null || label.isBlank() || label.equals(enemy.label())) {
            return enemy;
        }
        EnemySetup summoned = summonCatalog.get(label);
        return summoned != null ? summoned : enemy;
    }

    /** 构造包含 6 名占位成员和木桩敌人的测试上下文。 */
    public static BattleContext dummy(BattleMode mode, int maxTurns, double enemyDp, double enemyHp) {
        Objects.requireNonNull(mode, "mode must not be null");
        MemberStats stats = new MemberStats(100, 100, 100, 100, 100, 100, 10_000, 10_000);
        EquipmentConfig equipment = new EquipmentConfig(false, false, false, 0);
        List<PartyMember> party = java.util.stream.IntStream.range(0, 6)
                .mapToObj(index -> new PartyMember(
                        index,
                        "dummy-" + index,
                        index,
                        "",
                        "",
                        "",
                        stats,
                        List.of(),
                        List.of(),
                        equipment,
                        0))
                .toList();
        BattleConfigIr config = new BattleConfigIr(
                1,
                2,
                20,
                10,
                10,
                2.5,
                List.of(1.1, 1.2, 1.3),
                List.of(1.5, 2.5, 3.0, 3.5, 4.0),
                List.of(5, 12, 20),
                List.of(5, 12, 20, 20, 20),
                List.of(1, 2, 3),
                List.of(1, 2, 3, 3, 3),
                Map.of("big", 0.25, "small", 0.06, "medium", 0.12, "super_big", 0.5),
                0.015,
                0.5,
                50.0,
                1e9,
                2e9,
                0.7,
                1e7,
                4.434e8,
                0.02046);
        return new BattleContext(
                mode,
                config,
                party,
                EnemySetup.dummy(enemyDp, enemyHp),
                List.of(),
                StatusCatalog.empty(),
                maxTurns);
    }
}
