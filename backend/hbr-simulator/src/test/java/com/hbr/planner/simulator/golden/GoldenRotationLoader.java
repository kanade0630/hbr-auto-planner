package com.hbr.planner.simulator.golden;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.dsl.BattleUnitView;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledAccessory;
import com.hbr.planner.model.ir.CompiledCharacter;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledLatentAbility;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledScoreAttack;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.model.ir.CompiledSupportSkill;
import com.hbr.planner.model.ir.ConditionalStatBonus;
import com.hbr.planner.model.ir.DefenseUtilityMode;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyBaseParamIr;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.ScoreAttackOdOverrideIr;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.ElementTranscendenceConfig;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.ProbabilisticMode;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.SynchroConfig;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import tools.jackson.databind.json.JsonMapper;

/** 读取黄金实战轴 JSON 并解析为模拟器上下文。 */
public final class GoldenRotationLoader {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final BattleDslEvaluator DSL_EVALUATOR = new BattleDslEvaluator();

    private GoldenRotationLoader() {
    }

    /** 读取全部黄金轴，兼容仓库根目录与模块目录两种工作目录。 */
    public static List<GoldenRotationSpec> loadAll() throws IOException {
        Path moduleDirectory = Path.of("../../data/golden-rotations").normalize();
        Path rootDirectory = Path.of("data/golden-rotations").normalize();
        Path directory = Files.isDirectory(moduleDirectory) ? moduleDirectory : rootDirectory;
        return loadDirectory(directory);
    }

    /** 读取全部黄金轴的简写入口。 */
    public static List<GoldenRotationSpec> load() throws IOException {
        return loadAll();
    }

    /** 从指定目录按文件名排序读取全部黄金轴。 */
    public static List<GoldenRotationSpec> loadDirectory(Path directory) throws IOException {
        Objects.requireNonNull(directory, "directory must not be null");
        if (!Files.isDirectory(directory)) {
            throw new IOException("黄金轴目录不存在: " + directory.toAbsolutePath().normalize());
        }
        List<Path> files;
        try (var stream = Files.list(directory)) {
            files = stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
        }
        List<GoldenRotationSpec> result = new ArrayList<>(files.size());
        for (Path file : files) {
            result.add(MAPPER.readValue(Files.readAllBytes(file), GoldenRotationSpec.class));
        }
        return List.copyOf(result);
    }

