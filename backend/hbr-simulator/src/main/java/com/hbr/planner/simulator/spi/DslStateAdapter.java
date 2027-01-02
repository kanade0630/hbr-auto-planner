package com.hbr.planner.simulator.spi;

import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.dsl.BattleUnitView;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.BattleRuntimeState;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MutableBattleState;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.ProbabilisticMode;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.enemy.EnemyBarController;
import com.hbr.planner.simulator.status.DefaultStatusEngine;
import java.lang.ref.WeakReference;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 将模拟器状态转换为 DSL 评估视图。 */
public final class DslStateAdapter {

    /** Void 属性对应的全元素不可变常量集合，避免重复分配。 */
    private static final Set<String> VOID_ELEMENTS =
            Set.of("Void", "Fire", "Ice", "Thunder", "Light", "Dark");

    /** 技能 ID 字符串线程局部直接映射缓存（原语键比对，零装箱、零全局锁竞争）。 */
    private static final int SKILL_ID_CACHE_SIZE = 4096;
    private static final ThreadLocal<int[]> SKILL_ID_CACHE_KEYS = ThreadLocal.withInitial(() -> {
        int[] keys = new int[SKILL_ID_CACHE_SIZE];
        Arrays.fill(keys, -1);
        return keys;
    });
    private static final ThreadLocal<String[]> SKILL_ID_CACHE_VALUES =
            ThreadLocal.withInitial(() -> new String[SKILL_ID_CACHE_SIZE]);

    /** 弱引用集合缓存：4 路组相联（64 组 × 4 路 = 256 槽），消除多成员同组冲突。 */
    private static final ThreadLocal<WeakSetEntry[]> STATIC_SKILLS_CACHE =
            ThreadLocal.withInitial(() -> new WeakSetEntry[256]);
    private static final ThreadLocal<WeakSetEntry[]> WEAK_ELEMENTS_CACHE =
            ThreadLocal.withInitial(() -> new WeakSetEntry[256]);
    private static final ThreadLocal<WeakSetEntry[]> NATURE_ELEMENTS_CACHE =
            ThreadLocal.withInitial(() -> new WeakSetEntry[256]);

    /** SpecialStatus.AdditionalTurn 对应的类型编号。 */
    private static final int ADDITIONAL_TURN_TYPE_ID = 20;

    /** 线程局部复用的主体作用域；每次 openScope 覆盖旧内容，供同一未变更状态的多目标/多被动求值共享。 */
    private static final ThreadLocal<SubjectScope> SUBJECT_SCOPE =
            ThreadLocal.withInitial(SubjectScope::new);

    /** 弱引用直接映射缓存项。 */
    private record WeakSetEntry(WeakReference<Object> keyRef, Set<String> value) {
    }

    private static String skillIdString(int id) {
        if (id < 0) {
            return String.valueOf(id);
        }
        int slot = id & (SKILL_ID_CACHE_SIZE - 1);
        int[] keys = SKILL_ID_CACHE_KEYS.get();
        if (keys[slot] == id) {
            return SKILL_ID_CACHE_VALUES.get()[slot];
        }
        String value = String.valueOf(id);
        keys[slot] = id;
        SKILL_ID_CACHE_VALUES.get()[slot] = value;
        return value;
    }

    // 4 路组相联弱引用身份缓存工具，消除 6 名成员在 32 槽直接映射表下的哈希碰撞颠簸重建。
    private static final int CACHE_SETS = 64;
    private static final int CACHE_WAYS = 4;
    private static final ThreadLocal<int[]> CACHE_VICTIM = ThreadLocal.withInitial(() -> new int[1]);

    private static Set<String> lookupWeakSet(ThreadLocal<WeakSetEntry[]> cacheTl, Object key) {
        WeakSetEntry[] table = cacheTl.get();
        int base = (System.identityHashCode(key) & (CACHE_SETS - 1)) * CACHE_WAYS;
        for (int i = 0; i < CACHE_WAYS; i++) {
            WeakSetEntry entry = table[base + i];
            if (entry != null && entry.keyRef().get() == key) {
                return entry.value();
            }
        }
        return null;
    }

    private static void storeWeakSet(ThreadLocal<WeakSetEntry[]> cacheTl, Object key, Set<String> value) {
        WeakSetEntry[] table = cacheTl.get();
        int base = (System.identityHashCode(key) & (CACHE_SETS - 1)) * CACHE_WAYS;
        int victim = -1;
        for (int i = 0; i < CACHE_WAYS; i++) {
            WeakSetEntry entry = table[base + i];
            if (entry == null || entry.keyRef().get() == null) {
                victim = i;
                break;
            }
        }
        if (victim < 0) {
            int[] counter = CACHE_VICTIM.get();
            victim = counter[0] & (CACHE_WAYS - 1);
            counter[0] = counter[0] + 1;
        }
        table[base + victim] = new WeakSetEntry(new WeakReference<>(key), value);
    }

    /** 复用成员静态技能集合（label + id 字符串），避免每次 DSL 求值重建 LinkedHashSet。 */
    private static Set<String> staticSkillsOf(List<SkillLoadout> loadouts) {
        if (loadouts.isEmpty()) {
            return Set.of();
        }
        Set<String> cached = lookupWeakSet(STATIC_SKILLS_CACHE, loadouts);
        if (cached != null) {
            return cached;
        }
        Set<String> built = LinkedHashSet.newLinkedHashSet(loadouts.size() * 2);
        for (int i = 0; i < loadouts.size(); i++) {
            SkillLoadout loadout = loadouts.get(i);
            String label = loadout.skill().label();
            if (!label.isEmpty()) {
                built.add(label);
            }
            built.add(skillIdString(loadout.skill().id()));
        }
        Set<String> immutable = Set.copyOf(built);
        storeWeakSet(STATIC_SKILLS_CACHE, loadouts, immutable);
        return immutable;
    }

    private DslStateAdapter() {
    }

    public static BattleDslState toDslState(
            BattleContext ctx,
            MutableBattleState st,
            int subjectMemberIndex) {
        return toDslState(ctx, st, subjectMemberIndex, ActionDslContext.NONE);
    }

