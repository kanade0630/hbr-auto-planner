package com.hbr.planner.dsl;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 战斗单位的不可变只读视图。
 *
 * <p>所有集合与映射在构造时做不可变防御性拷贝；通过 {@link Builder} 构造。
 */
public final class BattleUnitView {

    /** 角色职责：攻击者。 */
    public static final String ROLE_ATTACKER = "Attacker";

    /** 角色职责：破坏者。 */
    public static final String ROLE_BREAKER = "Breaker";

    /** 角色职责：增益者。 */
    public static final String ROLE_BUFFER = "Buffer";

    /** 角色职责：减益者。 */
    public static final String ROLE_DEBUFFER = "Debuffer";

    /** 角色职责：防御者。 */
    public static final String ROLE_DEFENDER = "Defender";

    /** 角色职责：治疗者。 */
    public static final String ROLE_HEALER = "Healer";

    /** 角色职责：爆破者。 */
    public static final String ROLE_BLASTER = "Blaster";

    private final String characterId;

    private final String teamId;

    private final String role;

    private final boolean player;

    private final boolean front;

    private final boolean dead;

    private final boolean broken;

    private final boolean charging;

    private final boolean reinforcedMode;

    private final boolean attackNormal;

    private final double consumeSp;

    private final double dpRate;

    private final double damageRate;

    private final double sp;

    private final double ep;

    private final double token;

    private final double breakDownTurn;

    private final double hpIndex;

    private final double fireMarkLevel;

    private final double iceMarkLevel;

    private final double lightMarkLevel;

    private final double thunderMarkLevel;

    private final double darkMarkLevel;

    private final double infantilizedLevel;

    private final double moraleLevel;

    private final double motivationLevel;

    private final Set<String> natureElements;

    private final Set<String> weakElements;

    private final Set<String> skills;

    private final Map<String, Integer> playedSkillCounts;

    private final Map<String, Integer> additionalHitCounts;

    private final Map<Integer, Integer> specialStatusCounts;

    private final Map<Integer, Integer> specialStatusIconCounts;

    private BattleUnitView(Builder builder) {
        this(builder.characterId, builder.teamId, builder.role, builder.player, builder.front,
                builder.dead, builder.broken, builder.charging, builder.reinforcedMode,
                builder.attackNormal, builder.consumeSp, builder.dpRate, builder.damageRate,
                builder.sp, builder.ep, builder.token, builder.breakDownTurn, builder.hpIndex,
                builder.fireMarkLevel, builder.iceMarkLevel, builder.lightMarkLevel,
                builder.thunderMarkLevel, builder.darkMarkLevel, builder.infantilizedLevel,
                builder.moraleLevel, builder.motivationLevel, builder.natureElements,
                builder.weakElements, builder.skills, builder.playedSkillCounts,
                builder.additionalHitCounts, builder.specialStatusCounts,
                builder.specialStatusIconCounts);
    }

    private BattleUnitView(
            String characterId,
            String teamId,
            String role,
            boolean player,
            boolean front,
            boolean dead,
            boolean broken,
            boolean charging,
            boolean reinforcedMode,
            boolean attackNormal,
            double consumeSp,
            double dpRate,
            double damageRate,
            double sp,
            double ep,
            double token,
            double breakDownTurn,
            double hpIndex,
            double fireMarkLevel,
            double iceMarkLevel,
            double lightMarkLevel,
            double thunderMarkLevel,
            double darkMarkLevel,
            double infantilizedLevel,
            double moraleLevel,
            double motivationLevel,
            Set<String> natureElements,
            Set<String> weakElements,
            Set<String> skills,
            Map<String, Integer> playedSkillCounts,
            Map<String, Integer> additionalHitCounts,
            Map<Integer, Integer> specialStatusCounts,
            Map<Integer, Integer> specialStatusIconCounts) {
        this.characterId = characterId;
        this.teamId = teamId;
        this.role = role;
        this.player = player;
        this.front = front;
        this.dead = dead;
        this.broken = broken;
        this.charging = charging;
        this.reinforcedMode = reinforcedMode;
        this.attackNormal = attackNormal;
        this.consumeSp = consumeSp;
        this.dpRate = dpRate;
        this.damageRate = damageRate;
        this.sp = sp;
        this.ep = ep;
        this.token = token;
        this.breakDownTurn = breakDownTurn;
        this.hpIndex = hpIndex;
        this.fireMarkLevel = fireMarkLevel;
        this.iceMarkLevel = iceMarkLevel;
        this.lightMarkLevel = lightMarkLevel;
        this.thunderMarkLevel = thunderMarkLevel;
        this.darkMarkLevel = darkMarkLevel;
        this.infantilizedLevel = infantilizedLevel;
        this.moraleLevel = moraleLevel;
        this.motivationLevel = motivationLevel;
        this.natureElements = natureElements == null ? Set.of() : natureElements;
        this.weakElements = weakElements == null ? Set.of() : weakElements;
        this.skills = skills == null ? Set.of() : skills;
        this.playedSkillCounts = playedSkillCounts == null ? Map.of() : playedSkillCounts;
        this.additionalHitCounts = additionalHitCounts == null ? Map.of() : additionalHitCounts;
        this.specialStatusCounts = specialStatusCounts == null ? Map.of() : specialStatusCounts;
        this.specialStatusIconCounts = specialStatusIconCounts == null
                ? Map.of() : specialStatusIconCounts;
    }