    /** 将黄金轴配置解析为模拟器所需的完整战斗上下文。 */
    public static BattleContext resolveContext(GoldenRotationSpec spec, CompiledMasterData data) {
        Objects.requireNonNull(spec, "spec must not be null");
        Objects.requireNonNull(data, "data must not be null");

        Map<Integer, CompiledSkill> skillsById = new HashMap<>();
        for (CompiledSkill skill : data.skills()) {
            skillsById.putIfAbsent(skill.id(), skill);
        }
        Map<Integer, CompiledPassive> passivesById = new HashMap<>();
        for (CompiledPassive passive : data.passives()) {
            passivesById.putIfAbsent(passive.id(), passive);
        }
        Map<Integer, CompiledAccessory> accessoriesById = new HashMap<>();
        for (CompiledAccessory accessory : data.accessories()) {
            accessoriesById.putIfAbsent(accessory.id(), accessory);
        }
        Map<Integer, CompiledStyle> stylesById = new HashMap<>();
        for (CompiledStyle style : data.styles()) {
            stylesById.putIfAbsent(style.id(), style);
        }
        Map<String, CompiledCharacter> charactersByLabel = new HashMap<>();
        Map<Integer, CompiledPassive> masterPassivesById = new HashMap<>();
        for (CompiledCharacter character : data.characters()) {
            if (character.label() != null && !character.label().isBlank()) {
                charactersByLabel.putIfAbsent(character.label(), character);
            }
            for (CompiledPassive masterPassive : character.masterPassives()) {
                if (masterPassive != null) {
                    masterPassivesById.putIfAbsent(masterPassive.id(), masterPassive);
                }
            }
        }
        Map<Integer, CompiledSupportSkill> supportSkillsById = new HashMap<>();
        for (CompiledSupportSkill supportSkill : data.supportSkills()) {
            supportSkillsById.putIfAbsent(supportSkill.id(), supportSkill);
        }
        Map<Integer, CompiledLatentAbility> latentAbilitiesById = new HashMap<>();
        for (CompiledLatentAbility latentAbility : data.latentAbilities()) {
            latentAbilitiesById.putIfAbsent(latentAbility.id(), latentAbility);
        }

        List<GoldenRotationSpec.PartyMemberSpec> memberSpecs = new ArrayList<>(spec.party());
        memberSpecs.sort(Comparator.comparingInt(GoldenRotationSpec.PartyMemberSpec::memberIndex));
        List<PartyMember> party = new ArrayList<>(memberSpecs.size());
        for (GoldenRotationSpec.PartyMemberSpec memberSpec : memberSpecs) {
            List<SkillLoadout> skills = new ArrayList<>(memberSpec.skills().size());
            for (GoldenRotationSpec.SkillSpec skillSpec : memberSpec.skills()) {
                CompiledSkill skill = skillsById.get(skillSpec.skillId());
                if (skill == null) {
                    throw new IllegalArgumentException("找不到技能: " + skillSpec.skillId());
                }
                skills.add(new SkillLoadout(skill, skillSpec.level(), skillSpec.useCount()));
            }
            List<CompiledPassive> passives = new ArrayList<>(memberSpec.passiveIds().size());
            for (Integer passiveId : memberSpec.passiveIds()) {
                CompiledPassive passive = passivesById.get(passiveId);
                if (passive == null) {
                    throw new IllegalArgumentException("找不到被动: " + passiveId);
                }
                passives.add(passive);
            }
            int initialSpBonus = memberSpec.initialSpBonus() == null ? 0 : memberSpec.initialSpBonus();
            if (!memberSpec.accessoryIds().isEmpty()) {
                // 构造仅含当前成员的单体 DSL 状态，用于评估饰品条件属性加成。
                BattleDslState memberDslState = buildAccessoryDslState(memberSpec);
                for (Integer accessoryId : memberSpec.accessoryIds()) {
                    CompiledAccessory accessory = accessoriesById.get(accessoryId);
                    if (accessory == null) {
                        throw new IllegalArgumentException("找不到饰品: " + accessoryId);
                    }
                    initialSpBonus += (int) Math.round(accessory.statBonuses().getOrDefault("Sp", 0.0));
                    for (ConditionalStatBonus bonus : accessory.conditionalStatBonuses()) {
                        if (!"Sp".equalsIgnoreCase(bonus.type())) {
                            continue;
                        }
                        String condition = bonus.condition();
                        if (condition == null || condition.isBlank()
                                || DSL_EVALUATOR.evaluate(condition, memberDslState)) {
                            initialSpBonus += (int) Math.round(bonus.value());
                        }
                    }
                    for (CompiledPassive fixed : accessory.fixedPassives()) {
                        if (fixed != null && !containsPassive(passives, fixed.id())) {
                            passives.add(fixed);
                        }
                    }
                    if (!accessory.randomPassives().isEmpty()) {
                        CompiledPassive topRandomPassive = accessory.randomPassives().getLast();
                        if (topRandomPassive != null && !containsPassive(passives, topRandomPassive.id())) {
                            passives.add(topRandomPassive);
                        }
                    }
                    for (CompiledSkill orbSkill : accessory.orbSkills()) {
                        if (!hasForceOneDamageByHit(orbSkill) || containsPassive(passives, orbSkill.id())) {
                            continue;
                        }
                        passives.add(toBattleStartPassive(orbSkill));
                    }
                }
            }
            // 技能栏直接携带已精通的宝玉被动（如 46450002）时，同样包装为开局生效被动以施加状态 244000209。
            for (SkillLoadout loadout : skills) {
                CompiledSkill skill = loadout.skill();
                if (hasForceOneDamageByHit(skill) && !containsPassive(passives, skill.id())) {
                    passives.add(toBattleStartPassive(skill));
                }
            }
            // 追加养成被动（共鸣支援、潜能能力、大师被动），按 ID 去重。
            if (memberSpec.supportSkillId() != null) {
                CompiledSupportSkill supportSkill = supportSkillsById.get(memberSpec.supportSkillId());
                if (supportSkill == null) {
                    throw new IllegalArgumentException("找不到支援技能: " + memberSpec.supportSkillId());
                }
                if (!containsPassive(passives, supportSkill.id())) {
                    passives.add(new CompiledPassive(
                            supportSkill.id(),
                            supportSkill.label(),
                            supportSkill.name(),
                            supportSkill.description(),
                            supportSkill.timing(),
                            supportSkill.condition(),
                            100,
                            0,
                            0,
                            "",
                            supportSkill.parts()));
                }
            }
            for (Integer latentId : memberSpec.latentAbilityIds()) {
                CompiledLatentAbility latent = latentAbilitiesById.get(latentId);
                if (latent == null) {
                    throw new IllegalArgumentException("找不到潜能能力: " + latentId);
                }
                if (!containsPassive(passives, latent.id())) {
                    passives.add(new CompiledPassive(
                            latent.id(),
                            latent.label(),
                            latent.name(),
                            latent.description(),
                            latent.timing(),
                            latent.condition(),
                            100,
                            latent.limit(),
                            0,
                            "",
                            latent.parts()));
                }
            }
            for (Integer masterPassiveId : memberSpec.masterPassiveIds()) {
                CompiledPassive masterPassive = masterPassivesById.get(masterPassiveId);
                if (masterPassive == null) {
                    throw new IllegalArgumentException("找不到大师被动: " + masterPassiveId);
                }
                if (!containsPassive(passives, masterPassive.id())) {
                    passives.add(masterPassive);
                }
            }
            // 解析成员所属部队：优先使用显式配置，其次回退至风格和角色默认部队。
            String team = memberSpec.team();
            if (team == null || team.isBlank()) {
                CompiledStyle style = stylesById.get(memberSpec.styleId());
                if (style != null && style.team() != null && !style.team().isBlank()) {
                    team = style.team();
                } else {
                    CompiledCharacter character = charactersByLabel.get(memberSpec.characterLabel());
                    team = (character != null && character.team() != null && !character.team().isBlank())
                            ? character.team() : "";
                }
            }
            // 解析成员元素列表：未显式指定时保持与旧版单元素字段完全一致。
            List<String> elements = !memberSpec.elements().isEmpty()
                    ? memberSpec.elements()
                    : (memberSpec.element() == null || memberSpec.element().isBlank()
                            ? List.of() : List.of(memberSpec.element()));
            GoldenRotationSpec.StatsSpec stats = memberSpec.stats();
            GoldenRotationSpec.EquipmentSpec equipment = memberSpec.equipment();
            party.add(new PartyMember(
                    memberSpec.memberIndex(),
                    memberSpec.characterLabel(),
                    memberSpec.styleId(),
                    memberSpec.role(),
                    memberSpec.element(),
                    memberSpec.weaponType(),
                    new MemberStats(
                            stats.str(),
                            stats.dex(),
                            stats.con(),
                            stats.mnd(),
                            stats.wis(),
                            stats.luk(),
                            stats.maxDp(),
                            stats.maxHp()),
                    skills,
                    passives,
                    new EquipmentConfig(
                            equipment.ring(),
                            equipment.silverNecklace(),
                            equipment.hpEarring(),
                            equipment.hitCount()),
                    memberSpec.limitBreak(),
                    initialSpBonus,
                    team,
                    elements));
        }

        Map<String, CompiledEnemy> enemiesByLabel = new HashMap<>();
        for (CompiledEnemy candidate : data.enemies()) {
            if (candidate != null && candidate.label() != null) {
                enemiesByLabel.putIfAbsent(candidate.label(), candidate);
            }
        }
        CompiledEnemy compiledEnemy = enemiesByLabel.get(spec.enemy().enemyLabel());
        if (compiledEnemy == null) {
            throw new IllegalArgumentException("找不到敌人: " + spec.enemy().enemyLabel());
        }
        EnemySetup enemy = resolveEnemy(spec, compiledEnemy);
        List<EnemySetup> initialExtraEnemies = new ArrayList<>();
        for (String extraLabel : spec.enemy().initialExtraEnemyLabels()) {
            if (extraLabel == null || extraLabel.isBlank()) {
                continue;
            }
            CompiledEnemy extraCompiled = enemiesByLabel.get(extraLabel);
            if (extraCompiled == null) {
                throw new IllegalArgumentException("找不到开局额外敌人: " + extraLabel);
            }
            initialExtraEnemies.add(resolveEnemy(spec, extraCompiled));
        }
        Map<String, EnemySetup> summonCatalog = resolveSummonCatalog(
                enemy, initialExtraEnemies, spec.enemy().summonLabels(), enemiesByLabel);
        SynchroConfig synchro = (spec.synchro() == null
                || spec.synchro().team() == null
                || spec.synchro().team().isBlank())
                ? SynchroConfig.NONE
                : new SynchroConfig(spec.synchro().team(), spec.synchro().initialGauge());

        BattleMode battleMode = BattleMode.valueOf(spec.mode());
        ScoreAttackOdOverrideIr exOdOverride = resolveExOdOverride(battleMode, spec.enemy().scoreAttackId(), data);

        return new BattleContext(
                battleMode,
                data.battleConfig(),
                party,
                enemy,
                List.of(),
                StatusCatalog.from(data.specialStatuses()),
                spec.maxTurns(),
                summonCatalog,
                synchro,
                IncomingDamageMode.AVERAGE,
                ProbabilisticMode.PESSIMISTIC,
                initialExtraEnemies,
                ElementTranscendenceConfig.detectFromParty(party),
                exOdOverride);
    }