    /** 将可变战斗状态与行动期上下文转换为 DSL 评估视图。 */
    public static BattleDslState toDslState(
            BattleContext ctx,
            MutableBattleState st,
            int subjectMemberIndex,
            ActionDslContext actionCtx) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        ActionDslContext effectiveAction = actionCtx == null ? ActionDslContext.NONE : actionCtx;
        SubjectScope scope = SUBJECT_SCOPE.get();
        scope.populate(ctx, st);
        return scope.stateFor(subjectMemberIndex, effectiveAction);
    }

    public static BattleDslState toDslState(
            BattleContext ctx,
            BattleRuntimeState st,
            int subjectMemberIndex) {
        return toDslState(ctx, st, subjectMemberIndex, ActionDslContext.NONE);
    }

    /** 将不可变战斗快照与行动期上下文转换为 DSL 评估视图。 */
    public static BattleDslState toDslState(
            BattleContext ctx,
            BattleRuntimeState st,
            int subjectMemberIndex,
            ActionDslContext actionCtx) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        ActionDslContext effectiveAction = actionCtx == null ? ActionDslContext.NONE : actionCtx;
        SubjectScope scope = SUBJECT_SCOPE.get();
        scope.populate(ctx, st);
        return scope.stateFor(subjectMemberIndex, effectiveAction);
    }

    /**
     * 打开绑定当前战斗状态快照的线程局部主体作用域：一次性完成全状态池单遍分桶扫描与单位视图构建，
     * 随后对任意多个目标调用 {@link SubjectScope#stateFor(int)} 仅做浅拷贝。
     *
     * <p>注意：返回的是线程局部共享实例，在调用方完成本轮求值前不得再次调用 {@code openScope} 或修改 {@code st}；
     * DSL 纯求值不会触碰该作用域，因此多目标条件筛选与被动条件检查均可安全复用。</p>
     */
    public static SubjectScope openScope(BattleContext ctx, MutableBattleState st) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        SubjectScope scope = SUBJECT_SCOPE.get();
        scope.populate(ctx, st);
        return scope;
    }

    /** 不可变快照版本的 {@link #openScope(BattleContext, MutableBattleState)}。 */
    public static SubjectScope openScope(BattleContext ctx, BattleRuntimeState st) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        SubjectScope scope = SUBJECT_SCOPE.get();
        scope.populate(ctx, st);
        return scope;
    }

    /** 状态池按目标分桶的原语累加桶（桶索引 = targetIndex + 3，覆盖敌方 -1..-3 与我方 0..partySize-1）。 */
    private static final class Bucket {
        int[] countKeys = new int[16];
        int[] countValues = new int[16];
        int countSize;
        int[] iconKeys = new int[16];
        int[] iconValues = new int[16];
        int iconSize;
        boolean allShowIcon = true;
        boolean charging;
        boolean hasImplant;
        int implantUnionMask;
        boolean used;
        Map<Integer, Integer> countsCache;
        Map<Integer, Integer> iconCountsCache;

        void reset() {
            countSize = 0;
            iconSize = 0;
            allShowIcon = true;
            charging = false;
            hasImplant = false;
            implantUnionMask = 0;
            used = false;
            countsCache = null;
            iconCountsCache = null;
        }

        void upsertCount(int typeId) {
            int[] keys = countKeys;
            int[] values = countValues;
            int size = countSize;
            for (int i = 0; i < size; i++) {
                if (keys[i] == typeId) {
                    values[i]++;
                    return;
                }
            }
            if (size == keys.length) {
                countKeys = keys = Arrays.copyOf(keys, size * 2);
                countValues = values = Arrays.copyOf(values, size * 2);
            }
            keys[size] = typeId;
            values[size] = 1;
            countSize = size + 1;
        }

        void upsertIcon(int typeId) {
            int[] keys = iconKeys;
            int[] values = iconValues;
            int size = iconSize;
            for (int i = 0; i < size; i++) {
                if (keys[i] == typeId) {
                    values[i]++;
                    return;
                }
            }
            if (size == keys.length) {
                iconKeys = keys = Arrays.copyOf(keys, size * 2);
                iconValues = values = Arrays.copyOf(values, size * 2);
            }
            keys[size] = typeId;
            values[size] = 1;
            iconSize = size + 1;
        }

        Map<Integer, Integer> counts() {
            Map<Integer, Integer> cached = countsCache;
            if (cached == null) {
                cached = toIntMap(countKeys, countValues, countSize);
                countsCache = cached;
            }
            return cached;
        }

        Map<Integer, Integer> iconCounts() {
            if (allShowIcon) {
                return counts();
            }
            Map<Integer, Integer> cached = iconCountsCache;
            if (cached == null) {
                cached = toIntMap(iconKeys, iconValues, iconSize);
                iconCountsCache = cached;
            }
            return cached;
        }
    }

    /**
     * 可复用的多主体 DSL 视图作用域：保存与主体无关的 allUnits、领域、弱点与计数汇总，
     * 对具体目标仅计算随主体联动的少数字段并构造一个 {@link BattleDslState}。
     */
    public static final class SubjectScope {
        private BattleContext ctx;
        private MutableBattleState stMutable;
        private BattleRuntimeState stFrozen;
        private StatusCatalog catalog;
        private int partySize;
        private Bucket[] buckets = new Bucket[64];
        private int[] usedBuckets = new int[64];
        private int usedBucketCount;
        private boolean[] playerExtraFlags = new boolean[8];

        private List<BattleUnitView> baseUnits = List.of();
        private final BattleUnitView[] enemyUnitBySlot = new BattleUnitView[BattleRuntimeState.MAX_ENEMY_SLOTS];
        private final Set<String>[] weakBySlot = new Set[BattleRuntimeState.MAX_ENEMY_SLOTS];
        private final boolean[] chargeBySlot = new boolean[BattleRuntimeState.MAX_ENEMY_SLOTS];
        private int aliveEnemies;
        private int firstEnemySlot = -1;
        private BattleUnitView firstEnemyUnit;
        private String zone;
        private String territory;
        private double breakSumAll;
        private double removeSumAll;

        private String[] playedKeys = new String[16];
        private int[] playedVals = new int[16];

        private SubjectScope() {
        }

        private void ensureBucketCapacity(int required) {
            if (buckets.length >= required) {
                return;
            }
            int newLength = Integer.highestOneBit(required * 2 - 1) * 2;
            buckets = Arrays.copyOf(buckets, newLength);
            usedBuckets = Arrays.copyOf(usedBuckets, newLength);
        }

        // 返回指定桶；未实例化的桶按空桶惰性创建。每次 resetUsedBuckets 后所有非空桶均处于干净重置状态。
        private Bucket bucketAt(int bucketIndex) {
            Bucket bucket = buckets[bucketIndex];
            if (bucket == null) {
                bucket = new Bucket();
                buckets[bucketIndex] = bucket;
            }
            return bucket;
        }

        private Bucket bucketForTouch(int bucketIndex) {
            Bucket bucket = bucketAt(bucketIndex);
            if (bucket.used) {
                return bucket;
            }
            // 桶此前可能仅作为空桶被读取并缓存了空 Map，首次写入前完整重置以确保缓存与原语计数干净。
            bucket.reset();
            bucket.used = true;
            usedBuckets[usedBucketCount++] = bucketIndex;
            return bucket;
        }

        private void resetUsedBuckets() {
            for (int i = 0; i < usedBucketCount; i++) {
                buckets[usedBuckets[i]].reset();
            }
            usedBucketCount = 0;
        }

        private void populate(BattleContext ctx, MutableBattleState st) {
            this.ctx = ctx;
            this.stMutable = st;
            this.stFrozen = null;
            this.catalog = ctx.statusCatalog();
            this.partySize = ctx.partySize();
            ensureBucketCapacity(Math.max(64, partySize + 4));
            if (playerExtraFlags.length < partySize) {
                playerExtraFlags = new boolean[Math.max(partySize, playerExtraFlags.length * 2)];
            }
            resetUsedBuckets();
            Arrays.fill(enemyUnitBySlot, null);
            Arrays.fill(weakBySlot, null);
            Arrays.fill(chargeBySlot, false);
            firstEnemySlot = -1;
            firstEnemyUnit = null;
            aliveEnemies = 0;

            scanPoolMutable(st);
            buildBaseUnits(ctx, st, partySize, false);
        }

        private void populate(BattleContext ctx, BattleRuntimeState st) {
            this.ctx = ctx;
            this.stMutable = null;
            this.stFrozen = st;
            this.catalog = ctx.statusCatalog();
            this.partySize = ctx.partySize();
            ensureBucketCapacity(Math.max(64, partySize + 4));
            if (playerExtraFlags.length < partySize) {
                playerExtraFlags = new boolean[Math.max(partySize, playerExtraFlags.length * 2)];
            }
            resetUsedBuckets();
            Arrays.fill(enemyUnitBySlot, null);
            Arrays.fill(weakBySlot, null);
            Arrays.fill(chargeBySlot, false);
            firstEnemySlot = -1;
            firstEnemyUnit = null;
            aliveEnemies = 0;

            scanPoolFrozen(st);
            buildBaseUnits(ctx, st, partySize, true);
        }

        // 单遍扫描状态池完成分桶、充能、弱点植入并集与领域/领地汇总（正序后覆盖等价于倒序取首个）。
        private void scanPoolMutable(MutableBattleState st) {
            int poolCount = st.statusCount();
            String zoneElement = st.zoneElement();
            boolean zoneLocked = zoneElement != null && !zoneElement.isBlank();
            String zone = zoneLocked ? zoneElement : null;
            String territory = null;
            for (int index = 0; index < poolCount; index++) {
                int statusId = st.statusId(index);
                SpecialStatusIr ir = catalog.rawById(statusId);
                String type = ir != null ? ir.type() : "";
                if (!zoneLocked && type.length() >= 4 && type.endsWith("Zone")
                        && ir != null && ir.category().isEmpty()) {
                    zone = type;
                }
                if (type.length() >= 9 && type.endsWith("Territory")) {
                    territory = type;
                }
                boolean implant = StatusCatalog.isWeaknessImplantType(type);
                int bucketIndex = st.statusTarget(index) + 3;
                if (bucketIndex < 0 || bucketIndex >= buckets.length) {
                    continue;
                }
                Bucket bucket = bucketForTouch(bucketIndex);
                if (implant) {
                    bucket.hasImplant = true;
                    bucket.implantUnionMask |= st.statusElementMask(index);
                }
                if (!bucket.charging && ("Charge".equals(type) || "BuffCharge".equals(type))) {
                    bucket.charging = true;
                }
                int typeId = ir != null ? ir.typeId() : statusId;
                boolean hiddenPassive = st.statusPassive(index) && (ir == null || !ir.showIconFromPassive());
                if (hiddenPassive) {
                    bucket.allShowIcon = false;
                } else {
                    bucket.upsertIcon(typeId);
                }
                bucket.upsertCount(typeId);
            }
            this.zone = zone;
            this.territory = territory;
        }

        private void scanPoolFrozen(BattleRuntimeState st) {
            int poolCount = st.statusCount();
            String zoneElement = st.zoneElement();
            boolean zoneLocked = zoneElement != null && !zoneElement.isBlank();
            String zone = zoneLocked ? zoneElement : null;
            String territory = null;
            for (int index = 0; index < poolCount; index++) {
                int statusId = st.statusId(index);
                SpecialStatusIr ir = catalog.rawById(statusId);
                String type = ir != null ? ir.type() : "";
                if (!zoneLocked && type.length() >= 4 && type.endsWith("Zone")
                        && ir != null && ir.category().isEmpty()) {
                    zone = type;
                }
                if (type.length() >= 9 && type.endsWith("Territory")) {
                    territory = type;
                }
                boolean implant = StatusCatalog.isWeaknessImplantType(type);
                int bucketIndex = st.statusTarget(index) + 3;
                if (bucketIndex < 0 || bucketIndex >= buckets.length) {
                    continue;
                }
                Bucket bucket = bucketForTouch(bucketIndex);
                if (implant) {
                    bucket.hasImplant = true;
                    bucket.implantUnionMask |= st.statusElementMask(index);
                }
                if (!bucket.charging && ("Charge".equals(type) || "BuffCharge".equals(type))) {
                    bucket.charging = true;
                }
                int typeId = ir != null ? ir.typeId() : statusId;
                boolean hiddenPassive = st.statusIsPassive(index) && (ir == null || !ir.showIconFromPassive());
                if (hiddenPassive) {
                    bucket.allShowIcon = false;
                } else {
                    bucket.upsertIcon(typeId);
                }
                bucket.upsertCount(typeId);
            }
            this.zone = zone;
            this.territory = territory;
        }

        private void buildBaseUnits(
                BattleContext ctx, MutableBattleState st, int partySize, boolean frozenMarker) {
            List<BattleUnitView> units = new ArrayList<>(partySize + BattleRuntimeState.MAX_ENEMY_SLOTS);
            boolean extraTurn = st.turnKind() == TurnKind.EXTRA;
            int extraTurnMask = st.extraTurnMask();
            int activeExtraTurnMask = st.activeExtraTurnMask();
            boolean hasAdditionalHits = st.additionalHitCountSize() > 0;
            double breakSum = 0.0;
            double removeSum = 0.0;
            for (int memberIndex = 0; memberIndex < partySize; memberIndex++) {
                PartyMember member = ctx.party().get(memberIndex);
                boolean front = isFront(st, memberIndex);
                int memberBit = 1 << memberIndex;
                boolean extraFlag = ((activeExtraTurnMask & memberBit) != 0)
                        || (extraTurn && (extraTurnMask & memberBit) != 0);
                playerExtraFlags[memberIndex] = extraFlag;
                Bucket bucket = bucketAt(memberIndex + 3);
                Map<Integer, Integer> statusCounts = bucket.counts();
                Map<Integer, Integer> iconCounts = bucket.iconCounts();
                boolean charging = bucket.charging;
                if (extraFlag) {
                    statusCounts = withAdditionalTurnStatus(statusCounts);
                }
                Set<String> elements = natureElements(member);
                List<SkillLoadout> loadouts = member.skills();
                Set<String> skills = staticSkillsOf(loadouts);
                Map<String, Integer> playedSkillCounts = playedSkillCountsOf(loadouts, memberIndex, st, this);
                breakSum += st.breakHitCount(memberIndex);
                removeSum += st.removeDebuffCount(memberIndex);
                units.add(BattleUnitView.ofPlayer(
                        member.characterLabel(),
                        member.team(),
                        member.role(),
                        front,
                        st.hp(memberIndex) <= 0.0,
                        charging,
                        false,
                        0,
                        ratio(st.dp(memberIndex), member.stats().maxDp()),
                        st.sp(memberIndex),
                        st.ep(memberIndex),
                        st.token(memberIndex),
                        st.fireMark(memberIndex),
                        st.iceMark(memberIndex),
                        st.lightMark(memberIndex),
                        st.thunderMark(memberIndex),
                        st.darkMark(memberIndex),
                        st.infantilizedLevel(memberIndex),
                        st.morale(memberIndex),
                        st.motivation(memberIndex),
                        st.reinforcedMode(memberIndex),
                        elements,
                        skills,
                        playedSkillCounts,
                        hasAdditionalHits ? additionalHitCounts(catalog, memberIndex, st) : Map.of(),
                        statusCounts,
                        iconCounts));
            }
            fillEnemyViews(ctx, st, units);
            this.breakSumAll = breakSum;
            this.removeSumAll = removeSum;
            this.baseUnits = List.copyOf(units);
        }

        private void buildBaseUnits(
                BattleContext ctx, BattleRuntimeState st, int partySize, boolean frozenMarker) {
            List<BattleUnitView> units = new ArrayList<>(partySize + BattleRuntimeState.MAX_ENEMY_SLOTS);
            boolean extraTurn = st.turnKind() == TurnKind.EXTRA;
            int extraTurnMask = st.extraTurnMask();
            boolean hasAdditionalHits = st.additionalHitCountSize() > 0;
            double breakSum = 0.0;
            double removeSum = 0.0;
            for (int memberIndex = 0; memberIndex < partySize; memberIndex++) {
                PartyMember member = ctx.party().get(memberIndex);
                boolean front = isFront(st, memberIndex);
                boolean extraFlag = extraTurn && (extraTurnMask & (1 << memberIndex)) != 0;
                playerExtraFlags[memberIndex] = extraFlag;
                Bucket bucket = bucketAt(memberIndex + 3);
                Map<Integer, Integer> statusCounts = bucket.counts();
                Map<Integer, Integer> iconCounts = bucket.iconCounts();
                boolean charging = bucket.charging;
                if (extraFlag) {
                    statusCounts = withAdditionalTurnStatus(statusCounts);
                }
                Set<String> elements = natureElements(member);
                List<SkillLoadout> loadouts = member.skills();
                Set<String> skills = staticSkillsOf(loadouts);
                Map<String, Integer> playedSkillCounts = playedSkillCountsOf(loadouts, memberIndex, st, this);
                breakSum += st.breakHitCount(memberIndex);
                removeSum += st.removeDebuffCount(memberIndex);
                units.add(BattleUnitView.ofPlayer(
                        member.characterLabel(),
                        member.team(),
                        member.role(),
                        front,
                        st.hp(memberIndex) <= 0.0,
                        charging,
                        false,
                        0,
                        ratio(st.dp(memberIndex), member.stats().maxDp()),
                        st.sp(memberIndex),
                        st.ep(memberIndex),
                        st.token(memberIndex),
                        st.fireMark(memberIndex),
                        st.iceMark(memberIndex),
                        st.lightMark(memberIndex),
                        st.thunderMark(memberIndex),
                        st.darkMark(memberIndex),
                        st.infantilizedLevel(memberIndex),
                        st.morale(memberIndex),
                        st.motivation(memberIndex),
                        st.reinforcedMode(memberIndex),
                        elements,
                        skills,
                        playedSkillCounts,
                        hasAdditionalHits ? additionalHitCounts(catalog, memberIndex, st) : Map.of(),
                        statusCounts,
                        iconCounts));
            }
            fillEnemyViews(ctx, st, units);
            this.breakSumAll = breakSum;
            this.removeSumAll = removeSum;
            this.baseUnits = List.copyOf(units);
        }

        private void fillEnemyViews(
                BattleContext ctx, MutableBattleState st, List<BattleUnitView> units) {
            for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
                boolean alive = st.enemyAlive(slot);
                if (slot > 0 && !alive) {
                    continue;
                }
                EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(slot));
                int targetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
                Bucket bucket = bucketAt(targetIndex + 3);
                Set<String> weakElements = mergeWeakElements(
                        enemySetup,
                        weakElementsOf(enemySetup),
                        bucket.hasImplant,
                        bucket.implantUnionMask,
                        st.enemyElementShieldRemaining(slot));
                weakBySlot[slot] = weakElements;
                chargeBySlot[slot] = bucket.charging;
                int barIndex = st.enemyBarIndex(slot);
                boolean enemyDead = !alive
                        || (st.enemyHp(slot) <= 0.0
                                && barIndex >= Math.max(0, enemySetup.totalHpBars() - 1));
                if (!enemyDead) {
                    aliveEnemies++;
                }
                BattleUnitView enemyUnit = BattleUnitView.ofEnemy(
                        enemySetup.label(),
                        enemyDead,
                        st.enemyBroken(slot),
                        st.enemyBreakDownTurn(slot),
                        st.infantilizedLevel(targetIndex),
                        enemyHpIndex(enemySetup, barIndex),
                        st.enemyBreakRate(slot) * 100.0,
                        ratio(st.enemyDp(slot), EnemyBarController.currentDpBarMax(enemySetup, barIndex)),
                        weakElements,
                        bucket.counts(),
                        bucket.iconCounts());
                enemyUnitBySlot[slot] = enemyUnit;
                units.add(enemyUnit);
                if (firstEnemyUnit == null) {
                    firstEnemyUnit = enemyUnit;
                    firstEnemySlot = slot;
                }
            }
        }

        private void fillEnemyViews(
                BattleContext ctx, BattleRuntimeState st, List<BattleUnitView> units) {
            for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
                boolean alive = st.enemyAlive(slot);
                if (slot > 0 && !alive) {
                    continue;
                }
                EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(slot));
                int targetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
                Bucket bucket = bucketAt(targetIndex + 3);
                Set<String> weakElements = mergeWeakElements(
                        enemySetup,
                        weakElementsOf(enemySetup),
                        bucket.hasImplant,
                        bucket.implantUnionMask,
                        st.enemyElementShieldRemaining(slot));
                weakBySlot[slot] = weakElements;
                chargeBySlot[slot] = bucket.charging;
                int barIndex = st.enemyBarIndex(slot);
                boolean enemyDead = !alive
                        || (st.enemyHp(slot) <= 0.0
                                && barIndex >= Math.max(0, enemySetup.totalHpBars() - 1));
                if (!enemyDead) {
                    aliveEnemies++;
                }
                BattleUnitView enemyUnit = BattleUnitView.ofEnemy(
                        enemySetup.label(),
                        enemyDead,
                        st.enemyBroken(slot),
                        st.enemyBreakDownTurn(slot),
                        st.infantilizedLevel(targetIndex),
                        enemyHpIndex(enemySetup, barIndex),
                        st.enemyBreakRate(slot) * 100.0,
                        ratio(st.enemyDp(slot), EnemyBarController.currentDpBarMax(enemySetup, barIndex)),
                        weakElements,
                        bucket.counts(),
                        bucket.iconCounts());
                enemyUnitBySlot[slot] = enemyUnit;
                units.add(enemyUnit);
                if (firstEnemyUnit == null) {
                    firstEnemyUnit = enemyUnit;
                    firstEnemySlot = slot;
                }
            }
        }

        /** 按非行动上下文（ActionDslContext.NONE）构造指定主体的 DSL 状态（浅复用单位列表）。 */
        public BattleDslState stateFor(int targetIndex) {
            return stateFor(targetIndex, ActionDslContext.NONE);
        }

        /** 按指定行动上下文构造以 targetIndex 为主体的 DSL 状态，语义与一次性全量转换完全一致。 */
        public BattleDslState stateFor(int targetIndex, ActionDslContext actionCtx) {
            ActionDslContext effectiveAction = actionCtx == null ? ActionDslContext.NONE : actionCtx;
            boolean subjectIsPlayer = targetIndex >= 0 && targetIndex < partySize;
            int contextEnemySlot = -1;
            BattleUnitView selectedSubject = null;
            if (subjectIsPlayer) {
                selectedSubject = baseUnits.get(targetIndex);
            } else if (BattleRuntimeState.isEnemyTarget(targetIndex)) {
                int slot = BattleRuntimeState.enemySlotFromTargetIndex(targetIndex);
                boolean visited = slot == 0 || (stMutable != null
                        ? stMutable.enemyAlive(slot)
                        : stFrozen.enemyAlive(slot));
                if (visited) {
                    contextEnemySlot = slot;
                    selectedSubject = enemyUnitBySlot[slot];
                }
            }

            List<BattleUnitView> allUnits = baseUnits;
            if (subjectIsPlayer && (effectiveAction.attackNormal() || effectiveAction.consumeSp() != 0)) {
                // 行动上下文中我方主体带 attackNormal/consumeSp 标记：仅替换该单位视图，其余单位视图直接复用。
                BattleUnitView adjusted = buildPlayerViewWithAction(targetIndex, effectiveAction);
                ArrayList<BattleUnitView> copy = new ArrayList<>(baseUnits.size());
                for (int i = 0; i < baseUnits.size(); i++) {
                    copy.add(i == targetIndex ? adjusted : baseUnits.get(i));
                }
                allUnits = List.copyOf(copy);
                selectedSubject = adjusted;
            }
            if (selectedSubject == null) {
                selectedSubject = firstEnemyUnit;
            }

            int effectiveEnemySlot = contextEnemySlot >= 0
                    ? contextEnemySlot
                    : (firstEnemySlot >= 0 ? firstEnemySlot : 0);
            Set<String> effectiveWeak = weakBySlot[effectiveEnemySlot];
            boolean effectiveEnemyCharging = effectiveWeak != null
                    ? chargeBySlot[effectiveEnemySlot]
                    : hasChargingStatusAt(effectiveEnemySlot);

            int targetElementSlot = resolveTargetElementSlot(effectiveAction, contextEnemySlot, firstEnemySlot);
            Set<String> targetWeakElements;
            if (!effectiveAction.targetWeakNatureElements().isEmpty()) {
                targetWeakElements = effectiveAction.targetWeakNatureElements();
            } else {
                Set<String> cachedWeak = switch (targetElementSlot) {
                    case 0 -> weakBySlot[0];
                    case 1 -> weakBySlot[1];
                    case 2 -> weakBySlot[2];
                    default -> null;
                };
                if (cachedWeak != null) {
                    targetWeakElements = cachedWeak;
                } else {
                    EnemySetup targetEnemySetup = ctx.enemySetupForSlot(
                            stMutable != null ? stMutable.enemyLabel(targetElementSlot) : stFrozen.enemyLabel(targetElementSlot));
                    int shieldRemaining = stMutable != null
                            ? stMutable.enemyElementShieldRemaining(targetElementSlot)
                            : stFrozen.enemyElementShieldRemaining(targetElementSlot);
                    Bucket bucket = bucketAt(BattleRuntimeState.targetIndexForEnemySlot(targetElementSlot) + 3);
                    targetWeakElements = mergeWeakElements(
                            targetEnemySetup,
                            weakElementsOf(targetEnemySetup),
                            bucket.hasImplant,
                            bucket.implantUnionMask,
                            shieldRemaining);
                }
            }

            double breakHitCount;
            double removeDebuffCount;
            if (subjectIsPlayer) {
                breakHitCount = stMutable != null ? stMutable.breakHitCount(targetIndex) : stFrozen.breakHitCount(targetIndex);
                removeDebuffCount = stMutable != null
                        ? stMutable.removeDebuffCount(targetIndex)
                        : stFrozen.removeDebuffCount(targetIndex);
            } else {
                breakHitCount = breakSumAll;
                removeDebuffCount = removeSumAll;
            }

            return BattleDslState.builder()
                    .subject(selectedSubject)
                    .allUnits(allUnits)
                    .turn(stMutable != null ? stMutable.turn() : stFrozen.turn())
                    .overDriveGauge(stMutable != null ? stMutable.odGauge() : stFrozen.odGauge())
                    .overDrive((stMutable != null ? stMutable.activeOdLevel() : stFrozen.activeOdLevel()) > 0)
                    .enemyCount(aliveEnemies)
                    .enemyCharge(effectiveEnemyCharging)
                    .targetBreakDownTurn(stMutable != null
                            ? stMutable.enemyBreakDownTurn(effectiveEnemySlot)
                            : stFrozen.enemyBreakDownTurn(effectiveEnemySlot))
                    .enemyChargeStep(stMutable != null
                            ? stMutable.enemyChargeStep(effectiveEnemySlot)
                            : stFrozen.enemyChargeStep(effectiveEnemySlot))
                    .zone(zone != null ? zone : BattleDslState.NO_ZONE)
                    .territory(territory)
                    .hitWeak(effectiveAction.hitWeak())
                    .targetWeakNatureElements(targetWeakElements)
                    .breakHitCount(breakHitCount)
                    .removeDebuffCount(removeDebuffCount)
                    .conquestBikeLevel(effectiveAction.conquestBikeLevel())
                    .synchroGauge(stMutable != null ? stMutable.synchroGauge() : stFrozen.synchroGauge())
                    .elementTranscendenceGauge(stMutable != null
                            ? stMutable.elementTranscendenceGauge()
                            : stFrozen.elementTranscendenceGauge())
                    .highBoost(subjectIsPlayer && (stMutable != null
                            ? DefaultStatusEngine.isHighBoostActive(ctx, stMutable, targetIndex)
                            : DefaultStatusEngine.isHighBoostActive(ctx, stFrozen, targetIndex)))
                    .randomValue(randomValueOf(ctx))
                    .build();
        }

        private BattleUnitView buildPlayerViewWithAction(int memberIndex, ActionDslContext actionCtx) {
            PartyMember member = ctx.party().get(memberIndex);
            boolean front = stMutable != null ? isFront(stMutable, memberIndex) : isFront(stFrozen, memberIndex);
            Bucket bucket = bucketAt(memberIndex + 3);
            Map<Integer, Integer> statusCounts = bucket.counts();
            if (playerExtraFlags[memberIndex]) {
                statusCounts = withAdditionalTurnStatus(statusCounts);
            }
            Map<Integer, Integer> iconCounts = bucket.iconCounts();
            List<SkillLoadout> loadouts = member.skills();
            Map<String, Integer> additionalHits;
            if (stMutable != null) {
                additionalHits = stMutable.additionalHitCountSize() > 0
                        ? additionalHitCounts(catalog, memberIndex, stMutable) : Map.of();
            } else {
                additionalHits = stFrozen.additionalHitCountSize() > 0
                        ? additionalHitCounts(catalog, memberIndex, stFrozen) : Map.of();
            }
            Map<String, Integer> playedSkillCounts = stMutable != null
                    ? playedSkillCountsOf(loadouts, memberIndex, stMutable, this)
                    : playedSkillCountsOf(loadouts, memberIndex, stFrozen, this);
            return BattleUnitView.ofPlayer(
                    member.characterLabel(),
                    member.team(),
                    member.role(),
                    front,
                    (stMutable != null ? stMutable.hp(memberIndex) : stFrozen.hp(memberIndex)) <= 0.0,
                    bucket.charging,
                    actionCtx.attackNormal(),
                    actionCtx.consumeSp(),
                    ratio(stMutable != null ? stMutable.dp(memberIndex) : stFrozen.dp(memberIndex),
                            member.stats().maxDp()),
                    stMutable != null ? stMutable.sp(memberIndex) : stFrozen.sp(memberIndex),
                    stMutable != null ? stMutable.ep(memberIndex) : stFrozen.ep(memberIndex),
                    stMutable != null ? stMutable.token(memberIndex) : stFrozen.token(memberIndex),
                    stMutable != null ? stMutable.fireMark(memberIndex) : stFrozen.fireMark(memberIndex),
                    stMutable != null ? stMutable.iceMark(memberIndex) : stFrozen.iceMark(memberIndex),
                    stMutable != null ? stMutable.lightMark(memberIndex) : stFrozen.lightMark(memberIndex),
                    stMutable != null ? stMutable.thunderMark(memberIndex) : stFrozen.thunderMark(memberIndex),
                    stMutable != null ? stMutable.darkMark(memberIndex) : stFrozen.darkMark(memberIndex),
                    stMutable != null ? stMutable.infantilizedLevel(memberIndex) : stFrozen.infantilizedLevel(memberIndex),
                    stMutable != null ? stMutable.morale(memberIndex) : stFrozen.morale(memberIndex),
                    stMutable != null ? stMutable.motivation(memberIndex) : stFrozen.motivation(memberIndex),
                    stMutable != null ? stMutable.reinforcedMode(memberIndex) : stFrozen.reinforcedMode(memberIndex),
                    natureElements(member),
                    staticSkillsOf(loadouts),
                    playedSkillCounts,
                    additionalHits,
                    statusCounts,
                    iconCounts);
        }

        private boolean hasChargingStatusAt(int slot) {
            int targetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
            int poolCount = stMutable != null ? stMutable.statusCount() : stFrozen.statusCount();
            for (int index = 0; index < poolCount; index++) {
                if ((stMutable != null ? stMutable.statusTarget(index) : stFrozen.statusTarget(index)) != targetIndex) {
                    continue;
                }
                int statusId = stMutable != null ? stMutable.statusId(index) : stFrozen.statusId(index);
                SpecialStatusIr ir = catalog.rawById(statusId);
                if (ir != null) {
                    String type = ir.type();
                    if ("Charge".equals(type) || "BuffCharge".equals(type)) {
                        return true;
                    }
                }
            }
            return false;
        }
    }

    private static Set<String> weakElementsOf(EnemySetup enemySetup) {
        EnemyResistancesIr resistances = enemySetup.resistances();
        if (resistances == null) {
            return Set.of();
        }
        Set<String> cachedWeak = lookupWeakSet(WEAK_ELEMENTS_CACHE, resistances);
        if (cachedWeak != null) {
            return cachedWeak;
        }
        Map<String, Double> bonusMap = resistances.elementWeaknessBonus();
        Set<String> result;
        if (bonusMap.isEmpty()) {
            result = Set.of();
        } else {
            String first = null;
            Set<String> weakElements = null;
            for (Map.Entry<String, Double> entry : bonusMap.entrySet()) {
                Double bonus = entry.getValue();
                if (bonus != null && bonus > 0.0) {
                    String element = normalizeElementName(entry.getKey());
                    if (element.isEmpty()) {
                        continue;
                    }
                    if (weakElements != null) {
                        weakElements.add(element);
                    } else if (first == null) {
                        first = element;
                    } else {
                        weakElements = new LinkedHashSet<>();
                        if (first != null) {
                            weakElements.add(first);
                        }
                        weakElements.add(element);
                    }
                }
            }
            if (weakElements != null) {
                result = Set.copyOf(weakElements);
            } else {
                result = first == null ? Set.of() : Set.of(first);
            }
        }
        storeWeakSet(WEAK_ELEMENTS_CACHE, resistances, result);
        return result;
    }

    /**
     * 构造成员的属性与武器集合；支持多元素成员，且任一元素为 Void 时视为同时具备全部元素属性。
     * 空或单元素时直接返回 {@code Set.of(...)} 或常量集合，避免不必要的 {@code LinkedHashSet} 分配。
     *
     * @param member 队伍成员
     * @return 属性集合，元素与武器均为空时返回空集合
     */
    private static Set<String> natureElements(PartyMember member) {
        // 按 PartyMember 实例弱引用缓存（PartyMember 为不可变 record），避免每次重建与冻结集合。
        Set<String> cachedNature = lookupWeakSet(NATURE_ELEMENTS_CACHE, member);
        if (cachedNature != null) {
            return cachedNature;
        }
        List<String> memberElements = member.elements();
        String weaponType = member.weaponType();
        Set<String> built;
        if (memberElements.size() == 1) {
            built = singleNatureElements(memberElements.getFirst(), weaponType);
        } else if (memberElements.isEmpty()) {
            built = singleNatureElements(member.element(), weaponType);
        } else {
            boolean hasVoid = false;
            for (int index = 0; index < memberElements.size(); index++) {
                if ("Void".equalsIgnoreCase(memberElements.get(index))) {
                    hasVoid = true;
                    break;
                }
            }
            int capacity = (hasVoid ? VOID_ELEMENTS.size() : 0) + memberElements.size() + 1;
            Set<String> elements = LinkedHashSet.newLinkedHashSet(capacity);
            if (hasVoid) {
                elements.addAll(VOID_ELEMENTS);
            }
            for (int index = 0; index < memberElements.size(); index++) {
                String entry = memberElements.get(index);
                if (entry != null && !entry.isEmpty()) {
                    elements.add(entry);
                }
            }
            if (!weaponType.isEmpty()) {
                elements.add(weaponType);
            }
            built = Set.copyOf(elements);
        }
        storeWeakSet(NATURE_ELEMENTS_CACHE, member, built);
        return built;
    }

    /** 单元素或空元素成员的属性集合快路径。 */
    private static Set<String> singleNatureElements(String element, String weaponType) {
        if ("Void".equalsIgnoreCase(element)) {
            if (weaponType.isEmpty()) {
                return VOID_ELEMENTS;
            }
            Set<String> elements = new LinkedHashSet<>(VOID_ELEMENTS);
            elements.add(weaponType);
            return Set.copyOf(elements);
        }
        if (element.isEmpty()) {
            return weaponType.isEmpty() ? Set.of() : Set.of(weaponType);
        }
        if (weaponType.isEmpty() || element.equals(weaponType)) {
            return Set.of(element);
        }
        // 已保证 element 与 weaponType 均非空且互不相等，直接返回 JDK 不可变集合避免 LinkedHashSet 分配与二次拷贝。
        return Set.of(element, weaponType);
    }

    /** 合并敌方基础弱点、弱点植入属性并集与当前生效的属性护盾弱点；无额外来源时复用零分配缓存集合。 */
    private static Set<String> mergeWeakElements(
            EnemySetup enemySetup, Set<String> baseWeak,
            boolean hasImplant, int implantUnionMask, int shieldRemaining) {
        boolean shieldActive = enemySetup.elementShield() != null && shieldRemaining > 0;
        List<String> shieldElements = shieldActive
                ? enemySetup.elementShield().elements() : List.of();
        if (!hasImplant && shieldElements.isEmpty()) {
            return baseWeak;
        }
        Set<String> merged = LinkedHashSet.newLinkedHashSet(baseWeak.size() + shieldElements.size() + 4);
        merged.addAll(baseWeak);
        if (hasImplant && implantUnionMask != 0) {
            merged.addAll(StatusCatalog.elementNamesFromMask(implantUnionMask));
        }
        for (int i = 0; i < shieldElements.size(); i++) {
            String normalized = normalizeElementName(shieldElements.get(i));
            if (!normalized.isEmpty()) {
                merged.add(normalized);
            }
        }
        return Set.copyOf(merged);
    }

    /** 将属性名归一化为 TitleCase；已是规范 TitleCase 时走零分配快路径。 */
    private static String normalizeElementName(String element) {
        if (element == null || element.isBlank()) {
            return "";
        }
        switch (element) {
            case "Fire", "Ice", "Thunder", "Light", "Dark", "Void", "Slash", "Pierce", "Crush" -> {
                return element;
            }
            default -> {
            }
        }
        String trimmed = element.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        switch (lower) {
            case "fire" -> {
                return "Fire";
            }
            case "ice" -> {
                return "Ice";
            }
            case "thunder" -> {
                return "Thunder";
            }
            case "light" -> {
                return "Light";
            }
            case "dark" -> {
                return "Dark";
            }
            case "void" -> {
                return "Void";
            }
            case "slash" -> {
                return "Slash";
            }
            case "pierce" -> {
                return "Pierce";
            }
            case "crush" -> {
                return "Crush";
            }
            case "stab" -> {
                return "Stab";
            }
            default -> {
                // 其他非空字符串回退为首字母大写、其余小写。
                int firstCodePoint = trimmed.codePointAt(0);
                int firstCharCount = Character.charCount(firstCodePoint);
                return new StringBuilder(trimmed.length())
                        .appendCodePoint(Character.toUpperCase(firstCodePoint))
                        .append(trimmed.substring(firstCharCount).toLowerCase(Locale.ROOT))
                        .toString();
            }
        }
    }

    /** 构建技能使用次数映射，无使用记录时直接返回共享空映射并复用不可变结果避免二次拷贝。 */
    private static Map<String, Integer> playedSkillCountsOf(
            List<SkillLoadout> loadouts, int memberIndex, MutableBattleState st, SubjectScope buffer) {
        int size = 0;
        for (int skillIndex = 0; skillIndex < loadouts.size(); skillIndex++) {
            int castCount = st.skillCastCount(memberIndex, skillIndex);
            if (castCount <= 0) {
                continue;
            }
            SkillLoadout loadout = loadouts.get(skillIndex);
            String label = loadout.skill().label();
            if (!label.isEmpty()) {
                size = upsertPlayed(buffer, size, label, castCount);
            }
            size = upsertPlayed(buffer, size, skillIdString(loadout.skill().id()), castCount);
        }
        return toStringIntMap(buffer, size);
    }

    private static Map<String, Integer> playedSkillCountsOf(
            List<SkillLoadout> loadouts, int memberIndex, BattleRuntimeState st, SubjectScope buffer) {
        int size = 0;
        for (int skillIndex = 0; skillIndex < loadouts.size(); skillIndex++) {
            int castCount = st.skillCastCount(memberIndex, skillIndex);
            if (castCount <= 0) {
                continue;
            }
            SkillLoadout loadout = loadouts.get(skillIndex);
            String label = loadout.skill().label();
            if (!label.isEmpty()) {
                size = upsertPlayed(buffer, size, label, castCount);
            }
            size = upsertPlayed(buffer, size, skillIdString(loadout.skill().id()), castCount);
        }
        return toStringIntMap(buffer, size);
    }

    /** 与 LinkedHashMap.put 语义一致的字符串键去重写入（相同 key 覆盖值、不重复计数）。 */
    private static int upsertPlayed(SubjectScope buffer, int size, String key, int value) {
        String[] keys = buffer.playedKeys;
        for (int i = 0; i < size; i++) {
            if (keys[i].equals(key)) {
                buffer.playedVals[i] = value;
                return size;
            }
        }
        if (size == keys.length) {
            buffer.playedKeys = keys = Arrays.copyOf(keys, size * 2);
            buffer.playedVals = Arrays.copyOf(buffer.playedVals, size * 2);
        }
        keys[size] = key;
        buffer.playedVals[size] = value;
        return size + 1;
    }

    /** 直接从原语/字符串缓冲区构造不可变 Map1/MapN，消除 LinkedHashMap、Entry 与 Map.copyOf 中间数组分配。 */
    private static Map<String, Integer> toStringIntMap(SubjectScope buffer, int size) {
        String[] keys = buffer.playedKeys;
        int[] values = buffer.playedVals;
        return switch (size) {
            case 0 -> Map.of();
            case 1 -> Map.of(keys[0], values[0]);
            case 2 -> Map.of(keys[0], values[0], keys[1], values[1]);
            case 3 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2]);
            case 4 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2], keys[3], values[3]);
            case 5 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2],
                    keys[3], values[3], keys[4], values[4]);
            case 6 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2],
                    keys[3], values[3], keys[4], values[4], keys[5], values[5]);
            case 7 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2], keys[3], values[3],
                    keys[4], values[4], keys[5], values[5], keys[6], values[6]);
            case 8 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2], keys[3], values[3],
                    keys[4], values[4], keys[5], values[5], keys[6], values[6], keys[7], values[7]);
            default -> {
                Map.Entry<String, Integer>[] entries = new Map.Entry[size];
                for (int i = 0; i < size; i++) {
                    entries[i] = new AbstractMap.SimpleImmutableEntry<>(keys[i], values[i]);
                }
                yield Map.ofEntries(entries);
            }
        };
    }

    private static void accumulateAdditionalHit(
            Map<String, Integer> counts, StatusCatalog catalog, int triggerTypeId, int value) {
        SpecialStatusIr ir = catalog.rawByTypeId(triggerTypeId);
        if (ir != null && ir.type() != null && !ir.type().isEmpty()) {
            counts.merge(ir.type(), value, Integer::sum);
        }
        counts.merge(skillIdString(triggerTypeId), value, Integer::sum);
    }

    private static Map<String, Integer> additionalHitCounts(
            StatusCatalog catalog, int memberIndex, MutableBattleState st) {
        Map<String, Integer> counts = null;
        int size = st.additionalHitCountSize();
        for (int index = 0; index < size; index++) {
            int key = st.additionalHitCountKeyAt(index);
            if ((key >>> 24) != memberIndex) {
                continue;
            }
            if (counts == null) {
                counts = new LinkedHashMap<>();
            }
            accumulateAdditionalHit(counts, catalog, key & 0x00FFFFFF, st.additionalHitCountValueAt(index));
        }
        return counts == null ? Map.of() : Map.copyOf(counts);
    }

    private static Map<String, Integer> additionalHitCounts(
            StatusCatalog catalog, int memberIndex, BattleRuntimeState st) {
        Map<String, Integer> counts = null;
        int size = st.additionalHitCountSize();
        for (int index = 0; index < size; index++) {
            int key = st.additionalHitCountKeyAt(index);
            if ((key >>> 24) != memberIndex) {
                continue;
            }
            if (counts == null) {
                counts = new LinkedHashMap<>();
            }
            accumulateAdditionalHit(counts, catalog, key & 0x00FFFFFF, st.additionalHitCountValueAt(index));
        }
        return counts == null ? Map.of() : Map.copyOf(counts);
    }

    /** 将去重后的原语键值对直接构造为 JDK 不可变 Map，4..10 项直接走 Map.of 定参重载避免 Entry 数组分配。 */
    private static Map<Integer, Integer> toIntMap(int[] keys, int[] values, int size) {
        return switch (size) {
            case 0 -> Map.of();
            case 1 -> Map.of(keys[0], values[0]);
            case 2 -> Map.of(keys[0], values[0], keys[1], values[1]);
            case 3 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2]);
            case 4 -> Map.of(keys[0], values[0], keys[1], values[1],
                    keys[2], values[2], keys[3], values[3]);
            case 5 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2],
                    keys[3], values[3], keys[4], values[4]);
            case 6 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2],
                    keys[3], values[3], keys[4], values[4], keys[5], values[5]);
            case 7 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2], keys[3], values[3],
                    keys[4], values[4], keys[5], values[5], keys[6], values[6]);
            case 8 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2], keys[3], values[3],
                    keys[4], values[4], keys[5], values[5], keys[6], values[6], keys[7], values[7]);
            case 9 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2], keys[3], values[3],
                    keys[4], values[4], keys[5], values[5], keys[6], values[6], keys[7], values[7],
                    keys[8], values[8]);
            case 10 -> Map.of(keys[0], values[0], keys[1], values[1], keys[2], values[2], keys[3], values[3],
                    keys[4], values[4], keys[5], values[5], keys[6], values[6], keys[7], values[7],
                    keys[8], values[8], keys[9], values[9]);
            default -> {
                Map.Entry<Integer, Integer>[] entries = new Map.Entry[size];
                for (int i = 0; i < size; i++) {
                    entries[i] = new AbstractMap.SimpleImmutableEntry<>(keys[i], values[i]);
                }
                yield Map.ofEntries(entries);
            }
        };
    }

    private static int resolveTargetElementSlot(
            ActionDslContext actionCtx, int contextEnemySlot, int firstEnemySlot) {
        int requested = actionCtx.targetEnemySlot();
        if (requested >= 0 && requested < BattleRuntimeState.MAX_ENEMY_SLOTS) {
            return requested;
        }
        if (contextEnemySlot >= 0) {
            return contextEnemySlot;
        }
        return firstEnemySlot >= 0 ? firstEnemySlot : 0;
    }

    /** 按概率模式给出严格位于 [0, 1) 的伪随机采样值。 */
    private static double randomValueOf(BattleContext ctx) {
        return ctx.probabilisticMode() == ProbabilisticMode.OPTIMISTIC ? 0.0 : Math.nextDown(1.0);
    }

    private static boolean isFront(BattleRuntimeState st, int memberIndex) {
        for (int position = 0; position < BattleRuntimeState.FRONT_SLOTS; position++) {
            if (st.order(position) == memberIndex) {
                return true;
            }
        }
        return false;
    }

    private static boolean isFront(MutableBattleState st, int memberIndex) {
        for (int position = 0; position < BattleRuntimeState.FRONT_SLOTS; position++) {
            if (st.order(position) == memberIndex) {
                return true;
            }
        }
        return false;
    }

    /** 在不破坏空映射零分配快路径的前提下，确保追加回合状态（typeId=20）计数至少为 1。 */
    private static Map<Integer, Integer> withAdditionalTurnStatus(Map<Integer, Integer> statusCounts) {
        if (statusCounts.getOrDefault(ADDITIONAL_TURN_TYPE_ID, 0) >= 1) {
            return statusCounts;
        }
        if (statusCounts.isEmpty()) {
            return Map.of(ADDITIONAL_TURN_TYPE_ID, 1);
        }
        Map<Integer, Integer> copy = new LinkedHashMap<>(statusCounts);
        copy.put(ADDITIONAL_TURN_TYPE_ID, 1);
        return copy;
    }

    /** 计算敌方多管血 0-based HP 条索引（已对齐 {@code score_attack.json} 中 {@code HPBar3 -> HpIndex()==2}）。 */
    private static double enemyHpIndex(EnemySetup enemySetup, int barIndex) {
        if (enemySetup.totalHpBars() <= 1) {
            return 0.0;
        }
        return Math.min(Math.max(0, barIndex), enemySetup.totalHpBars() - 1);
    }

    private static double ratio(double value, double maximum) {
        return maximum <= 0.0 ? 0.0 : value / maximum;
    }
}
