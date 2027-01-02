package com.hbr.planner.simulator;

/**
 * 部队同步率（Synchro）机制配置。
 *
 * @param team         生效的部队标签；为空白表示未启用同步率
 * @param initialGauge 初始同步率数值，自动夹紧至 {@code [0, MAX_GAUGE]}
 */
public record SynchroConfig(String team, double initialGauge) {

    /** 未启用同步率的默认空配置。 */
    public static final SynchroConfig NONE = new SynchroConfig("", 0.0);

    /** 同步率上限（1000%）。 */
    public static final double MAX_GAUGE = 1000.0;

    /** 同步部队成员每次行动的基础同步率增量。 */
    public static final double ACTION_GAIN = 50.0;

    /** 同步部队成员执行普通攻击时的额外同步率增量。 */
    public static final double NORMAL_ATTACK_BONUS = 9.0;

    /** 同步部队成员技能每段有效命中的同步率增量。 */
    public static final double HIT_GAIN = 3.0;

    /** 首次达成满同步率时回复的 OD 槽量。 */
    public static final double FULL_OD_BONUS = 100.0;

    /** 满同步率提供的全属性加成上限。 */
    public static final double MAX_ALL_STAT_BONUS = 50.0;

    /** 同步部队成员常规 SP 技能的消耗减免。 */
    public static final int SP_COST_REDUCTION = 1;

    /** 爆裂状态提供的暴击伤害加成（百分点，作为普通暴伤 [单独发动] 参与竞争）。 */
    public static final double BURST_CRIT_DAMAGE_BONUS = 100.0;

    /** 爆裂状态提供的破坏率上限加成（小数倍率，与强击破/超倒下/元素超越爆裂互斥不叠加）。 */
    public static final double BURST_BREAK_RATE_CAP_BONUS = 3.0;

    /** 任意我方角色实际受到伤害时按当前同步率扣除的比例（每次实际受击 -2%）。 */
    public static final double DAMAGE_TAKEN_LOSS_RATE = 0.02;

    /** 规范化部队名并校验、夹紧初始同步率。 */
    public SynchroConfig {
        team = team == null ? "" : team.trim();
        if (!Double.isFinite(initialGauge) || initialGauge < 0.0) {
            throw new IllegalArgumentException("initialGauge 必须为非负有限数值: " + initialGauge);
        }
        initialGauge = Math.min(MAX_GAUGE, initialGauge);
    }

    /** 判断同步率机制是否已启用。 */
    public boolean isActive() {
        return !team.isBlank();
    }

    /**
     * 计算指定同步率对应的全属性加成。
     *
     * @param gauge 当前同步率
     * @return 向下取整后的全属性加成，范围 {@code [0, 50]}
     */
    public static int allStatBonus(double gauge) {
        return (int) Math.floor(
                MAX_ALL_STAT_BONUS * Math.min(MAX_GAUGE, Math.max(0.0, gauge)) / MAX_GAUGE);
    }
}
