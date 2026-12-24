package com.hbr.planner.simulator.golden;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyBaseParamIr;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import tools.jackson.databind.json.JsonMapper;

/** 读取黄金实战轴 JSON 并解析为模拟器上下文。 */
public final class GoldenRotationLoader {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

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
                    memberSpec.limitBreak()));
        }

        CompiledEnemy compiledEnemy = data.enemies().stream()
                .filter(enemy -> Objects.equals(enemy.label(), spec.enemy().enemyLabel()))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        "找不到敌人: " + spec.enemy().enemyLabel()));
        EnemySetup enemy = resolveEnemy(spec, compiledEnemy);

        return new BattleContext(
                BattleMode.valueOf(spec.mode()),
                data.battleConfig(),
                party,
                enemy,
                List.of(),
                StatusCatalog.from(data.specialStatuses()),
                spec.maxTurns());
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
                compiledBase.initialDestructionRate(),
                compiledBase.maxDestructionRate(),
                compiledBase.breakDownTurn(),
                compiledBase.odRate());
    }
}
