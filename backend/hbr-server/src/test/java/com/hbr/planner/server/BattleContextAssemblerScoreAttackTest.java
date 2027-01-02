package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.server.battle.BattleContextAssembler;
import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.server.battle.EnemySetupRequest;
import com.hbr.planner.server.battle.PartyMemberRequest;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.EnemySetup;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/** 高分挑战场次缩放与词条精准装配测试。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
class BattleContextAssemblerScoreAttackTest {

    @Autowired
    private BattleContextAssembler assembler;

    @Test
    void resolveRulesOnlyIncludesExplicitlySelectedRules() {
        List<ScoreAttackRuleIr> single = assembler.resolveRules(145000108, List.of(139010810), List.of());
        assertThat(single).extracting(ScoreAttackRuleIr::id).containsExactly(139010810);

        List<ScoreAttackRuleIr> empty = assembler.resolveRules(145000108, List.of(), List.of());
        assertThat(empty).isEmpty();
    }

    @Test
    void assembleEnemyOverridesStatsFromScoreAttackBattle() {
        EnemySetupRequest request = new EnemySetupRequest(
                "GrowlHorse_scoreattack108_h",
                null,
                null,
                null,
                null,
                null,
                "scoreAttackBattle_40_108",
                0);
        EnemySetup enemy = assembler.assembleEnemy(request, 145000108);
        assertThat(enemy.initialDp()).isEqualTo(20_000_000.0);
        assertThat(enemy.initialHp()).isEqualTo(200_000_000.0);
        assertThat(enemy.paramBorder()).isEqualTo(800);
        assertThat(enemy.atkRate()).isEqualTo(3.5);
    }

    @Test
    void assembleEnemyPreservesMultiBarsWhenBattleOverrideIsZero() {
        EnemySetupRequest request = new EnemySetupRequest(
                "KaleidoOuroboros_scoreattack97_a_1",
                null,
                null,
                null,
                null,
                null,
                "scoreAttackBattle_1_97",
                0);
        EnemySetup enemy = assembler.assembleEnemy(request, 145000097);
        assertThat(enemy.totalHpBars()).isEqualTo(6);
        assertThat(enemy.initialHp()).isEqualTo(70_916.0);
    }

    @Test
    void assembleEnemySupportsMultiEnemySlotWithLeadingZeroPadding() {
        EnemySetupRequest request = new EnemySetupRequest(
                null,
                null,
                null,
                null,
                null,
                null,
                "scoreAttackBattle_40_107",
                1);
        EnemySetup enemy = assembler.assembleEnemy(request, 145000107);
        assertThat(enemy.label()).isEqualTo("BigotryGatePhantasm_scoreattack107_h_b");
        assertThat(enemy.initialDp()).isEqualTo(6_500_000.0);
        assertThat(enemy.initialHp()).isEqualTo(171_000_000.0);
        assertThat(enemy.paramBorder()).isEqualTo(800);
        assertThat(enemy.atkRate()).isEqualTo(3.5);
    }

    @Test
    void assemblePopulatesExOdOverrideForExScoreAttack() {
        PartyMemberRequest member = new PartyMemberRequest(
                0,
                1002606,
                "Byakko",
                4,
                10,
                List.of(46002611),
                false,
                false,
                false,
                1,
                800.0,
                850.0,
                830.0,
                810.0,
                870.0,
                910.0,
                5600.0,
                1980.0,
                0,
                List.of(),
                null,
                List.of(),
                List.of());
        EnemySetupRequest enemyReq = new EnemySetupRequest(
                "BigotryGatePhantasm_scoreattack107_EX_a",
                null,
                null,
                null,
                null,
                null,
                null,
                0);
        BattleSetupRequest request = new BattleSetupRequest(
                com.hbr.planner.model.BattleMode.EX,
                5,
                List.of(member),
                enemyReq,
                145000107,
                List.of(),
                List.of());
        BattleContext ctx = assembler.assemble(request);
        assertThat(ctx.exOdOverride()).isNotNull();
        assertThat(ctx.exOdOverride().perHitBps()).containsExactly(100, 100, 100, 100, 100);
        assertThat(ctx.exOdOverride().perHitTakenBps()).containsExactly(2000, 2000, 2000, 2000, 2000);
    }
}
