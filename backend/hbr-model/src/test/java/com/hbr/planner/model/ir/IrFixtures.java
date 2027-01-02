package com.hbr.planner.model.ir;

import java.util.List;
import java.util.Map;

/**
 * 测试夹具：构建全量填充的 IR 实例，供往返与不可变性测试复用（仅测试作用域）。
 */
final class IrFixtures {

    private IrFixtures() {
    }

    static LocalizedText text() {
        return new LocalizedText("日本語名", "简体中文名", "繁體中文名");
    }

    static LocalizedText description() {
        return new LocalizedText("日本語説明", "简体中文说明", "繁體中文說明");
    }

    static MasterVersionInfo versionInfo() {
        return new MasterVersionInfo("1.2.3", "2026-01-01", "abc123sha", "v2");
    }

    static BattleConfigIr battleConfig() {
        return new BattleConfigIr(
                100,
                10,
                200,
                3,
                9,
                2.5,
                List.of(1.1, 1.2),
                List.of(2.1, 2.2),
                List.of(5, 6),
                List.of(7, 8),
                List.of(2, 3),
                List.of(4, 5),
                Map.of("funnelA", 0.5, "funnelB", 0.75),
                0.05,
                0.5,
                0.02,
                1000.0,
                0.6,
                0.9,
                2000.0,
                0.7,
                0.8);
    }

    static SpecialStatusIr specialStatus() {
        return new SpecialStatusIr(
                1, 2, "sp_label", "type", "positive", "cat", "limit",
                true, false, true, false, true, false);
    }

    static RoleAbilityIr roleAbility() {
        return new RoleAbilityIr("ra_label", "icon.png", text(), description(), text());
    }

    static EffectLifecycleIr lifecycle() {
        return new EffectLifecycleIr(true, "buff", EffectLimitType.ONLY, EffectExitCond.COUNT, List.of(1, 2));
    }

    static CompiledHit hit() {
        return new CompiledHit(7, HitPhase.BEFORE, 1.25);
    }

    static EffectPrimitive primitive() {
        return new EffectPrimitive.SkillAttack("skill_type_attack", AttackVariant.BY_TOKEN);
    }

    static CompiledSkillPart part() {
        return new CompiledSkillPart(
                "part_label",
                primitive(),
                TargetType.ALLY_ALL,
                "slash",
                List.of("fire", "slash"),
                List.of(1.0, 2.0),
                List.of(3.5),
                List.of(4, 5),
                6,
                7,
                new PartMultipliers(1.1, 2.2, 3.3),
                new StatWeights(1, 2, 3, 4, 5, 6),
                List.of(0.1, 0.2),
                List.of(hit(), new CompiledHit(8, HitPhase.AFTER, 0.5)),
                "cond_expr",
                "hit_cond_expr",
                "target_cond_expr",
                List.of("sp_a", "sp_b"),
                lifecycle());
    }

    static CostModifierIr costModifier() {
        return new CostModifierIr(12, "cond");
    }

    static CompiledSkill skill() {
        return new CompiledSkill(
                101,
                "skill_label",
                text(),
                description(),
                3,
                TargetType.SINGLE,
                ConsumeType.TOKEN,
                20,
                10,
                2,
                true,
                false,
                List.of(1, 2, 3),
                costModifier(),
                "cond",
                "iuc_cond",
                "card",
                List.of(hit()),
                List.of(part()),
                List.of(part()),
                List.of(part()));
    }

    static CompiledPassive passive() {
        return new CompiledPassive(
                201,
                "passive_label",
                text(),
                description(),
                EffectTiming.ON_BATTLE_START,
                "cond",
                50,
                3,
                1,
                "card",
                List.of(part()));
    }

    static CompiledLatentAbility latentAbility() {
        return new CompiledLatentAbility(
                301,
                "latent_label",
                "style_label",
                text(),
                description(),
                EffectTiming.ON_EVERY_TURN,
                "cond",
                2,
                List.of(part()));
    }

    static CompiledSupportSkill supportSkill() {
        return new CompiledSupportSkill(
                401,
                "support_label",
                text(),
                description(),
                EffectTiming.ON_PLAYER_TURN_START,
                "cond",
                List.of(part()));
    }

    static CompiledAccessory accessory() {
        return new CompiledAccessory(
                501,
                "acc_label",
                text(),
                description(),
                5,
                10,
                "category",
                Map.of("atk", 1.5),
                List.of(passive()),
                List.of(skill()),
                List.of(passive()),
                List.of(conditionalStatBonus()));
    }

    static ConditionalStatBonus conditionalStatBonus() {
        return new ConditionalStatBonus("Sp", 3.0, "IsAttacker()");
    }

