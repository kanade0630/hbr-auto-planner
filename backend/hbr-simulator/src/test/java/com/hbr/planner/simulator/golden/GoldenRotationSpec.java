package com.hbr.planner.simulator.golden;

import java.util.List;

/** 黄金实战轴 JSON 的不可变数据模型。 */
public record GoldenRotationSpec(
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

    public GoldenRotationSpec {
        party = immutableList(party);
        steps = immutableList(steps);
        expectations = immutableList(expectations);
    }

    /** 队伍成员配置。 */
    public record PartyMemberSpec(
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

        public PartyMemberSpec {
            skills = immutableList(skills);
            passiveIds = immutableList(passiveIds);
        }
    }

    /** 成员面板属性。 */
    public record StatsSpec(
            int str,
            int dex,
            int con,
            int mnd,
            int wis,
            int luk,
            long maxDp,
            long maxHp) {
    }

    /** 饰品与命中数配置。 */
    public record EquipmentSpec(boolean ring, boolean silverNecklace, boolean hpEarring, int hitCount) {
    }

    /** 技能与可用次数配置。 */
    public record SkillSpec(int skillId, String skillLabel, int level, int useCount) {
    }

    /** 敌人及分数挑战覆盖配置。 */
    public record EnemySpec(
            int scoreAttackId,
            int battleId,
            String enemyLabel,
            Long overrideDp,
            Long overrideHp,
            Integer overrideBorder,
            Double overrideAtkRate,
            boolean useRawBars) {
    }

    /** 单步回合决策配置。 */
    public record StepSpec(
            int stepIndex,
            String turnKind,
            int preOdLevel,
            int postOdLevel,
            List<SwapSpec> swaps,
            List<ActionSpec> actions) {

        public StepSpec {
            swaps = immutableList(swaps);
            actions = immutableList(actions);
        }
    }

    /** 前后排换位配置。 */
    public record SwapSpec(int posA, int posB) {
    }

    /** 成员行动配置。 */
    public record ActionSpec(int memberIndex, int skillId, int targetIndex) {
    }

    /** 单步结算后的核心期望值。 */
    public record StepExpectation(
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

        public StepExpectation {
            sp = immutableList(sp);
        }
    }

    /** 可选的状态断言，未设置的字段为 null。 */
    public record OptionalAssertions(
            Double enemyDp,
            Double enemyHp,
            Integer barIndex,
            Boolean broken,
            Integer activeOdLevel,
            Boolean defeated,
            Integer activeBuffCount,
            String notes) {
    }

    private static <T> List<T> immutableList(List<T> values) {
        return values == null ? List.of() : List.copyOf(values);
    }
}
