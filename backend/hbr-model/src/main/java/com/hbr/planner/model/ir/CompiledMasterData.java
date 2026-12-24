package com.hbr.planner.model.ir;

import java.util.List;

/**
 * 不可变编译产物总入口。
 *
 * <p>聚合母版版本信息、战斗配置、全部实体编译产物与审计报告。
 */
public record CompiledMasterData(
        MasterVersionInfo versionInfo,
        BattleConfigIr battleConfig,
        List<SpecialStatusIr> specialStatuses,
        List<RoleAbilityIr> roleAbilities,
        List<CompiledCharacter> characters,
        List<CompiledStyle> styles,
        List<CompiledSkill> skills,
        List<CompiledPassive> passives,
        List<CompiledLatentAbility> latentAbilities,
        List<CompiledSupportSkill> supportSkills,
        List<CompiledAccessory> accessories,
        List<CompiledBooster> boosters,
        List<CompiledChip> chips,
        List<CompiledEnemy> enemies,
        List<CompiledScoreAttack> scoreAttacks,
        AuditReportIr auditReport) {

    public CompiledMasterData {
        specialStatuses = IrCollections.copyList(specialStatuses);
        roleAbilities = IrCollections.copyList(roleAbilities);
        characters = IrCollections.copyList(characters);
        styles = IrCollections.copyList(styles);
        skills = IrCollections.copyList(skills);
        passives = IrCollections.copyList(passives);
        latentAbilities = IrCollections.copyList(latentAbilities);
        supportSkills = IrCollections.copyList(supportSkills);
        accessories = IrCollections.copyList(accessories);
        boosters = IrCollections.copyList(boosters);
        chips = IrCollections.copyList(chips);
        enemies = IrCollections.copyList(enemies);
        scoreAttacks = IrCollections.copyList(scoreAttacks);
    }
}
