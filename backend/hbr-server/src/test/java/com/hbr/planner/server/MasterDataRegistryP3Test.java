package com.hbr.planner.server;

import static org.assertj.core.api.Assertions.assertThat;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledLatentAbility;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSupportSkill;
import com.hbr.planner.server.battle.BattleSetupRequest;
import com.hbr.planner.server.battle.PartyMemberRequest;
import com.hbr.planner.server.battle.SynchroSetupRequest;
import com.hbr.planner.server.data.MasterDataRegistry;
import com.hbr.planner.server.web.TurnDecisionDto;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/** P3 阶段母版注册表索引与请求 DTO 向后兼容构造器测试。 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@TestPropertySource(properties = "hbr.storage.sqlite-path=:memory:")
class MasterDataRegistryP3Test {

    @Autowired
    private MasterDataRegistry registry;

    @Test
    void lookupSupportLatentAndMasterPassiveById() {
        Optional<CompiledSupportSkill> supportSkill = registry.findSupportSkillById(272000001);
        assertThat(supportSkill).isPresent();
        assertThat(supportSkill.get().label()).isEqualTo("SupportSkill.31A.0");

        Optional<CompiledLatentAbility> latentAbility = registry.findLatentAbilityById(331000001);
        assertThat(latentAbility).isPresent();
        assertThat(latentAbility.get().label()).isEqualTo("latentAbility.CommonR.1");

        Optional<CompiledPassive> masterPassive = registry.findMasterPassiveById(46511101);
        assertThat(masterPassive).isPresent();
        assertThat(masterPassive.get().label()).isEqualTo("RKayamoriMasterlyPassiveSkill01");
    }

    @Test
    void lookupReturnsEmptyForNullOrUnknownIds() {
        assertThat(registry.findSupportSkillById(null)).isEmpty();
        assertThat(registry.findSupportSkillById(-1)).isEmpty();

        assertThat(registry.findLatentAbilityById(null)).isEmpty();
        assertThat(registry.findLatentAbilityById(-1)).isEmpty();

        assertThat(registry.findMasterPassiveById(null)).isEmpty();
        assertThat(registry.findMasterPassiveById(-1)).isEmpty();
    }

    @Test
    void battleSetupRequestSupportsLegacySevenArgConstructorAndSynchroField() {
        BattleSetupRequest legacy = new BattleSetupRequest(
                BattleMode.NORMAL,
                10,
                List.of(),
                null,
                145000108,
                List.of(),
                List.of());
        assertThat(legacy.synchro()).isNull();

        SynchroSetupRequest synchro = new SynchroSetupRequest("31A", 50.0);
        BattleSetupRequest extended = new BattleSetupRequest(
                BattleMode.NORMAL,
                10,
                List.of(),
                null,
                145000108,
                List.of(),
                List.of(),
                synchro);
        assertThat(extended.synchro()).isEqualTo(synchro);
    }

    @Test
    void partyMemberRequestSupportsLegacyEighteenArgConstructorAndP3Fields() {
        PartyMemberRequest legacy = new PartyMemberRequest(
                0,
                1001101,
                "RKayamori",
                0,
                10,
                List.of(46001102),
                false,
                false,
                false,
                1,
                100.0,
                100.0,
                100.0,
                100.0,
                100.0,
                100.0,
                1000.0,
                1000.0);
        assertThat(legacy.initialSpBonus()).isNull();
        assertThat(legacy.accessoryIds()).isNull();
        assertThat(legacy.supportSkillId()).isNull();
        assertThat(legacy.latentAbilityIds()).isNull();
        assertThat(legacy.masterPassiveIds()).isNull();

        PartyMemberRequest extended = new PartyMemberRequest(
                0,
                1001101,
                "RKayamori",
                0,
                10,
                List.of(46001102),
                false,
                false,
                false,
                1,
                100.0,
                100.0,
                100.0,
                100.0,
                100.0,
                100.0,
                1000.0,
                1000.0,
                3,
                List.of(10001),
                272000001,
                List.of(331000001),
                List.of(46511101));
        assertThat(extended.initialSpBonus()).isEqualTo(3);
        assertThat(extended.accessoryIds()).containsExactly(10001);
        assertThat(extended.supportSkillId()).isEqualTo(272000001);
        assertThat(extended.latentAbilityIds()).containsExactly(331000001);
        assertThat(extended.masterPassiveIds()).containsExactly(46511101);
    }

    @Test
    void turnDecisionDtoSupportsLegacyFourArgConstructorAndRoleAbilityActivations() {
        TurnDecisionDto legacy = new TurnDecisionDto(0, List.of(), List.of(), 0);
        assertThat(legacy.roleAbilityActivations()).isNull();

        TurnDecisionDto extended = new TurnDecisionDto(0, List.of(), List.of(), 0, List.of(1, 2));
        assertThat(extended.roleAbilityActivations()).containsExactly(1, 2);
    }
}