    /** 在 EX 模式下按 scoreAttackId 查找对应的 OD 覆写规则。 */
    private static ScoreAttackOdOverrideIr resolveExOdOverride(
            BattleMode mode, int scoreAttackId, CompiledMasterData data) {
        if (mode != BattleMode.EX || scoreAttackId <= 0) {
            return null;
        }
        for (CompiledScoreAttack scoreAttack : data.scoreAttacks()) {
            if (scoreAttack != null && scoreAttack.id() == scoreAttackId) {
                return scoreAttack.exOdOverride();
            }
        }
        return null;
    }

    private static Map<String, EnemySetup> resolveSummonCatalog(
            EnemySetup mainEnemy,
            List<EnemySetup> initialExtraEnemies,
            List<String> explicitSummonLabels,
            Map<String, CompiledEnemy> enemiesByLabel) {
        Map<String, EnemySetup> catalog = new LinkedHashMap<>();
        Deque<String> pending = new ArrayDeque<>();
        Set<String> seen = new LinkedHashSet<>();
        if (explicitSummonLabels != null) {
            for (String label : explicitSummonLabels) {
                if (label != null && !label.isBlank() && seen.add(label)) {
                    pending.add(label);
                }
            }
        }
        collectSummonLabelsFromSkills(mainEnemy.skills(), pending, seen);
        if (initialExtraEnemies != null) {
            for (EnemySetup extra : initialExtraEnemies) {
                if (extra != null) {
                    collectSummonLabelsFromSkills(extra.skills(), pending, seen);
                }
            }
        }
        while (!pending.isEmpty()) {
            String label = pending.poll();
            CompiledEnemy compiled = enemiesByLabel.get(label);
            if (compiled == null) {
                continue;
            }
            EnemySetup setup = EnemySetup.fromCompiled(compiled);
            catalog.put(label, setup);
            collectSummonLabelsFromSkills(setup.skills(), pending, seen);
        }
        return catalog;
    }

