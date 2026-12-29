package com.hbr.planner.simulator;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.simulator.fixtures.CompiledDataFixtures;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import org.junit.jupiter.api.Test;

class SimulatorPerformanceTest {

    private static final int WARMUP_RUNS = 5_000;
    private static final int SAMPLE_ROUNDS = 5;
    private static final int RUNS_PER_SAMPLE = 2_000;
    private static final int MEASURED_RUNS = SAMPLE_ROUNDS * RUNS_PER_SAMPLE;
    private static final int TURNS_PER_SIMULATION = 8;

    @Test
    void eightTurnSimulationThroughput() {
        CompiledMasterData data = CompiledDataFixtures.load();
        StatusCatalog catalog = CompiledDataFixtures.statusCatalog();
        CompiledSkill aliceBurst = findSkill(data, 46040204);
        CompiledSkill tojoDefenseDown = findSkill(data, 46001405);
        CompiledSkill higuchiBuff = findSkill(data, 46002409);
        CompiledSkill aoiOdCharge = findSkill(data, 46002111);
        CompiledSkill asakuraBurst = findSkill(data, 46001507);

        CompiledEnemy compiledEnemy = data.enemies().stream()
                .filter(enemy -> "STezuka_scoreattack90_f".equals(enemy.label()))
                .findFirst()
                .orElseThrow();
        EnemySetup enemy = performanceEnemy(compiledEnemy);
        List<PartyMember> party = party(aliceBurst, tojoDefenseDown, higuchiBuff, aoiOdCharge, asakuraBurst);
        BattleContext ctx = new BattleContext(
                BattleMode.NORMAL, data.battleConfig(), party, enemy, List.of(), catalog, 12);
        TurnDecision[] decisions = buildDecisions(
                aliceBurst, tojoDefenseDown, higuchiBuff, aoiOdCharge, asakuraBurst);

        BattleSimulator simulator = new BattleSimulator();

        // 先预热，避免类加载与即时编译影响正式计时
        for (int run = 0; run < WARMUP_RUNS; run++) {
            runSimulation(simulator, ctx, decisions);
        }

        long checksum = 0L;
        long totalElapsedNanos = 0L;
        double[] sampleAvgMillis = new double[SAMPLE_ROUNDS];
        // 分多轮独立采样后取中位数，避免共享 JVM 下的单次 GC 尖峰导致误报。
        for (int round = 0; round < SAMPLE_ROUNDS; round++) {
            long startNanos = System.nanoTime();
            for (int run = 0; run < RUNS_PER_SAMPLE; run++) {
                BattleRuntimeState state = runSimulation(simulator, ctx, decisions);
                checksum += state.stateHash();
                checksum += Double.doubleToLongBits(state.enemyHp());
            }
            long roundNanos = System.nanoTime() - startNanos;
            totalElapsedNanos += roundNanos;
            sampleAvgMillis[round] = (roundNanos / 1_000_000.0) / RUNS_PER_SAMPLE;
        }

        double[] sortedSamples = sampleAvgMillis.clone();
        Arrays.sort(sortedSamples);
        double medianAvgMillis = sortedSamples[SAMPLE_ROUNDS / 2];
        double totalMillis = totalElapsedNanos / 1_000_000.0;
        double overallAvgMillis = totalMillis / MEASURED_RUNS;
        double throughput = totalElapsedNanos == 0
                ? MEASURED_RUNS * 1_000_000_000.0
                : MEASURED_RUNS * 1_000_000_000.0 / totalElapsedNanos;
        // 单跑稳态 < 0.10 ms；默认 0.15 ms 配合中位数采样吸收全量 reactor 抖动，同时保留回归拦截力。
        double maxMillis = Double.parseDouble(System.getProperty("hbr.perf.maxMillis", "0.15"));

        System.out.printf(
                Locale.ROOT,
                "SimulatorPerformanceTest: warmup=%d, rounds=%dx%d, totalMs=%.2f, "
                        + "medianAvgMsPer8Turns=%.5f, overallAvgMsPer8Turns=%.5f, "
                        + "samples=%s, throughput=%.0f sims/s, checksum=%d%n",
                WARMUP_RUNS,
                SAMPLE_ROUNDS,
                RUNS_PER_SAMPLE,
                totalMillis,
                medianAvgMillis,
                overallAvgMillis,
                Arrays.toString(Arrays.stream(sampleAvgMillis)
                        .mapToObj(value -> String.format(Locale.ROOT, "%.5f", value))
                        .toArray(String[]::new)),
                throughput,
                checksum);
        assertTrue(
                medianAvgMillis < maxMillis,
                String.format(
                        Locale.ROOT,
                        "8 回合中位数平均耗时 %.5f ms 超过阈值 %.5f ms",
                        medianAvgMillis,
                        maxMillis));
    }

    private static BattleRuntimeState runSimulation(
            BattleSimulator simulator, BattleContext ctx, TurnDecision[] decisions) {
        BattleRuntimeState state = simulator.initialState(ctx);
        for (TurnDecision decision : decisions) {
            state = simulator.stepTurn(ctx, state, decision).state();
        }
        return state;
    }

