package com.hbr.planner.solver;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyBaseParamIr;
import com.hbr.planner.pipeline.compile.CompiledDataReader;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.BattleSimulator;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnDecision;
import com.hbr.planner.simulator.TurnResult;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import tools.jackson.databind.json.JsonMapper;

/**
 * 黄金轮转测试的独立加载与解析工具，不依赖模拟器模块的测试构件。
 */
final class SolverGoldenTestSupport {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final List<String> GOLDEN_IDS = List.of(
            "01-normal-od3",
            "02-ex-od5",
            "03-double-atk-eternal-def",
            "04-extra-turn",
            "05a-mid-hit-dp-break",
            "05b-element-shield-hp-bars");

    private static volatile CompiledMasterData cachedMasterData;
    private static volatile List<GoldenRotationSpec> cachedSpecs;

    private SolverGoldenTestSupport() {
    }

    /** 返回全部黄金轴规格，按文件名排序缓存。 */
    static List<GoldenRotationSpec> loadGoldenSpecs() {
        List<GoldenRotationSpec> specs = cachedSpecs;
        if (specs == null) {
            synchronized (SolverGoldenTestSupport.class) {
                specs = cachedSpecs;
                if (specs == null) {
                    specs = loadGoldenSpecsUncached();
                    cachedSpecs = specs;
                }
            }
        }
        return specs;
    }