    private static void collectSummonLabelsFromSkills(
            List<CompiledSkill> skills,
            Deque<String> pending,
            Set<String> seen) {
        if (skills == null) {
            return;
        }
        for (CompiledSkill skill : skills) {
            if (skill == null) {
                continue;
            }
            for (CompiledSkillPart part : skill.preEffects()) {
                enqueueSummonLabel(part, pending, seen);
            }
            for (CompiledSkillPart part : skill.attackParts()) {
                enqueueSummonLabel(part, pending, seen);
            }
            for (CompiledSkillPart part : skill.postEffects()) {
                enqueueSummonLabel(part, pending, seen);
            }
        }
    }

    private static void enqueueSummonLabel(
            CompiledSkillPart part,
            Deque<String> pending,
            Set<String> seen) {
        if (part != null
                && part.primitive() instanceof EffectPrimitive.EnemyShieldAndSummon gimmick
                && gimmick.mode() == EnemyGimmickMode.SUMMON) {
            String label = part.summonEnemyLabel();
            if (label != null && !label.isBlank() && seen.add(label)) {
                pending.add(label);
            }
        }
    }

    private static EnemySetup resolveEnemy(GoldenRotationSpec spec, CompiledEnemy compiledEnemy) {
        EnemySetup base = EnemySetup.fromCompiled(compiledEnemy);
        GoldenRotationSpec.EnemySpec enemySpec = spec.enemy();
        if (!spec.useScoreAttackOverrides() || enemySpec.useRawBars()) {
            return base;
        }
        EnemyBaseParamIr compiledBase = compiledEnemy.baseParam();
        int border = enemySpec.overrideBorder() == null
                ? base.paramBorder() : enemySpec.overrideBorder();
        double atkRate = enemySpec.overrideAtkRate() == null
                ? base.atkRate() : enemySpec.overrideAtkRate();
        List<EnemyBarIr> dpBars = enemySpec.overrideDp() == null
                ? base.dpBars()
                : List.of(new EnemyBarIr("dp", enemySpec.overrideDp(), compiledEnemy.label(), false));
        List<EnemyBarIr> hpBars = enemySpec.overrideHp() == null
                ? base.hpBars()
                : List.of(new EnemyBarIr("hp", enemySpec.overrideHp(), compiledEnemy.label(), false));
        return new EnemySetup(
                compiledEnemy.label(),
                border,
                atkRate,
                compiledBase.paramDef(),
                compiledBase.paramDiffRate(),
                compiledBase.destructionRatePerHit(),
                compiledEnemy.resistances(),
                dpBars,
                hpBars,
                compiledEnemy.elementShield(),
                base.baseBreakRate(),
                base.maxBreakRate(),
                compiledBase.breakDownTurn(),
                compiledBase.odRate(),
                base.skills(),
                base.pattern());
    }