    /**
     * 直接构造我方单位只读视图（敌方专属字段取默认值），避免热路径分配大型 {@link Builder} 对象。
     * 集合与映射参数的冻结语义与 {@link Builder} 对应 setter 完全一致。
     */
    public static BattleUnitView ofPlayer(
            String characterId,
            String teamId,
            String role,
            boolean front,
            boolean dead,
            boolean charging,
            boolean attackNormal,
            double consumeSp,
            double dpRate,
            double sp,
            double ep,
            double token,
            double fireMarkLevel,
            double iceMarkLevel,
            double lightMarkLevel,
            double thunderMarkLevel,
            double darkMarkLevel,
            double infantilizedLevel,
            double moraleLevel,
            double motivationLevel,
            boolean reinforcedMode,
            Set<String> natureElements,
            Set<String> skills,
            Map<String, Integer> playedSkillCounts,
            Map<String, Integer> additionalHitCounts,
            Map<Integer, Integer> specialStatusCounts,
            Map<Integer, Integer> specialStatusIconCounts) {
        return new BattleUnitView(
                characterId, teamId, role, true, front, dead, false, charging, reinforcedMode,
                attackNormal, consumeSp, dpRate, 0.0, sp, ep, token, 0.0, 0.0,
                fireMarkLevel, iceMarkLevel, lightMarkLevel, thunderMarkLevel, darkMarkLevel,
                infantilizedLevel, moraleLevel, motivationLevel,
                freezeSet(natureElements), null, freezeSet(skills), freezeMap(playedSkillCounts),
                freezeMap(additionalHitCounts), freezeMap(specialStatusCounts),
                freezeMap(specialStatusIconCounts));
    }

    /**
     * 直接构造敌方单位只读视图（我方专属字段取默认值），避免热路径分配大型 {@link Builder} 对象。
     * 集合与映射参数的冻结语义与 {@link Builder} 对应 setter 完全一致。
     */
    public static BattleUnitView ofEnemy(
            String characterId,
            boolean dead,
            boolean broken,
            double breakDownTurn,
            double infantilizedLevel,
            double hpIndex,
            double damageRate,
            double dpRate,
            Set<String> weakElements,
            Map<Integer, Integer> specialStatusCounts,
            Map<Integer, Integer> specialStatusIconCounts) {
        return new BattleUnitView(
                characterId, null, null, false, false, dead, broken, false, false,
                false, 0.0, dpRate, damageRate, 0.0, 0.0, 0.0, breakDownTurn, hpIndex,
                0.0, 0.0, 0.0, 0.0, 0.0, infantilizedLevel, 0.0, 0.0,
                null, freezeSet(weakElements), null, null, null,
                freezeMap(specialStatusCounts), freezeMap(specialStatusIconCounts));
    }

    /**
     * 创建空单位的构建器。
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 创建以当前单位为原型的构建器。
     */
    public Builder toBuilder() {
        return new Builder(this);
    }

    /**
     * 全部属性为默认值的空单位。
     */
    public static BattleUnitView empty() {
        return builder().build();
    }

    public String characterId() {
        return characterId;
    }

    public String teamId() {
        return teamId;
    }

    public String role() {
        return role;
    }

    public boolean player() {
        return player;
    }

    public boolean front() {
        return front;
    }

    public boolean dead() {
        return dead;
    }

