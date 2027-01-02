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
import com.hbr.planner.server.battle.ElementTranscendenceSetupRequest;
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

    @Test
    void assembleWiresQuickOdEarringAndBreakNecklaceAndSkipsDriveEarringPassive() {
        // 未设置快捷 OD 耳环时，5021003（DRIVE 耳环）应合入最高档随机被动 57005203。
        PartyMemberRequest withAccessoryOnly = baseMember(
                1004208, "MTsukishiro", null, List.of(5021003), null, null, null, 0.0, true);
        PartyMember accessoryOnly = assembler.assemble(singleMemberSetup(withAccessoryOnly)).party().getFirst();
        assertThat(accessoryOnly.equipment().odEarringPercent()).isEqualTo(0.0);
        assertThat(accessoryOnly.equipment().breakNecklace()).isTrue();
        assertThat(accessoryOnly.passives()).extracting(CompiledPassive::id).contains(57005203);

        // 同时设置快捷 odEarringPercent > 0 时，跳过 DRIVE 耳环被动 57005203 防双算。
        PartyMemberRequest withQuickAndAccessory = baseMember(
                1004208, "MTsukishiro", null, List.of(5021003), null, null, null, 15.0, true);
        PartyMember both = assembler.assemble(singleMemberSetup(withQuickAndAccessory)).party().getFirst();
        assertThat(both.equipment().odEarringPercent()).isEqualTo(15.0);
        assertThat(both.equipment().breakNecklace()).isTrue();
        assertThat(both.passives()).extracting(CompiledPassive::id).doesNotContain(57005203);

        // 校验非法快捷 OD 耳环值
        assertThatThrownBy(() -> assembler.assemble(singleMemberSetup(
                baseMember(1004208, "MTsukishiro", null, List.of(), null, null, null, -5.0, false))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> assembler.assemble(singleMemberSetup(
                baseMember(1004208, "MTsukishiro", null, List.of(), null, null, null, Double.NaN, false))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void assembleForCalcPopulatesV2P0MemberMetadata() {
        // MTsukishiro08 (1004208) 携带可激活且受模拟器支持的 RoleAbility.MTsukishiro08.1
        PartyMemberRequest tsukishiro = baseMember(
                1004208, "MTsukishiro", null, List.of(5004019), null, null, null, null, null);
        var tsukishiroAssembled = assembler.assembleMembersForCalc(List.of(tsukishiro)).getFirst();
        assertThat(tsukishiroAssembled.roleAbility()).isNotNull();
        assertThat(tsukishiroAssembled.roleAbility().label()).isEqualTo("RoleAbility.MTsukishiro08.1");
        assertThat(tsukishiroAssembled.roleAbility().activatable()).isTrue();
        assertThat(tsukishiroAssembled.roleAbility().supportedInSimulator()).isTrue();
        assertThat(tsukishiroAssembled.roleAbility().selectableElements()).isEmpty();
        assertThat(tsukishiroAssembled.hasDamageLimiterOrb()).isTrue();
        assertThat(tsukishiroAssembled.availableLatentAbilities()).isNotEmpty();

        // HNaruse03 (1009203) 携带可选属性且受模拟器支持的 RoleAbility.HNaruse03.1
        // 显式指定非宝珠技能列表时应标记 hasDamageLimiterOrb=false；显式携带 46450002 时为 true。
        PartyMemberRequest naruse = new PartyMemberRequest(
                0, 1009203, "HNaruse", 0, 10, List.of(46009202),
                false, false, false, 1,
                300.0, 300.0, 300.0, 300.0, 300.0, 300.0, 3000.0, 1000.0,
                null, List.of(), null, null, null, null, null);
        var naruseAssembled = assembler.assembleMembersForCalc(List.of(naruse)).getFirst();
        assertThat(naruseAssembled.roleAbility()).isNotNull();
        assertThat(naruseAssembled.roleAbility().label()).isEqualTo("RoleAbility.HNaruse03.1");
        assertThat(naruseAssembled.roleAbility().selectableElements())
                .containsExactly("Thunder", "Light", "Dark");
        assertThat(naruseAssembled.roleAbility().activatable()).isFalse();
        assertThat(naruseAssembled.roleAbility().supportedInSimulator()).isTrue();
        assertThat(naruseAssembled.hasDamageLimiterOrb()).isFalse();

        PartyMemberRequest naruseWithOrbSkill = new PartyMemberRequest(
                0, 1009203, "HNaruse", 0, 10, List.of(46450002),
                false, false, false, 1,
                300.0, 300.0, 300.0, 300.0, 300.0, 300.0, 3000.0, 1000.0,
                null, List.of(), null, null, null, null, null);
        var naruseWithOrbSkillAssembled = assembler.assembleMembersForCalc(List.of(naruseWithOrbSkill)).getFirst();
        assertThat(naruseWithOrbSkillAssembled.hasDamageLimiterOrb()).isTrue();
        assertThat(naruseWithOrbSkillAssembled.member().passives())
                .anySatisfy(passive -> {
                    assertThat(passive.id()).isEqualTo(46450002);
                    assertThat(passive.timing()).isEqualTo(EffectTiming.ON_FIRST_BATTLE_START);
                });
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
        return baseMember(styleId, characterLabel, initialSpBonus, accessoryIds,
                supportSkillId, latentAbilityIds, masterPassiveIds, null, null);
    }

    private static PartyMemberRequest baseMember(
            int styleId,
            String characterLabel,
            Integer initialSpBonus,
            List<Integer> accessoryIds,
            Integer supportSkillId,
            List<Integer> latentAbilityIds,
            List<Integer> masterPassiveIds,
            Double odEarringPercent,
            Boolean breakNecklace) {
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
                masterPassiveIds,
                odEarringPercent,
                breakNecklace);
    }

    @Test
    void assemblesOrbEnhancementAndExplicitElementTranscendence() {
        PartyMemberRequest m = new PartyMemberRequest(
                0, 1004208, "MTsukishiro", 0, 10, List.of(),
                false, false, false, 1,
                300.0, 300.0, 300.0, 300.0, 300.0, 300.0, 3000.0, 1000.0,
                0, List.of(), null, List.of(), List.of(), 0.0, false,
                5, 4, 3, 2, 1, 5);
        BattleSetupRequest req = new BattleSetupRequest(
                BattleMode.NORMAL, 10, List.of(m), dummyEnemy(),
                null, List.of(), List.of(), null, null, null,
                new ElementTranscendenceSetupRequest("Thunder", 45.0));
        BattleContext ctx = assembler.assemble(req);
        var orb = ctx.party().getFirst().orbEnhancement();
        assertThat(orb.skillDamageOrb()).isEqualTo(5);
        assertThat(orb.debuffOrb()).isEqualTo(4);
        assertThat(orb.attackBuffOrb()).isEqualTo(3);
        assertThat(orb.healOrb()).isEqualTo(2);
        assertThat(orb.critRateOrb()).isEqualTo(1);
        assertThat(orb.defenseOrb()).isEqualTo(5);
        assertThat(ctx.elementTranscendence().element()).isEqualTo("Thunder");
        assertThat(ctx.elementTranscendence().initialGauge()).isEqualTo(45.0);

        // 验证 BattleStateSnapshot 透传超越量表与部队同步高阶增强标记
        var sim = new com.hbr.planner.simulator.BattleSimulator();
        var state = sim.initialState(ctx);
        var snap = com.hbr.planner.server.web.BattleStateSnapshot.from(ctx, state);
        assertThat(snap.elementTranscendenceGauge()).isEqualTo(45.0);
        assertThat(snap.elementTranscendenceBurstActive()).isFalse();
        assertThat(snap.highBoostActive()).hasSize(1);
    }
}