    /** 返回指定编号的黄金轴规格。 */
    static GoldenRotationSpec requireGoldenSpec(String id) {
        return loadGoldenSpecs().stream()
                .filter(spec -> spec.id().equals(id))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("找不到黄金轴: " + id));
    }

    /** 返回黄金轴标准编号列表。 */
    static List<String> goldenIds() {
        return GOLDEN_IDS;
    }

    /** 加载并缓存编译后的主数据。 */
    static CompiledMasterData loadMasterData() {
        CompiledMasterData data = cachedMasterData;
        if (data == null) {
            synchronized (SolverGoldenTestSupport.class) {
                data = cachedMasterData;
                if (data == null) {
                    try {
                        data = new CompiledDataReader().readAll(resolveDataDirectory("compiled"));
                    } catch (IOException exception) {
                        throw new UncheckedIOException("加载编译数据失败", exception);
                    }
                    cachedMasterData = data;
                }
            }
        }
        return data;
    }

    /** 将黄金轴解析为模拟器战斗上下文。 */
    static BattleContext resolveContext(GoldenRotationSpec spec) {
        return resolveContext(spec, loadMasterData());
    }

    /** 使用给定主数据将黄金轴解析为模拟器战斗上下文。 */
    static BattleContext resolveContext(GoldenRotationSpec spec, CompiledMasterData data) {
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

        List<SolverGoldenTestSupport.PartyMemberSpec> memberSpecs = new ArrayList<>(spec.party());
        memberSpecs.sort(Comparator.comparingInt(SolverGoldenTestSupport.PartyMemberSpec::memberIndex));
        List<PartyMember> party = new ArrayList<>(memberSpecs.size());
        for (SolverGoldenTestSupport.PartyMemberSpec memberSpec : memberSpecs) {
            List<SkillLoadout> skills = new ArrayList<>(memberSpec.skills().size());
            for (SolverGoldenTestSupport.SkillSpec skillSpec : memberSpec.skills()) {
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
            SolverGoldenTestSupport.StatsSpec stats = memberSpec.stats();
            SolverGoldenTestSupport.EquipmentSpec equipment = memberSpec.equipment();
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

    /** 读取黄金轴最后一条期望的累计伤害作为基线。 */
    static double baselineTotalDamage(GoldenRotationSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        if (spec.expectations().isEmpty()) {
            throw new IllegalArgumentException("黄金轴没有期望记录: " + spec.id());
        }
        return spec.expectations().getLast().cumulativeDamage();
    }

    /** 使用全新模拟器完整回放候选方案。 */
    static ReplayOutcome replay(BattleContext context, SolveCandidate candidate) {
        BattleSimulator simulator = new BattleSimulator();
        BattleRuntimeState state = simulator.initialState(context);
        double loggedDamage = 0.0;
        for (TurnDecision decision : candidate.decisions()) {
            TurnResult result = simulator.stepTurn(context, state, decision);
            for (var entry : result.log()) {
                if (entry instanceof com.hbr.planner.simulator.ActionLog actionLog) {
                    loggedDamage += actionLog.damage();
                }
            }
            state = result.state();
        }
        return new ReplayOutcome(state, loggedDamage);
    }

    private static List<GoldenRotationSpec> loadGoldenSpecsUncached() {
        Path directory = resolveDataDirectory("golden-rotations");
        try (var stream = Files.list(directory)) {
            List<Path> files = stream.filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".json"))
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .toList();
            List<GoldenRotationSpec> specs = new ArrayList<>(files.size());
            for (Path file : files) {
                specs.add(MAPPER.readValue(Files.readAllBytes(file), GoldenRotationSpec.class));
            }
            return List.copyOf(specs);
        } catch (IOException exception) {
            throw new UncheckedIOException("加载黄金轴失败", exception);
        }
    }

    private static Path resolveDataDirectory(String child) {
        Path moduleRelative = Path.of("../../data", child).normalize();
        if (Files.isDirectory(moduleRelative)) {
            return moduleRelative;
        }
        Path rootRelative = Path.of("data", child).normalize();
        if (Files.isDirectory(rootRelative)) {
            return rootRelative;
        }
        throw new IllegalStateException(
                "找不到数据目录: " + moduleRelative.toAbsolutePath() + " 或 " + rootRelative.toAbsolutePath());
    }

    private static EnemySetup resolveEnemy(GoldenRotationSpec spec, CompiledEnemy compiledEnemy) {
        EnemySetup base = EnemySetup.fromCompiled(compiledEnemy);
        SolverGoldenTestSupport.EnemySpec enemySpec = spec.enemy();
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

    /** 候选回放结果。 */
    record ReplayOutcome(BattleRuntimeState finalState, double loggedDamage) {
    }

    /** 黄金轮转 JSON 的根配置。 */
    record GoldenRotationSpec(
            String id,
            String name,
            String description,
            String expectationSource,
            String mode,
            int maxTurns,
            boolean useScoreAttackOverrides,
            List<PartyMemberSpec> party,
            EnemySpec enemy,
            List<StepSpec> steps,
            List<StepExpectation> expectations) {

        GoldenRotationSpec {
            party = party == null ? List.of() : List.copyOf(party);
            steps = steps == null ? List.of() : List.copyOf(steps);
            expectations = expectations == null ? List.of() : List.copyOf(expectations);
        }
    }

    /** 队伍成员配置。 */
    record PartyMemberSpec(
            int memberIndex,
            int styleId,
            String styleLabel,
            String characterLabel,
            String role,
            String element,
            String weaponType,
            int limitBreak,
            StatsSpec stats,
            EquipmentSpec equipment,
            List<SkillSpec> skills,
            List<Integer> passiveIds) {

        PartyMemberSpec {
            skills = skills == null ? List.of() : List.copyOf(skills);
            passiveIds = passiveIds == null ? List.of() : List.copyOf(passiveIds);
        }
    }

    /** 成员面板属性。 */
    record StatsSpec(
            int str,
            int dex,
            int con,
            int mnd,
            int wis,
            int luk,
            long maxDp,
            long maxHp) {
    }

    /** 装备与命中配置。 */
    record EquipmentSpec(boolean ring, boolean silverNecklace, boolean hpEarring, int hitCount) {
    }

    /** 技能配置。 */
    record SkillSpec(int skillId, String skillLabel, int level, int useCount) {
    }

    /** 敌人及分数挑战覆盖配置。 */
    record EnemySpec(
            int scoreAttackId,
            int battleId,
            String enemyLabel,
            Long overrideDp,
            Long overrideHp,
            Integer overrideBorder,
            Double overrideAtkRate,
            boolean useRawBars) {
    }

    /** 单步决策配置。 */
    record StepSpec(
            int stepIndex,
            String turnKind,
            int preOdLevel,
            int postOdLevel,
            List<SwapSpec> swaps,
            List<ActionSpec> actions) {

        StepSpec {
            swaps = swaps == null ? List.of() : List.copyOf(swaps);
            actions = actions == null ? List.of() : List.copyOf(actions);
        }
    }

    /** 换位配置。 */
    record SwapSpec(int posA, int posB) {
    }

    /** 行动配置。 */
    record ActionSpec(int memberIndex, int skillId, int targetIndex) {
    }

    /** 单步结算后的期望值。 */
    record StepExpectation(
            int stepIndex,
            int turn,
            int subTurn,
            String nextTurnKind,
            List<Integer> sp,
            double odGauge,
            double breakRate,
            double turnDamage,
            double cumulativeDamage,
            OptionalAssertions optionalAssertions) {

        StepExpectation {
            sp = sp == null ? List.of() : List.copyOf(sp);
        }
    }

    /** 可选状态断言。 */
    record OptionalAssertions(
            Double enemyDp,
            Double enemyHp,
            Integer barIndex,
            Boolean broken,
            Integer activeOdLevel,
            Boolean defeated,
            Integer activeBuffCount,
            String notes) {
    }
}
