package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.DefenseUtilityMode;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.server.battle.BattleContextAssembler;
import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.server.battle.EnemySetupRequest;
import com.hbr.planner.server.battle.PartyMemberRequest;
import com.hbr.planner.server.battle.SynchroSetupRequest;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SynchroConfig;
import java.util.List;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/** P3 阶段战斗上下文装配器测试：同步率、双属性、饰品、共鸣/潜能/精通被动装配。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
class BattleContextAssemblerP3Test {

    @Autowired
    private BattleContextAssembler assembler;

    @Test
    void assembleResolvesSynchroConfigAndMatchesMemberTeam() {
        PartyMemberRequest member = baseMember(1004208, "MTsukishiro", 2, List.of(), null, null, null);
        BattleSetupRequest request = new BattleSetupRequest(
                BattleMode.NORMAL,
                10,
                List.of(member),
                dummyEnemy(),
                null,
                List.of(),
                List.of(),
                new SynchroSetupRequest("30G", 200.0));

        BattleContext context = assembler.assemble(request);

        assertThat(context.synchro()).isEqualTo(new SynchroConfig("30G", 200.0));
        assertThat(context.isSynchroMember(0)).isTrue();
    }

    @Test
    void assembleFallsBackToSynchroNoneWhenMissingOrBlankTeam() {
        PartyMemberRequest member = baseMember(1004208, "MTsukishiro", null, List.of(), null, null, null);
        BattleSetupRequest noSynchro = new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(member), dummyEnemy(), null, List.of(), List.of(), null);
        BattleSetupRequest blankTeam = new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(member), dummyEnemy(), null, List.of(), List.of(),
                new SynchroSetupRequest("  ", 200.0));

        assertThat(assembler.assemble(noSynchro).synchro()).isEqualTo(SynchroConfig.NONE);
        assertThat(assembler.assemble(blankTeam).synchro()).isEqualTo(SynchroConfig.NONE);
    }

    @Test
    void assembleResolvesDualElementAndTeamForMTsukishiro08() {
        PartyMemberRequest member = baseMember(1004208, "MTsukishiro", null, List.of(), null, null, null);
        BattleContext context = assembler.assemble(singleMemberSetup(member));
        PartyMember assembled = context.party().getFirst();

        assertThat(assembled.elements()).containsExactly("Fire", "Light");
        assertThat(assembled.team()).isEqualTo("30G");
    }

    @Test
    void assembleMergesAccessorySpBonusFixedPassivesAndOrbForceOneDamagePassive() {
        // 5025007 光辉古代项链 (+3 SP + 3 条固定被动), 5023006 幸福坠链 (Attacker 条件 +3 SP), 5004019 制约宝玉 (46450002)
        PartyMemberRequest member = baseMember(
                1004208,
                "MTsukishiro",
                2,
                List.of(5025007, 5023006, 5004019),
                null,
                null,
                null);
        BattleContext context = assembler.assemble(singleMemberSetup(member));
        PartyMember assembled = context.party().getFirst();

        assertThat(assembled.initialSpBonus()).isEqualTo(8);
        assertThat(assembled.passives()).extracting(CompiledPassive::id)
                .contains(57005513, 57008004, 57008005, 46450002);

        CompiledPassive forceOne = assembled.passives().stream()
                .filter(p -> p.id() == 46450002)
                .findFirst()
                .orElseThrow();
        assertThat(forceOne.timing()).isEqualTo(EffectTiming.ON_FIRST_BATTLE_START);
        assertThat(forceOne.activationRate()).isEqualTo(100);
        assertThat(forceOne.limit()).isZero();
        assertThat(forceOne.requiredLimitBreak()).isZero();
        assertThat(forceOne.cardForm()).isEmpty();
        assertThat(forceOne.parts())
                .anyMatch(part -> part.primitive() instanceof EffectPrimitive.DefenseUtility utility
                        && utility.mode() == DefenseUtilityMode.FORCE_ONE_DAMAGE_BY_HIT);

        // 重复传入同一宝玉饰品不应重复包装相同 ID 的被动
        PartyMemberRequest duplicatedOrb = baseMember(
                1004208,
                "MTsukishiro",
                0,
                List.of(5004019, 5004019),
                null,
                null,
                null);
        long orbCount = assembler.assemble(singleMemberSetup(duplicatedOrb)).party().getFirst().passives().stream()
                .filter(p -> p.id() == 46450002)
                .count();
        assertThat(orbCount).isEqualTo(1);
    }

    @Test
    void assembleMergesSupportLatentAndMasterPassivesWithDeduplication() {
        PartyMemberRequest member = baseMember(
                1004208,
                "MTsukishiro",
                null,
                List.of(),
                272000001,
                List.of(331000001, 331000001),
                List.of(46511101, 46511101));
        BattleContext context = assembler.assemble(singleMemberSetup(member));
        List<CompiledPassive> passives = context.party().getFirst().passives();

        assertThat(passives).extracting(CompiledPassive::id)
                .contains(272000001, 331000001, 46511101);
        assertThat(passives.stream().filter(p -> p.id() == 272000001)).hasSize(1);
        assertThat(passives.stream().filter(p -> p.id() == 331000001)).hasSize(1);
        assertThat(passives.stream().filter(p -> p.id() == 46511101)).hasSize(1);

        CompiledPassive support = passives.stream().filter(p -> p.id() == 272000001).findFirst().orElseThrow();
        assertThat(support.timing()).isEqualTo(EffectTiming.ON_BATTLE_START);
        assertThat(support.activationRate()).isEqualTo(100);
        assertThat(support.limit()).isZero();
        assertThat(support.requiredLimitBreak()).isZero();
        assertThat(support.cardForm()).isEmpty();
        assertThat(support.parts()).isNotEmpty();

        CompiledPassive latent = passives.stream().filter(p -> p.id() == 331000001).findFirst().orElseThrow();
        assertThat(latent.timing()).isEqualTo(EffectTiming.ON_FIRST_BATTLE_START);
        assertThat(latent.activationRate()).isEqualTo(100);
        assertThat(latent.requiredLimitBreak()).isZero();
        assertThat(latent.cardForm()).isEmpty();
        assertThat(latent.parts()).isNotEmpty();
    }

    @Test
    void assembleThrowsWhenAccessorySupportLatentOrMasterIdMissing() {
        assertThatThrownBy(() -> assembler.assemble(singleMemberSetup(
                baseMember(1004208, "MTsukishiro", null, List.of(99999999), null, null, null))))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> assembler.assemble(singleMemberSetup(
                baseMember(1004208, "MTsukishiro", null, List.of(), 99999999, null, null))))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> assembler.assemble(singleMemberSetup(
                baseMember(1004208, "MTsukishiro", null, List.of(), null, List.of(99999999), null))))
                .isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(() -> assembler.assemble(singleMemberSetup(
                baseMember(1004208, "MTsukishiro", null, List.of(), null, null, List.of(99999999)))))
                .isInstanceOf(NoSuchElementException.class);
    }

    private static BattleSetupRequest singleMemberSetup(PartyMemberRequest member) {
        return new BattleSetupRequest(
                BattleMode.NORMAL,
                10,
                List.of(member),
                dummyEnemy(),
                null,
                List.of(),
                List.of(),
                null);
    }

    private static EnemySetupRequest dummyEnemy() {
        return new EnemySetupRequest(null, null, 10000.0, 50000.0, null, null, null, null);
    }

    private static PartyMemberRequest baseMember(
            int styleId,
            String characterLabel,
            Integer initialSpBonus,
            List<Integer> accessoryIds,
            Integer supportSkillId,
            List<Integer> latentAbilityIds,
            List<Integer> masterPassiveIds) {
        return new PartyMemberRequest(
                0,
                styleId,
                characterLabel,
                0,
                10,
                List.of(),
                false,
                false,
                false,
                1,
                300.0,
                300.0,
                300.0,
                300.0,
                300.0,
                300.0,
                3000.0,
                1000.0,
                initialSpBonus,
                accessoryIds,
                supportSkillId,
                latentAbilityIds,
                masterPassiveIds);
    }
}