    private static EnemySetup performanceEnemy(CompiledEnemy compiledEnemy) {
        EnemySetup base = EnemySetup.fromCompiled(compiledEnemy);
        return new EnemySetup(
                base.label(),
                base.paramBorder(),
                base.atkRate(),
                base.paramDef(),
                base.paramDiffRate(),
                base.destructionRatePerHit(),
                base.resistances(),
                List.of(new EnemyBarIr("dp", 500_000L, compiledEnemy.label(), false)),
                List.of(new EnemyBarIr("hp", 50_000_000L, "", false)),
                base.elementShield(),
                base.baseBreakRate(),
                base.maxBreakRate(),
                base.breakDownTurn(),
                base.odRate());
    }

    private static List<PartyMember> party(
            CompiledSkill aliceBurst,
            CompiledSkill tojoDefenseDown,
            CompiledSkill higuchiBuff,
            CompiledSkill aoiOdCharge,
            CompiledSkill asakuraBurst) {
        MemberStats stats = new MemberStats(500, 500, 500, 500, 500, 500, 20_000L, 20_000L);
        EquipmentConfig equipment = new EquipmentConfig(false, false, false, 0);
        List<PartyMember> party = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            List<SkillLoadout> skills = switch (index) {
                case 0 -> List.of(new SkillLoadout(aliceBurst, 10, 6));
                case 1 -> List.of(new SkillLoadout(tojoDefenseDown, 10, -1));
                case 2 -> List.of(new SkillLoadout(higuchiBuff, 10, 6));
                case 3 -> List.of(new SkillLoadout(aoiOdCharge, 10, -1));
                case 4 -> List.of(new SkillLoadout(asakuraBurst, 10, 6));
                default -> List.of();
            };
            party.add(new PartyMember(
                    index,
                    "member-" + index,
                    100 + index,
                    "Attacker",
                    "Fire",
                    "Slash",
                    stats,
                    skills,
                    List.of(),
                    equipment,
                    3));
        }
        return party;
    }

    private static TurnDecision[] buildDecisions(
            CompiledSkill aliceBurst,
            CompiledSkill tojoDefenseDown,
            CompiledSkill higuchiBuff,
            CompiledSkill aoiOdCharge,
            CompiledSkill asakuraBurst) {
        // 初始顺序 [0,1,2,3,4,5]，每回合自然回复 2 点 SP
        return new TurnDecision[] {
            // T1：前排 0/1/2 普攻，SP 变为 3，累积 OD
            new TurnDecision(
                    0,
                    List.of(),
                    List.of(
                            new ActionChoice(0, -1, -1),
                            new ActionChoice(1, -1, -1),
                            new ActionChoice(2, -1, -1)),
                    0),
            // T2：前排 0/1/2 普攻，SP 变为 5
            new TurnDecision(
                    0,
                    List.of(),
                    List.of(
                            new ActionChoice(0, -1, -1),
                            new ActionChoice(1, -1, -1),
                            new ActionChoice(2, -1, -1)),
                    0),
            // T3：前排 0/1/2 普攻，SP 变为 7
            new TurnDecision(
                    0,
                    List.of(),
                    List.of(
                            new ActionChoice(0, -1, -1),
                            new ActionChoice(1, -1, -1),
                            new ActionChoice(2, -1, -1)),
                    0),
            // T4：前排 0/1/2 普攻，SP 变为 9
            new TurnDecision(
                    0,
                    List.of(),
                    List.of(
                            new ActionChoice(0, -1, -1),
                            new ActionChoice(1, -1, -1),
                            new ActionChoice(2, -1, -1)),
                    0),
            // T5：回复后 SP=11；换入 3，前排 [0,1,3]
            // 1 降防（11-8=3），3 充 OD（11-10=1 且 +100%），0 普攻
            new TurnDecision(
                    0,
                    List.of(new SwapOp(2, 3)),
                    List.of(
                            new ActionChoice(1, tojoDefenseDown.id(), -1),
                            new ActionChoice(3, aoiOdCharge.id(), -1),
                            new ActionChoice(0, -1, -1)),
                    0),
            // T6：自然回复后前置 OD1 再全队 +5（18/10/18/8/18/18）
            // 换位后前排 [0,2,3]；2 给 0 加攻（18-9=9），0 施放 10H 火单体
            new TurnDecision(
                    1,
                    List.of(new SwapOp(1, 3)),
                    List.of(
                            new ActionChoice(2, higuchiBuff.id(), 0),
                            new ActionChoice(0, aliceBurst.id(), -1),
                            new ActionChoice(3, -1, -1)),
                    0),
            // T7：回复后成员 4 的 SP=20；换入 4，前排 [0,2,4]
            // 4 施放 10H 火群（20-14=6），2 与 0 普攻
            new TurnDecision(
                    0,
                    List.of(new SwapOp(2, 4)),
                    List.of(
                            new ActionChoice(4, asakuraBurst.id(), -1),
                            new ActionChoice(2, -1, -1),
                            new ActionChoice(0, -1, -1)),
                    0),
            // T8：回复后成员 1 的 SP=14；换位后前排 [0,1,4]
            // 1 再次降防（14-8=6），0 与 4 普攻
            new TurnDecision(
                    0,
                    List.of(new SwapOp(1, 3)),
                    List.of(
                            new ActionChoice(1, tojoDefenseDown.id(), -1),
                            new ActionChoice(0, -1, -1),
                            new ActionChoice(4, -1, -1)),
                    0),
        };
    }

    private static CompiledSkill findSkill(CompiledMasterData data, int id) {
        Predicate<CompiledSkill> matchesId = skill -> skill.id() == id;
        return data.skills().stream()
                .filter(matchesId)
                .findFirst()
                .orElseThrow();
    }
}
