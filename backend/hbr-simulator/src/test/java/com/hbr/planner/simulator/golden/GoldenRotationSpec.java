package com.hbr.planner.simulator.golden;

import com.fasterxml.jackson.annotation.JsonSetter;
import com.fasterxml.jackson.annotation.Nulls;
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
        List<StepExpectation> expectations,
        SynchroSpec synchro) {

    public GoldenRotationSpec {
        party = immutableList(party);
        steps = immutableList(steps);
        expectations = immutableList(expectations);
    }

    /** 向后兼容的 11 参数构造器，部队同步率配置默认为空。 */
    public GoldenRotationSpec(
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
        this(
                id,
                name,
                description,
                expectationSource,
                mode,
                maxTurns,
                useScoreAttackOverrides,
                party,
                enemy,
                steps,
                expectations,
                null);
    }

    /** 部队同步率配置。 */
    public record SynchroSpec(String team, double initialGauge) {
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
            List<Integer> passiveIds,
            Integer initialSpBonus,
            List<Integer> accessoryIds,
            String team,
            List<String> elements,
            Integer supportSkillId,
            List<Integer> latentAbilityIds,
            List<Integer> masterPassiveIds) {

        public PartyMemberSpec {
            skills = immutableList(skills);
            passiveIds = immutableList(passiveIds);
            accessoryIds = immutableList(accessoryIds);
            team = team == null ? "" : team;
            elements = immutableList(elements);
            latentAbilityIds = immutableList(latentAbilityIds);
            masterPassiveIds = immutableList(masterPassiveIds);
        }

        /** 向后兼容的 14 参数构造器，部队标签、元素列表与养成被动默认为空。 */
        public PartyMemberSpec(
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
                List<Integer> passiveIds,
                Integer initialSpBonus,
                List<Integer> accessoryIds) {
            this(
                    memberIndex,
                    styleId,
                    styleLabel,
                    characterLabel,
                    role,
                    element,
                    weaponType,
                    limitBreak,
                    stats,
                    equipment,
                    skills,
                    passiveIds,
                    initialSpBonus,
                    accessoryIds,
                    "",
                    List.of(),
                    null,
                    List.of(),
                    List.of());
        }

        /** 向后兼容的 12 参数构造器，初始 SP 加成、饰品列表及养成字段默认为空。 */
        public PartyMemberSpec(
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
            this(
                    memberIndex,
                    styleId,
                    styleLabel,
                    characterLabel,
                    role,
                    element,
                    weaponType,
                    limitBreak,
                    stats,
                    equipment,
                    skills,
                    passiveIds,
                    null,
                    List.of(),
                    "",
                    List.of(),
                    null,
                    List.of(),
                    List.of());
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
            boolean useRawBars,
            List<String> summonLabels,
            List<String> initialExtraEnemyLabels) {

        public EnemySpec {
            summonLabels = immutableList(summonLabels);
            initialExtraEnemyLabels = immutableList(initialExtraEnemyLabels);
        }

        /** 向后兼容的 9 参数构造器，开局额外敌人标签列表默认为空。 */
        public EnemySpec(
                int scoreAttackId,
                int battleId,
                String enemyLabel,
                Long overrideDp,
                Long overrideHp,
                Integer overrideBorder,
                Double overrideAtkRate,
                boolean useRawBars,
                List<String> summonLabels) {
            this(
                    scoreAttackId,
                    battleId,
                    enemyLabel,
                    overrideDp,
                    overrideHp,
                    overrideBorder,
                    overrideAtkRate,
                    useRawBars,
                    summonLabels,
                    List.of());
        }

        /** 向后兼容的 8 参数构造器，召唤与开局额外敌人标签列表默认为空。 */
        public EnemySpec(
                int scoreAttackId,
                int battleId,
                String enemyLabel,
                Long overrideDp,
                Long overrideHp,
                Integer overrideBorder,
                Double overrideAtkRate,
                boolean useRawBars) {
            this(
                    scoreAttackId,
                    battleId,
                    enemyLabel,
                    overrideDp,
                    overrideHp,
                    overrideBorder,
                    overrideAtkRate,
                    useRawBars,
                    List.of(),
                    List.of());
        }
    }

    /** 单步回合决策配置。 */
    public record StepSpec(
            int stepIndex,
            String turnKind,
            int preOdLevel,
            int postOdLevel,
            List<SwapSpec> swaps,
            List<ActionSpec> actions,
            List<Integer> roleAbilityActivations) {

        public StepSpec {
            swaps = immutableList(swaps);
            actions = immutableList(actions);
            roleAbilityActivations = immutableList(roleAbilityActivations);
        }

        /** 向后兼容的 6 参数构造器，角色能力激活列表默认为空。 */
        public StepSpec(
                int stepIndex,
                String turnKind,
                int preOdLevel,
                int postOdLevel,
                List<SwapSpec> swaps,
                List<ActionSpec> actions) {
            this(stepIndex, turnKind, preOdLevel, postOdLevel, swaps, actions, List.of());
        }
    }

    /** 前后排换位配置。 */
    public record SwapSpec(int posA, int posB) {
    }

    /**
     * 成员行动配置。
     *
     * @param selectedElement  技能子选项选取的属性（如沉浸属性），缺省为空串
     * @param damageLimiterOn  是否开启伤害值限制；缺省该字段的旧 JSON 必须反序列化为 false
     */
    public record ActionSpec(
            int memberIndex,
            int skillId,
            int targetIndex,
            String selectedElement,
            @JsonSetter(nulls = Nulls.AS_EMPTY) boolean damageLimiterOn) {

        public ActionSpec {
            selectedElement = selectedElement == null ? "" : selectedElement.trim();
        }

        /** 向后兼容的 3 参数构造器，选取属性默认取空串且不开启伤害值限制。 */
        public ActionSpec(int memberIndex, int skillId, int targetIndex) {
            this(memberIndex, skillId, targetIndex, "", false);
        }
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