    /**
     * 判断宝玉技能是否携带「伤害值限制」能力部位。
     */
    private static boolean hasForceOneDamageByHit(CompiledSkill orbSkill) {
        for (CompiledSkillPart part : orbSkill.preEffects()) {
            if (part != null
                    && part.primitive() instanceof EffectPrimitive.DefenseUtility utility
                    && utility.mode() == DefenseUtilityMode.FORCE_ONE_DAMAGE_BY_HIT) {
                return true;
            }
        }
        return false;
    }

    /**
     * 将「伤害值限制」宝玉技能的前置效果包装为开局生效的被动，使佩戴者开局获得该能力状态。
     */
    private static CompiledPassive toBattleStartPassive(CompiledSkill orbSkill) {
        List<CompiledSkillPart> parts = new ArrayList<>();
        for (CompiledSkillPart part : orbSkill.preEffects()) {
            if (part != null
                    && part.primitive() instanceof EffectPrimitive.DefenseUtility utility
                    && utility.mode() == DefenseUtilityMode.FORCE_ONE_DAMAGE_BY_HIT) {
                parts.add(part);
            }
        }
        return new CompiledPassive(
                orbSkill.id(),
                orbSkill.label(),
                orbSkill.name(),
                orbSkill.description(),
                EffectTiming.ON_FIRST_BATTLE_START,
                "",
                100,
                0,
                0,
                "",
                parts);
    }

    /**
     * 判断被动列表中是否已存在指定编号的被动，避免同一饰品重复解析时重复包装。
     */
    private static boolean containsPassive(List<CompiledPassive> passives, int passiveId) {
        for (CompiledPassive passive : passives) {
            if (passive != null && passive.id() == passiveId) {
                return true;
            }
        }
        return false;
    }

    /** 构造用于饰品条件属性加成求值的最小单体 DSL 状态，支持多属性、Void 展开为六属性及武器属性。 */
    private static BattleDslState buildAccessoryDslState(GoldenRotationSpec.PartyMemberSpec memberSpec) {
        Set<String> natureElements = new LinkedHashSet<>();
        List<String> elements = !memberSpec.elements().isEmpty()
                ? memberSpec.elements()
                : (memberSpec.element() == null || memberSpec.element().isBlank()
                        ? List.of() : List.of(memberSpec.element()));
        for (String entry : elements) {
            if (entry == null || entry.isBlank()) {
                continue;
            }
            if ("Void".equalsIgnoreCase(entry)) {
                natureElements.add("Void");
                natureElements.add("Fire");
                natureElements.add("Ice");
                natureElements.add("Thunder");
                natureElements.add("Light");
                natureElements.add("Dark");
            } else {
                natureElements.add(entry);
            }
        }
        String weaponType = memberSpec.weaponType();
        if (weaponType != null && !weaponType.isBlank()) {
            natureElements.add(weaponType);
        }
        BattleUnitView unit = BattleUnitView.builder()
                .player(true)
                .characterId(memberSpec.characterLabel() == null ? "" : memberSpec.characterLabel())
                .role(memberSpec.role() == null ? "" : memberSpec.role())
                .natureElements(natureElements)
                .build();
        return BattleDslState.builder()
                .subject(unit)
                .allUnits(List.of(unit))
                .build();
    }
}