    public boolean broken() {
        return broken;
    }

    public boolean charging() {
        return charging;
    }

    public boolean reinforcedMode() {
        return reinforcedMode;
    }

    public boolean attackNormal() {
        return attackNormal;
    }

    public double consumeSp() {
        return consumeSp;
    }

    public double dpRate() {
        return dpRate;
    }

    public double damageRate() {
        return damageRate;
    }

    public double sp() {
        return sp;
    }

    public double ep() {
        return ep;
    }

    public double token() {
        return token;
    }

    public double breakDownTurn() {
        return breakDownTurn;
    }

    public double hpIndex() {
        return hpIndex;
    }

    public double fireMarkLevel() {
        return fireMarkLevel;
    }

    public double iceMarkLevel() {
        return iceMarkLevel;
    }

    public double lightMarkLevel() {
        return lightMarkLevel;
    }

    public double thunderMarkLevel() {
        return thunderMarkLevel;
    }

    public double darkMarkLevel() {
        return darkMarkLevel;
    }

    public double infantilizedLevel() {
        return infantilizedLevel;
    }

    public double moraleLevel() {
        return moraleLevel;
    }

    public double motivationLevel() {
        return motivationLevel;
    }

    public Set<String> natureElements() {
        return natureElements;
    }

    public Set<String> weakElements() {
        return weakElements;
    }

    public Set<String> skills() {
        return skills;
    }

    public Map<String, Integer> playedSkillCounts() {
        return playedSkillCounts;
    }

    public Map<String, Integer> additionalHitCounts() {
        return additionalHitCounts;
    }

    public Map<Integer, Integer> specialStatusCounts() {
        return specialStatusCounts;
    }

    public Map<Integer, Integer> specialStatusIconCounts() {
        return specialStatusIconCounts;
    }

    /**
     * 判断职责是否匹配，忽略大小写。
     */
    public boolean hasRole(String expectedRole) {
        return expectedRole != null && role != null && role.equalsIgnoreCase(expectedRole);
    }

    /**
     * 判断是否拥有指定技能。
     */
    public boolean hasSkill(String skillId) {
        return skillId != null && skills.contains(skillId);
    }

    /**
     * 判断是否具备指定自然属性。
     */
    public boolean hasNatureElement(String element) {
        return element != null && natureElements.contains(element);
    }

    /**
     * 判断是否具备指定弱点属性。
     */
    public boolean hasWeakElement(String element) {
        return element != null && weakElements.contains(element);
    }

    /**
     * 读取技能已使用次数，缺失时返回 0。
     */
    public int playedSkillCount(String skillId) {
        return playedSkillCounts.getOrDefault(skillId, 0);
    }

    /**
     * 读取追加命中次数，缺失时返回 0。
     */
    public int additionalHitCount(String key) {
        return additionalHitCounts.getOrDefault(key, 0);
    }

    /**
     * 读取指定类型的特殊状态层数，缺失时返回 0。
     */
    public int specialStatusCount(int type) {
        return specialStatusCounts.getOrDefault(type, 0);
    }

    /**
     * 读取指定类型的特殊状态图标数，缺失时返回 0。
     */
    public int specialStatusIconCount(int type) {
        return specialStatusIconCounts.getOrDefault(type, 0);
    }

    /** JDK 不可变集合/映射运行时类型，用于在防御性拷贝中直接复用已不可变实例。 */
    private static final Class<?> IMMUTABLE_SET_12 = Set.of("").getClass();
    private static final Class<?> IMMUTABLE_SET_N = Set.of("a", "b", "c").getClass();
    private static final Class<?> IMMUTABLE_MAP_1 = Map.of("", 0).getClass();
    private static final Class<?> IMMUTABLE_MAP_N = Map.of("a", 0, "b", 1).getClass();

    /**
     * 对输入集合做一次性不可变防御性拷贝；null 或空集合返回 null（在 {@code build()} 中转为 {@code Set.of()}），
     * 保留多元素迭代顺序并兼容 null 元素。
     */
    private static <T> Set<T> freezeSet(Set<T> source) {
        if (source == null || source.isEmpty()) {
            return null;
        }
        Class<?> type = source.getClass();
        if (type == IMMUTABLE_SET_12 || type == IMMUTABLE_SET_N) {
            return source;
        }
        if (source.size() == 1) {
            T only = source.iterator().next();
            return only != null ? Set.of(only) : Collections.singleton(null);
        }
        return Collections.unmodifiableSet(new LinkedHashSet<>(source));
    }