    static CompiledBooster booster() {
        return new CompiledBooster(601, "booster_label", text(), 3, Map.of("hp", 2.5));
    }

    static CompiledChip chip() {
        return new CompiledChip(701, "chip_label", text(), 4, Map.of("def", 3.5));
    }

    static CompiledCharacter character() {
        return new CompiledCharacter(
                801,
                "char_label",
                text(),
                "team_a",
                1,
                100,
                Map.of("atk", List.of(10, 20, 30), "hp", List.of(100, 200)),
                2,
                List.of(skill()),
                List.of(passive()));
    }

    static CompiledStyle style() {
        return new CompiledStyle(
                901,
                "style_label",
                "char_label",
                text(),
                description(),
                "team_a",
                "role_a",
                "tier_s",
                "slash",
                List.of("fire", "ice"),
                true,
                "resonance_label",
                "role_ability_label",
                Map.of("atk", 100, "hp", 200),
                5,
                List.of(1, 2),
                List.of(3, 4),
                List.of(5, 6),
                Map.of("atk", 10, "hp", 20));
    }

    static EnemyBaseParamIr enemyBaseParam() {
        return new EnemyBaseParamIr(1000L, 2000L, 3, 1.5, 10, 100, 20, 2, 30, 40, 50);
    }

    static EnemyBarIr enemyBar() {
        return new EnemyBarIr("dp", 500L, "group_a", true);
    }

    static ElementShieldIr elementShield() {
        return new ElementShieldIr(0.25, 999L, List.of("fire", "ice"));
    }

    static EnemyResistancesIr resistances() {
        return EnemyResistancesIr.fromRaw(
                Map.of("fire", -50, "ice", 50), Map.of("poison", 20), true, List.of("dark"));
    }

    static EnemyPatternEntryIr patternEntry() {
        return new EnemyPatternEntryIr(1, "phase_a", 2, true, false, 100, "cond", List.of(11, 12));
    }

    static CompiledEnemy enemy() {
        return new CompiledEnemy(
                1001,
                "enemy_label",
                text(),
                enemyBaseParam(),
                resistances(),
                List.of(enemyBar()),
                List.of(enemyBar()),
                5,
                elementShield(),
                List.of(skill()),
                List.of(patternEntry()));
    }

    static ScoreAttackRuleIr scoreAttackRule() {
        return new ScoreAttackRuleIr(
                1,
                "rule_label",
                text(),
                description(),
                "rule_type",
                "target",
                3,
                2,
                4,
                5,
                6,
                List.of(EffectTiming.ON_BATTLE_START, EffectTiming.ON_EVERY_TURN),
                List.of(part()));
    }

    static ScoreAttackOdOverrideIr odOverride() {
        return new ScoreAttackOdOverrideIr(
                true,
                List.of(1.5, 2.5),
                List.of(3, 4),
                List.of(5, 6),
                3,
                List.of(100, 100),
                List.of(1200, 1200),
                List.of(2000, 2000));
    }

    static ScoreAttackBattleIr scoreAttackBattle() {
        return new ScoreAttackBattleIr(
                1,
                "battle_label",
                5,
                text(),
                1000,
                900,
                List.of("enemy_a", "enemy_b"),
                List.of(1, 2),
                List.of(100L, 200L),
                List.of(300L, 400L),
                List.of(1.5, 2.5),
                20);
    }

    static ScoreAttackCalcIr scoreAttackCalc() {
        return new ScoreAttackCalcIr(1.1, 2.2, 3, 4.4, 5, 6.6, 7.7, 8.8, 9.9, 2);
    }

    static CompiledScoreAttack scoreAttack() {
        return new CompiledScoreAttack(
                1101,
                "sa_label",
                text(),
                description(),
                scoreAttackCalc(),
                odOverride(),
                5,
                List.of(scoreAttackBattle()),
                List.of(scoreAttackRule()));
    }

    static StatefulMechanicEntry statefulMechanic() {
        return new StatefulMechanicEntry("skill_type_x", "category_y", "描述", List.of("s1", "s2"));
    }

    static AuditReportIr auditReport() {
        return new AuditReportIr(
                337,
                337,
                1234,
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(statefulMechanic()));
    }

    static CompiledMasterData masterData() {
        return new CompiledMasterData(
                versionInfo(),
                battleConfig(),
                List.of(specialStatus()),
                List.of(roleAbility()),
                List.of(character()),
                List.of(style()),
                List.of(skill()),
                List.of(passive()),
                List.of(latentAbility()),
                List.of(supportSkill()),
                List.of(accessory()),
                List.of(booster()),
                List.of(chip()),
                List.of(enemy()),
                List.of(scoreAttack()),
                auditReport());
    }
}
