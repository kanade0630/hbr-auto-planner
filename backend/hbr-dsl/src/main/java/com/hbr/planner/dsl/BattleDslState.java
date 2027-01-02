package com.hbr.planner.dsl;

import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 不可变的全局战斗状态视图。
 *
 * <p>通过 {@link Builder} 构造；{@link #withSubject(BattleUnitView)} 为纯函数，不修改原状态。
 */
public final class BattleDslState {

    /** 未指定领域时使用的默认领域名。 */
    public static final String NO_ZONE = "None";

    private final BattleUnitView subject;

    private final List<BattleUnitView> allUnits;

    private final double turn;

    private final double overDriveGauge;

    private final boolean overDrive;

    private final int enemyCount;

    private final boolean enemyCharge;

    private final double enemyChargeStep;

    private final String zone;

    private final String territory;

    private final boolean hitWeak;

    private final Set<String> targetWeakNatureElements;

    private final double targetBreakDownTurn;

    private final double breakHitCount;

    private final double removeDebuffCount;

    private final double conquestBikeLevel;

    private final double synchroGauge;

    private final double elementTranscendenceGauge;

    private final boolean highBoost;

    private final double randomValue;

    private BattleDslState(Builder builder) {
        this.subject = builder.subject == null ? BattleUnitView.empty() : builder.subject;
        // Builder.allUnits() 已完成 List.copyOf 冻结，此处直接使用避免二次拷贝。
        this.allUnits = builder.allUnits == null ? List.of() : builder.allUnits;
        this.turn = builder.turn;
        this.overDriveGauge = builder.overDriveGauge;
        this.overDrive = builder.overDrive;
        this.enemyCount = builder.enemyCount >= 0 ? builder.enemyCount : countEnemies(this.allUnits);
        this.enemyCharge = builder.enemyCharge;
        this.enemyChargeStep = builder.enemyChargeStep;
        this.zone = (builder.zone == null || builder.zone.isBlank()) ? NO_ZONE : builder.zone;
        this.territory = builder.territory;
        this.hitWeak = builder.hitWeak;
        // Builder.targetWeakNatureElements(...) 已完成单次不可变冻结，此处直接复用。
        this.targetWeakNatureElements = builder.targetWeakNatureElements == null
                ? Set.of() : builder.targetWeakNatureElements;
        this.targetBreakDownTurn = builder.targetBreakDownTurn;
        this.breakHitCount = builder.breakHitCount;
        this.removeDebuffCount = builder.removeDebuffCount;
        this.conquestBikeLevel = builder.conquestBikeLevel;
        this.synchroGauge = builder.synchroGauge;
        this.elementTranscendenceGauge = builder.elementTranscendenceGauge;
        this.highBoost = builder.highBoost;
        this.randomValue = builder.randomValue;
    }

    // JDK 不可变集合实现类，已保证不可变且无 null 元素，可直接复用引用。
    private static final Class<?> IMMUTABLE_SET_12 = Set.of("a").getClass();
    private static final Class<?> IMMUTABLE_SET_N = Set.of("a", "b", "c").getClass();

    /** 将弱点自然属性集合一次性冻结为不可变集合，避免 Builder 与构造函数双重拷贝。 */
    private static Set<String> freezeWeakElements(Set<String> source) {
        if (source == null || source.isEmpty()) {
            return Set.of();
        }
        Class<?> type = source.getClass();
        if (type == IMMUTABLE_SET_12 || type == IMMUTABLE_SET_N) {
            return source;
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(source));
    }

    /** 浅拷贝不可变状态并仅替换主体，供 CountBC 等逐单位求值零集合拷贝复用。 */
    private BattleDslState(BattleDslState source, BattleUnitView nextSubject) {
        this.subject = nextSubject == null ? BattleUnitView.empty() : nextSubject;
        this.allUnits = source.allUnits;
        this.turn = source.turn;
        this.overDriveGauge = source.overDriveGauge;
        this.overDrive = source.overDrive;
        this.enemyCount = source.enemyCount;
        this.enemyCharge = source.enemyCharge;
        this.enemyChargeStep = source.enemyChargeStep;
        this.zone = source.zone;
        this.territory = source.territory;
        this.hitWeak = source.hitWeak;
        this.targetWeakNatureElements = source.targetWeakNatureElements;
        this.targetBreakDownTurn = source.targetBreakDownTurn;
        this.breakHitCount = source.breakHitCount;
        this.removeDebuffCount = source.removeDebuffCount;
        this.conquestBikeLevel = source.conquestBikeLevel;
        this.synchroGauge = source.synchroGauge;
        this.elementTranscendenceGauge = source.elementTranscendenceGauge;
        this.highBoost = source.highBoost;
        this.randomValue = source.randomValue;
    }

    /**
     * 创建空状态的构建器。
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 全部属性为默认值的空状态。
     */
    public static BattleDslState empty() {
        return builder().build();
    }

    /**
     * 复制当前状态并替换主体单位，原状态保持不变。
     *
     * @param nextSubject 新的主体单位
     * @return 新的不可变状态
     */
    public BattleDslState withSubject(BattleUnitView nextSubject) {
        return new BattleDslState(this, nextSubject);
    }

    /**
     * 创建以当前状态为原型的构建器。
     */
    public Builder toBuilder() {
        return new Builder(this);
    }

    public BattleUnitView subject() {
        return subject;
    }

    public List<BattleUnitView> allUnits() {
        return allUnits;
    }

    public double turn() {
        return turn;
    }

    public double overDriveGauge() {
        return overDriveGauge;
    }

    public boolean overDrive() {
        return overDrive;
    }

    public int enemyCount() {
        return enemyCount;
    }

    public boolean enemyCharge() {
        return enemyCharge;
    }

    public double enemyChargeStep() {
        return enemyChargeStep;
    }

    public String zone() {
        return zone;
    }

    public String territory() {
        return territory;
    }

    public boolean hitWeak() {
        return hitWeak;
    }

    public Set<String> targetWeakNatureElements() {
        return targetWeakNatureElements;
    }

    public double targetBreakDownTurn() {
        return targetBreakDownTurn;
    }

    public double breakHitCount() {
        return breakHitCount;
    }

    public double removeDebuffCount() {
        return removeDebuffCount;
    }

    public double conquestBikeLevel() {
        return conquestBikeLevel;
    }

    public double synchroGauge() {
        return synchroGauge;
    }

    public double elementTranscendenceGauge() {
        return elementTranscendenceGauge;
    }

    public boolean highBoost() {
        return highBoost;
    }

    public double randomValue() {
        return randomValue;
    }

    /**
     * 统计敌方存活单位数量。
     */
    private static int countEnemies(List<BattleUnitView> units) {
        int count = 0;
        for (BattleUnitView unit : units) {
            if (!unit.player() && !unit.dead()) {
                count++;
            }
        }
        return count;
    }

    /**
     * {@link BattleDslState} 的可变构建器。
     */
    public static final class Builder {

        private BattleUnitView subject;

        private List<BattleUnitView> allUnits;

        private double turn;

        private double overDriveGauge;

        private boolean overDrive;

        /** 负数表示未显式覆盖，按全部单位自动统计。 */
        private int enemyCount = -1;

        private boolean enemyCharge;

        private double enemyChargeStep;

        private String zone;

        private String territory;

        private boolean hitWeak;

        // 延迟初始化，避免每次 BattleDslState.builder() 空集合分配 LinkedHashSet。
        private Set<String> targetWeakNatureElements;

        private double targetBreakDownTurn;

        private double breakHitCount;

        private double removeDebuffCount;

        private double conquestBikeLevel;

        private double synchroGauge;

        private double elementTranscendenceGauge;

        private boolean highBoost;

        private double randomValue;

        private Builder() {
        }

        private Builder(BattleDslState source) {
            this.subject = source.subject;
            this.allUnits = source.allUnits;
            this.turn = source.turn;
            this.overDriveGauge = source.overDriveGauge;
            this.overDrive = source.overDrive;
            this.enemyCount = source.enemyCount;
            this.enemyCharge = source.enemyCharge;
            this.enemyChargeStep = source.enemyChargeStep;
            this.zone = source.zone;
            this.territory = source.territory;
            this.hitWeak = source.hitWeak;
            this.targetWeakNatureElements = source.targetWeakNatureElements;
            this.targetBreakDownTurn = source.targetBreakDownTurn;
            this.breakHitCount = source.breakHitCount;
            this.removeDebuffCount = source.removeDebuffCount;
            this.conquestBikeLevel = source.conquestBikeLevel;
            this.synchroGauge = source.synchroGauge;
            this.elementTranscendenceGauge = source.elementTranscendenceGauge;
            this.highBoost = source.highBoost;
            this.randomValue = source.randomValue;
        }

        public Builder subject(BattleUnitView nextSubject) {
            this.subject = nextSubject;
            return this;
        }

        public Builder allUnits(List<BattleUnitView> nextAllUnits) {
            this.allUnits = nextAllUnits == null ? List.of() : List.copyOf(nextAllUnits);
            return this;
        }

        public Builder turn(double nextTurn) {
            this.turn = nextTurn;
            return this;
        }

        public Builder overDriveGauge(double nextOverDriveGauge) {
            this.overDriveGauge = nextOverDriveGauge;
            return this;
        }

        public Builder overDrive(boolean nextOverDrive) {
            this.overDrive = nextOverDrive;
            return this;
        }

        public Builder enemyCount(int nextEnemyCount) {
            if (nextEnemyCount < 0) {
                throw new IllegalArgumentException("enemyCount must not be negative");
            }
            this.enemyCount = nextEnemyCount;
            return this;
        }

        public Builder enemyCharge(boolean nextEnemyCharge) {
            this.enemyCharge = nextEnemyCharge;
            return this;
        }

        public Builder enemyChargeStep(double nextEnemyChargeStep) {
            this.enemyChargeStep = nextEnemyChargeStep;
            return this;
        }

        public Builder zone(String nextZone) {
            this.zone = nextZone;
            return this;
        }

        public Builder territory(String nextTerritory) {
            this.territory = nextTerritory;
            return this;
        }

        public Builder hitWeak(boolean nextHitWeak) {
            this.hitWeak = nextHitWeak;
            return this;
        }

        public Builder targetWeakNatureElements(Set<String> nextTargetWeakNatureElements) {
            this.targetWeakNatureElements = freezeWeakElements(nextTargetWeakNatureElements);
            return this;
        }

        public Builder targetBreakDownTurn(double nextTargetBreakDownTurn) {
            this.targetBreakDownTurn = nextTargetBreakDownTurn;
            return this;
        }

        public Builder breakHitCount(double nextBreakHitCount) {
            this.breakHitCount = nextBreakHitCount;
            return this;
        }

        public Builder removeDebuffCount(double nextRemoveDebuffCount) {
            this.removeDebuffCount = nextRemoveDebuffCount;
            return this;
        }

        public Builder conquestBikeLevel(double nextConquestBikeLevel) {
            this.conquestBikeLevel = nextConquestBikeLevel;
            return this;
        }

        public Builder synchroGauge(double nextSynchroGauge) {
            this.synchroGauge = nextSynchroGauge;
            return this;
        }

        public Builder elementTranscendenceGauge(double nextElementTranscendenceGauge) {
            this.elementTranscendenceGauge = nextElementTranscendenceGauge;
            return this;
        }

        public Builder highBoost(boolean nextHighBoost) {
            this.highBoost = nextHighBoost;
            return this;
        }

        /**
         * 设置随机值，必须有限且落在 {@code [0.0, 1.0)} 区间。
         */
        public Builder randomValue(double nextRandomValue) {
            if (Double.isNaN(nextRandomValue) || nextRandomValue < 0.0 || nextRandomValue >= 1.0) {
                throw new IllegalArgumentException("randomValue must be within [0.0, 1.0): " + nextRandomValue);
            }
            this.randomValue = nextRandomValue;
            return this;
        }

        /**
         * 构建不可变战斗状态。
         */
        public BattleDslState build() {
            return new BattleDslState(this);
        }
    }
}