    /**
     * 对输入映射做一次性不可变防御性拷贝；null 或空映射返回 null（在 {@code build()} 中转为 {@code Map.of()}），
     * 保留多条目迭代顺序并兼容 null 键值。
     */
    private static <K, V> Map<K, V> freezeMap(Map<K, V> source) {
        if (source == null || source.isEmpty()) {
            return null;
        }
        Class<?> type = source.getClass();
        if (type == IMMUTABLE_MAP_1 || type == IMMUTABLE_MAP_N) {
            return source;
        }
        if (source.size() == 1) {
            Map.Entry<K, V> entry = source.entrySet().iterator().next();
            K key = entry.getKey();
            V value = entry.getValue();
            return (key != null && value != null) ? Map.of(key, value) : Collections.singletonMap(key, value);
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(source));
    }

    /**
     * {@link BattleUnitView} 的可变构建器。
     */
    public static final class Builder {

        private String characterId;

        private String teamId;

        private String role;

        private boolean player;

        private boolean front;

        private boolean dead;

        private boolean broken;

        private boolean charging;

        private boolean reinforcedMode;

        private boolean attackNormal;

        private double consumeSp;

        private double dpRate;

        private double damageRate;

        private double sp;

        private double ep;

        private double token;

        private double breakDownTurn;

        private double hpIndex;

        private double fireMarkLevel;

        private double iceMarkLevel;

        private double lightMarkLevel;

        private double thunderMarkLevel;

        private double darkMarkLevel;

        private double infantilizedLevel;

        private double moraleLevel;

        private double motivationLevel;

        // 集合/映射字段懒初始化，未设置或为空时保持 null，避免构造空 Builder 时无谓分配 LinkedHashSet/LinkedHashMap。
        private Set<String> natureElements;

        private Set<String> weakElements;

        private Set<String> skills;

        private Map<String, Integer> playedSkillCounts;

        private Map<String, Integer> additionalHitCounts;

        private Map<Integer, Integer> specialStatusCounts;

        private Map<Integer, Integer> specialStatusIconCounts;

        private Builder() {
        }

        private Builder(BattleUnitView source) {
            this.characterId = source.characterId;
            this.teamId = source.teamId;
            this.role = source.role;
            this.player = source.player;
            this.front = source.front;
            this.dead = source.dead;
            this.broken = source.broken;
            this.charging = source.charging;
            this.reinforcedMode = source.reinforcedMode;
            this.attackNormal = source.attackNormal;
            this.consumeSp = source.consumeSp;
            this.dpRate = source.dpRate;
            this.damageRate = source.damageRate;
            this.sp = source.sp;
            this.ep = source.ep;
            this.token = source.token;
            this.breakDownTurn = source.breakDownTurn;
            this.hpIndex = source.hpIndex;
            this.fireMarkLevel = source.fireMarkLevel;
            this.iceMarkLevel = source.iceMarkLevel;
            this.lightMarkLevel = source.lightMarkLevel;
            this.thunderMarkLevel = source.thunderMarkLevel;
            this.darkMarkLevel = source.darkMarkLevel;
            this.infantilizedLevel = source.infantilizedLevel;
            this.moraleLevel = source.moraleLevel;
            this.motivationLevel = source.motivationLevel;
            // 源对象的集合/映射已是不可变防御性拷贝，此处直接复用并在 setter 覆盖时重新冻结。
            this.natureElements = source.natureElements.isEmpty() ? null : source.natureElements;
            this.weakElements = source.weakElements.isEmpty() ? null : source.weakElements;
            this.skills = source.skills.isEmpty() ? null : source.skills;
            this.playedSkillCounts = source.playedSkillCounts.isEmpty() ? null : source.playedSkillCounts;
            this.additionalHitCounts = source.additionalHitCounts.isEmpty() ? null : source.additionalHitCounts;
            this.specialStatusCounts = source.specialStatusCounts.isEmpty() ? null : source.specialStatusCounts;
            this.specialStatusIconCounts = source.specialStatusIconCounts.isEmpty()
                    ? null : source.specialStatusIconCounts;
        }

        public Builder characterId(String nextCharacterId) {
            this.characterId = nextCharacterId;
            return this;
        }

        public Builder teamId(String nextTeamId) {
            this.teamId = nextTeamId;
            return this;
        }

        public Builder role(String nextRole) {
            this.role = nextRole;
            return this;
        }

        public Builder player(boolean nextPlayer) {
            this.player = nextPlayer;
            return this;
        }

        public Builder front(boolean nextFront) {
            this.front = nextFront;
            return this;
        }

        public Builder dead(boolean nextDead) {
            this.dead = nextDead;
            return this;
        }

        public Builder broken(boolean nextBroken) {
            this.broken = nextBroken;
            return this;
        }

        public Builder charging(boolean nextCharging) {
            this.charging = nextCharging;
            return this;
        }

        public Builder reinforcedMode(boolean nextReinforcedMode) {
            this.reinforcedMode = nextReinforcedMode;
            return this;
        }

        public Builder attackNormal(boolean nextAttackNormal) {
            this.attackNormal = nextAttackNormal;
            return this;
        }

        public Builder consumeSp(double nextConsumeSp) {
            this.consumeSp = nextConsumeSp;
            return this;
        }

        public Builder dpRate(double nextDpRate) {
            this.dpRate = nextDpRate;
            return this;
        }

        public Builder damageRate(double nextDamageRate) {
            this.damageRate = nextDamageRate;
            return this;
        }

        public Builder sp(double nextSp) {
            this.sp = nextSp;
            return this;
        }

        public Builder ep(double nextEp) {
            this.ep = nextEp;
            return this;
        }

        public Builder token(double nextToken) {
            this.token = nextToken;
            return this;
        }

        public Builder breakDownTurn(double nextBreakDownTurn) {
            this.breakDownTurn = nextBreakDownTurn;
            return this;
        }

        public Builder hpIndex(double nextHpIndex) {
            this.hpIndex = nextHpIndex;
            return this;
        }

        public Builder fireMarkLevel(double nextFireMarkLevel) {
            this.fireMarkLevel = nextFireMarkLevel;
            return this;
        }

        public Builder iceMarkLevel(double nextIceMarkLevel) {
            this.iceMarkLevel = nextIceMarkLevel;
            return this;
        }

        public Builder lightMarkLevel(double nextLightMarkLevel) {
            this.lightMarkLevel = nextLightMarkLevel;
            return this;
        }

        public Builder thunderMarkLevel(double nextThunderMarkLevel) {
            this.thunderMarkLevel = nextThunderMarkLevel;
            return this;
        }

        public Builder darkMarkLevel(double nextDarkMarkLevel) {
            this.darkMarkLevel = nextDarkMarkLevel;
            return this;
        }

        public Builder infantilizedLevel(double nextInfantilizedLevel) {
            this.infantilizedLevel = nextInfantilizedLevel;
            return this;
        }

        public Builder moraleLevel(double nextMoraleLevel) {
            this.moraleLevel = nextMoraleLevel;
            return this;
        }

        public Builder motivationLevel(double nextMotivationLevel) {
            this.motivationLevel = nextMotivationLevel;
            return this;
        }

        public Builder natureElements(Set<String> nextNatureElements) {
            this.natureElements = freezeSet(nextNatureElements);
            return this;
        }

        public Builder weakElements(Set<String> nextWeakElements) {
            this.weakElements = freezeSet(nextWeakElements);
            return this;
        }

        public Builder skills(Set<String> nextSkills) {
            this.skills = freezeSet(nextSkills);
            return this;
        }

        public Builder playedSkillCounts(Map<String, Integer> nextPlayedSkillCounts) {
            this.playedSkillCounts = freezeMap(nextPlayedSkillCounts);
            return this;
        }

        public Builder additionalHitCounts(Map<String, Integer> nextAdditionalHitCounts) {
            this.additionalHitCounts = freezeMap(nextAdditionalHitCounts);
            return this;
        }

        public Builder specialStatusCounts(Map<Integer, Integer> nextSpecialStatusCounts) {
            this.specialStatusCounts = freezeMap(nextSpecialStatusCounts);
            return this;
        }

        public Builder specialStatusIconCounts(Map<Integer, Integer> nextSpecialStatusIconCounts) {
            this.specialStatusIconCounts = freezeMap(nextSpecialStatusIconCounts);
            return this;
        }

        /**
         * 构建不可变单位视图。
         */
        public BattleUnitView build() {
            return new BattleUnitView(this);
        }
    }
}
