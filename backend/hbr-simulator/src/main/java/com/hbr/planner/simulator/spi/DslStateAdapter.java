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
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.StatusCatalog;
import com.hbr.planner.simulator.TurnKind;
import com.hbr.planner.simulator.enemy.EnemyBarController;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/** 将模拟器状态转换为 DSL 评估视图。 */
public final class DslStateAdapter {

    /** Void 属性对应的全元素不可变常量集合，避免重复分配。 */
    private static final Set<String> VOID_ELEMENTS =
            Set.of("Void", "Fire", "Ice", "Thunder", "Light", "Dark");

    /** 技能 ID 字符串有界缓存，避免热路径反复调用 {@link String#valueOf(int)}。 */
    private static final ConcurrentHashMap<Integer, String> SKILL_ID_STRINGS = new ConcurrentHashMap<>();
    private static final int MAX_SKILL_ID_CACHE = 8192;

    /** 线程局部直接映射弱引用缓存槽位（2 的幂次），按引用相等零锁零泄漏复用静态不可变集合。 */
    private static final int IDENTITY_CACHE_SLOTS = 32;
    private static final int IDENTITY_CACHE_MASK = IDENTITY_CACHE_SLOTS - 1;
    private static final ThreadLocal<WeakSetEntry[]> STATIC_SKILLS_CACHE =
            ThreadLocal.withInitial(() -> new WeakSetEntry[IDENTITY_CACHE_SLOTS]);
    private static final ThreadLocal<WeakSetEntry[]> WEAK_ELEMENTS_CACHE =
            ThreadLocal.withInitial(() -> new WeakSetEntry[IDENTITY_CACHE_SLOTS]);

    /** SpecialStatus.AdditionalTurn 对应的类型编号。 */
    private static final int ADDITIONAL_TURN_TYPE_ID = 20;

    /** 弱引用直接映射缓存项。 */
    private record WeakSetEntry(WeakReference<Object> keyRef, Set<String> value) {
    }

    private static String skillIdString(int id) {
        String cached = SKILL_ID_STRINGS.get(id);
        if (cached != null) {
            return cached;
        }
        String value = String.valueOf(id);
        if (SKILL_ID_STRINGS.size() < MAX_SKILL_ID_CACHE) {
            SKILL_ID_STRINGS.putIfAbsent(id, value);
        }
        return value;
    }

    /** 复用成员静态技能集合（label + id 字符串），避免每次 DSL 求值重建 LinkedHashSet。 */
    private static Set<String> staticSkillsOf(List<SkillLoadout> loadouts) {
        if (loadouts.isEmpty()) {
            return Set.of();
        }
        WeakSetEntry[] table = STATIC_SKILLS_CACHE.get();
        int slot = System.identityHashCode(loadouts) & IDENTITY_CACHE_MASK;
        WeakSetEntry existing = table[slot];
        if (existing != null && existing.keyRef().get() == loadouts) {
            return existing.value();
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
        table[slot] = new WeakSetEntry(new WeakReference<>(loadouts), immutable);
        return immutable;
    }

    private DslStateAdapter() {
    }

    public static BattleDslState toDslState(
            BattleContext ctx,
            MutableBattleState st,
            int subjectMemberIndex) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        return convertMutable(ctx, st, subjectMemberIndex);
    }

    public static BattleDslState toDslState(
            BattleContext ctx,
            BattleRuntimeState st,
            int subjectMemberIndex) {
        Objects.requireNonNull(ctx, "ctx must not be null");
        Objects.requireNonNull(st, "st must not be null");
        return convert(
                ctx,
                st.turn(),
                st.turnKind(),
                st.extraTurnMask(),
                st.sp(),
                st.ep(),
                st.dp(),
                st.hp(),
                st.token(),
                st.morale(),
                st.motivation(),
                st.fireMark(),
                st.iceMark(),
                st.lightMark(),
                st.thunderMark(),
                st.darkMark(),
                st.order(),
                st.skillCastCounts(),
                st.skillUseOffsets(),
                st.activeOdLevel(),
                st.odGauge(),
                st.enemyAlive(),
                st.enemyLabels(),
                st.enemyBarIndices(),
                st.enemyDps(),
                st.enemyHps(),
                st.enemyBreakRates(),
                st.enemyBrokens(),
                st.zoneElement(),
                st.statusIds(),
                st.statusTargets(),
                st.reinforcedMode(),
                st,
                subjectMemberIndex);
    }

    private static BattleDslState convertMutable(
            BattleContext ctx,
            MutableBattleState st,
            int subjectMemberIndex) {
        List<BattleUnitView> units = new ArrayList<>(ctx.partySize() + 1);
        BattleUnitView selectedSubject = null;
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            PartyMember member = ctx.party().get(memberIndex);
            boolean front = isFront(st, memberIndex);
            Map<Integer, Integer> statusCounts =
                    statusCounts(ctx.statusCatalog(), st, memberIndex);
            int memberBit = 1 << memberIndex;
            if ((st.activeExtraTurnMask() & memberBit) != 0
                    || (st.turnKind() == TurnKind.EXTRA && (st.extraTurnMask() & memberBit) != 0)) {
                statusCounts = withAdditionalTurnStatus(statusCounts);
            }
            boolean charging = hasChargingStatus(ctx.statusCatalog(), st, memberIndex);
            Set<String> elements = natureElements(member);
            List<SkillLoadout> loadouts = member.skills();
            Set<String> skills = staticSkillsOf(loadouts);
            Map<String, Integer> playedSkillCounts = null;
            for (int skillIndex = 0; skillIndex < loadouts.size(); skillIndex++) {
                int castCount = st.skillCastCount(memberIndex, skillIndex);
                if (castCount <= 0) {
                    continue;
                }
                SkillLoadout loadout = loadouts.get(skillIndex);
                if (playedSkillCounts == null) {
                    playedSkillCounts = LinkedHashMap.newLinkedHashMap(loadouts.size() * 2);
                }
                String label = loadout.skill().label();
                if (!label.isEmpty()) {
                    playedSkillCounts.put(label, castCount);
                }
                playedSkillCounts.put(skillIdString(loadout.skill().id()), castCount);
            }
            BattleUnitView view = BattleUnitView.builder()
                    .player(true)
                    .characterId(member.characterLabel())
                    .role(member.role())
                    .front(front)
                    .dead(st.hp(memberIndex) <= 0.0)
                    .charging(charging)
                    .dpRate(ratio(st.dp(memberIndex), member.stats().maxDp()))
                    // 我方无多管 HP 索引语义，按契约固定为 0.0。
                    .hpIndex(0.0)
                    .sp(st.sp(memberIndex))
                    .ep(st.ep(memberIndex))
                    .token(st.token(memberIndex))
                    .moraleLevel(st.morale(memberIndex))
                    .motivationLevel(st.motivation(memberIndex))
                    .fireMarkLevel(st.fireMark(memberIndex))
                    .iceMarkLevel(st.iceMark(memberIndex))
                    .lightMarkLevel(st.lightMark(memberIndex))
                    .thunderMarkLevel(st.thunderMark(memberIndex))
                    .darkMarkLevel(st.darkMark(memberIndex))
                    .reinforcedMode(st.reinforcedMode(memberIndex))
                    .natureElements(elements)
                    .skills(skills)
                    .playedSkillCounts(playedSkillCounts == null ? Map.of() : playedSkillCounts)
                    .specialStatusCounts(statusCounts)
                    .build();
            units.add(view);
            if (memberIndex == subjectMemberIndex) {
                selectedSubject = view;
            }
        }

        int aliveEnemies = 0;
        BattleUnitView firstEnemyUnit = null;
        int firstEnemySlot = -1;
        int contextEnemySlot = -1;
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (slot > 0 && !st.enemyAlive(slot)) {
                continue;
            }
            EnemySetup enemySetup = ctx.enemySetupForSlot(st.enemyLabel(slot));
            int targetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
            Map<Integer, Integer> enemyStatusCounts = statusCounts(ctx.statusCatalog(), st, targetIndex);
            Set<String> weakElements = weakElementsOf(enemySetup);
            boolean enemyDead = !st.enemyAlive(slot)
                    || (st.enemyHp(slot) <= 0.0
                            && st.enemyBarIndex(slot) >= Math.max(0, enemySetup.totalHpBars() - 1));
            if (!enemyDead) {
                aliveEnemies++;
            }
            int barIndex = st.enemyBarIndex(slot);
            BattleUnitView enemyUnit = BattleUnitView.builder()
                    .player(false)
                    .characterId(enemySetup.label())
                    .dead(enemyDead)
                    .broken(st.enemyBroken(slot))
                    .breakDownTurn(st.enemyBreakDownTurn(slot))
                    .hpIndex(enemyHpIndex(enemySetup, barIndex))
                    .damageRate(st.enemyBreakRate(slot) * 100.0)
                    .dpRate(ratio(st.enemyDp(slot), EnemyBarController.currentDpBarMax(enemySetup, barIndex)))
                    .weakElements(weakElements)
                    .specialStatusCounts(enemyStatusCounts)
                    .build();
            units.add(enemyUnit);
            if (firstEnemyUnit == null) {
                firstEnemyUnit = enemyUnit;
                firstEnemySlot = slot;
            }
            if (selectedSubject == null && subjectMemberIndex == targetIndex) {
                selectedSubject = enemyUnit;
                contextEnemySlot = slot;
            }
        }
        if (selectedSubject == null) {
            selectedSubject = firstEnemyUnit;
        }
        int effectiveEnemySlot = contextEnemySlot >= 0
                ? contextEnemySlot
                : (firstEnemySlot >= 0 ? firstEnemySlot : 0);
        return BattleDslState.builder()
                .subject(selectedSubject)
                .allUnits(units)
                .turn(st.turn())
                .overDriveGauge(st.odGauge())
                .overDrive(st.activeOdLevel() > 0)
                .enemyCount(aliveEnemies)
                .enemyCharge(hasChargingStatus(
                        ctx.statusCatalog(), st, BattleRuntimeState.targetIndexForEnemySlot(effectiveEnemySlot)))
                .targetBreakDownTurn(st.enemyBreakDownTurn(effectiveEnemySlot))
                .enemyChargeStep(st.enemyChargeStep(effectiveEnemySlot))
                .zone(resolveZoneName(ctx.statusCatalog(), st.zoneElement(), st))
                .build();
    }

    private static BattleDslState convert(
            BattleContext ctx,
            int turn,
            TurnKind turnKind,
            int extraTurnMask,
            int[] sp,
            int[] ep,
            double[] dp,
            double[] hp,
            int[] token,
            int[] morale,
            int[] motivation,
            int[] fireMark,
            int[] iceMark,
            int[] lightMark,
            int[] thunderMark,
            int[] darkMark,
            int[] order,
            int[] skillCastCounts,
            int[] skillUseOffsets,
            int activeOdLevel,
            double odGauge,
            boolean[] enemyAlive,
            String[] enemyLabels,
            int[] enemyBarIndices,
            double[] enemyDps,
            double[] enemyHps,
            double[] enemyBreakRates,
            boolean[] enemyBrokens,
            String zoneElement,
            int[] statusIds,
            int[] statusTargets,
            boolean[] reinforcedMode,
            BattleRuntimeState runtimeState,
            int subjectMemberIndex) {
        List<BattleUnitView> units = new ArrayList<>(ctx.partySize() + 1);
        BattleUnitView selectedSubject = null;
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            PartyMember member = ctx.party().get(memberIndex);
            boolean front = isFront(order, memberIndex);
            Map<Integer, Integer> statusCounts =
                    statusCounts(ctx.statusCatalog(), statusIds, statusTargets, memberIndex);
            if (turnKind == TurnKind.EXTRA && (extraTurnMask & (1 << memberIndex)) != 0) {
                statusCounts = withAdditionalTurnStatus(statusCounts);
            }
            boolean charging = hasChargingStatus(ctx.statusCatalog(), statusIds, statusTargets, memberIndex);
            Set<String> elements = natureElements(member);
            List<SkillLoadout> loadouts = member.skills();
            Set<String> skills = staticSkillsOf(loadouts);
            Map<String, Integer> playedSkillCounts = null;
            int baseOffset = skillUseOffsets[memberIndex];
            for (int skillIndex = 0; skillIndex < loadouts.size(); skillIndex++) {
                int castCount = skillCastCounts[baseOffset + skillIndex];
                if (castCount <= 0) {
                    continue;
                }
                SkillLoadout loadout = loadouts.get(skillIndex);
                if (playedSkillCounts == null) {
                    playedSkillCounts = LinkedHashMap.newLinkedHashMap(loadouts.size() * 2);
                }
                String label = loadout.skill().label();
                if (!label.isEmpty()) {
                    playedSkillCounts.put(label, castCount);
                }
                playedSkillCounts.put(skillIdString(loadout.skill().id()), castCount);
            }
            BattleUnitView view = BattleUnitView.builder()
                    .player(true)
                    .characterId(member.characterLabel())
                    .role(member.role())
                    .front(front)
                    .dead(hp[memberIndex] <= 0.0)
                    .charging(charging)
                    .dpRate(ratio(dp[memberIndex], member.stats().maxDp()))
                    // 我方无多管 HP 索引语义，按契约固定为 0.0。
                    .hpIndex(0.0)
                    .sp(sp[memberIndex])
                    .ep(ep[memberIndex])
                    .token(token[memberIndex])
                    .moraleLevel(morale[memberIndex])
                    .motivationLevel(motivation[memberIndex])
                    .fireMarkLevel(fireMark[memberIndex])
                    .iceMarkLevel(iceMark[memberIndex])
                    .lightMarkLevel(lightMark[memberIndex])
                    .thunderMarkLevel(thunderMark[memberIndex])
                    .darkMarkLevel(darkMark[memberIndex])
                    .reinforcedMode(reinforcedMode[memberIndex])
                    .natureElements(elements)
                    .skills(skills)
                    .playedSkillCounts(playedSkillCounts == null ? Map.of() : playedSkillCounts)
                    .specialStatusCounts(statusCounts)
                    .build();
            units.add(view);
            if (memberIndex == subjectMemberIndex) {
                selectedSubject = view;
            }
        }

        int aliveEnemies = 0;
        BattleUnitView firstEnemyUnit = null;
        int firstEnemySlot = -1;
        int contextEnemySlot = -1;
        for (int slot = 0; slot < BattleRuntimeState.MAX_ENEMY_SLOTS; slot++) {
            if (slot > 0 && !enemyAlive[slot]) {
                continue;
            }
            EnemySetup enemySetup = ctx.enemySetupForSlot(enemyLabels[slot]);
            int targetIndex = BattleRuntimeState.targetIndexForEnemySlot(slot);
            Map<Integer, Integer> enemyStatusCounts = statusCounts(
                    ctx.statusCatalog(), statusIds, statusTargets, targetIndex);
            Set<String> weakElements = weakElementsOf(enemySetup);
            boolean enemyDead = !enemyAlive[slot]
                    || (enemyHps[slot] <= 0.0
                            && enemyBarIndices[slot] >= Math.max(0, enemySetup.totalHpBars() - 1));
            if (!enemyDead) {
                aliveEnemies++;
            }
            int barIndex = enemyBarIndices[slot];
            BattleUnitView enemyUnit = BattleUnitView.builder()
                    .player(false)
                    .characterId(enemySetup.label())
                    .dead(enemyDead)
                    .broken(enemyBrokens[slot])
                    .breakDownTurn(runtimeState.enemyBreakDownTurn(slot))
                    .hpIndex(enemyHpIndex(enemySetup, barIndex))
                    .damageRate(enemyBreakRates[slot] * 100.0)
                    .dpRate(ratio(enemyDps[slot], EnemyBarController.currentDpBarMax(enemySetup, barIndex)))
                    .weakElements(weakElements)
                    .specialStatusCounts(enemyStatusCounts)
                    .build();
            units.add(enemyUnit);
            if (firstEnemyUnit == null) {
                firstEnemyUnit = enemyUnit;
                firstEnemySlot = slot;
            }
            if (selectedSubject == null && subjectMemberIndex == targetIndex) {
                selectedSubject = enemyUnit;
                contextEnemySlot = slot;
            }
        }
        if (selectedSubject == null) {
            selectedSubject = firstEnemyUnit;
        }
        int effectiveEnemySlot = contextEnemySlot >= 0
                ? contextEnemySlot
                : (firstEnemySlot >= 0 ? firstEnemySlot : 0);
        return BattleDslState.builder()
                .subject(selectedSubject)
                .allUnits(units)
                .turn(turn)
                .overDriveGauge(odGauge)
                .overDrive(activeOdLevel > 0)
                .enemyCount(aliveEnemies)
                .enemyCharge(hasChargingStatus(
                        ctx.statusCatalog(), statusIds, statusTargets,
                        BattleRuntimeState.targetIndexForEnemySlot(effectiveEnemySlot)))
                .targetBreakDownTurn(runtimeState.enemyBreakDownTurn(effectiveEnemySlot))
                .enemyChargeStep(runtimeState.enemyChargeStep(effectiveEnemySlot))
                .zone(resolveZoneName(ctx.statusCatalog(), zoneElement, statusIds))
                .build();
    }

    private static Set<String> weakElementsOf(EnemySetup enemySetup) {
        EnemyResistancesIr resistances = enemySetup.resistances();
        if (resistances == null) {
            return Set.of();
        }
        WeakSetEntry[] table = WEAK_ELEMENTS_CACHE.get();
        int slot = System.identityHashCode(resistances) & IDENTITY_CACHE_MASK;
        WeakSetEntry existing = table[slot];
        if (existing != null && existing.keyRef().get() == resistances) {
            return existing.value();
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
                    String element = entry.getKey();
                    if (weakElements != null) {
                        weakElements.add(element);
                    } else if (first == null && element != null) {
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
        table[slot] = new WeakSetEntry(new WeakReference<>(resistances), result);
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
        List<String> memberElements = member.elements();
        String weaponType = member.weaponType();
        if (memberElements.size() == 1) {
            return singleNatureElements(memberElements.getFirst(), weaponType);
        }
        if (memberElements.isEmpty()) {
            return singleNatureElements(member.element(), weaponType);
        }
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
        return elements;
    }

    /** 单元素或空元素成员的属性集合快路径。 */
    private static Set<String> singleNatureElements(String element, String weaponType) {
        if ("Void".equalsIgnoreCase(element)) {
            if (weaponType.isEmpty()) {
                return VOID_ELEMENTS;
            }
            Set<String> elements = new LinkedHashSet<>(VOID_ELEMENTS);
            elements.add(weaponType);
            return elements;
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

    private static boolean hasChargingStatus(
            StatusCatalog catalog, MutableBattleState st, int targetIndex) {
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) != targetIndex) {
                continue;
            }
            if (isChargingType(catalog, st.statusId(index))) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasChargingStatus(
            StatusCatalog catalog, int[] ids, int[] targets, int targetIndex) {
        for (int index = 0; index < ids.length; index++) {
            if (targets[index] != targetIndex) {
                continue;
            }
            if (isChargingType(catalog, ids[index])) {
                return true;
            }
        }
        return false;
    }

    private static boolean isChargingType(StatusCatalog catalog, int statusId) {
        SpecialStatusIr ir = catalog.rawById(statusId);
        if (ir == null) {
            return false;
        }
        String type = ir.type();
        return "Charge".equals(type) || "BuffCharge".equals(type);
    }

    private static String resolveZoneName(
            StatusCatalog catalog, String zoneElement, MutableBattleState st) {
        if (zoneElement != null && !zoneElement.isBlank()) {
            return zoneElement;
        }
        for (int index = st.statusCount() - 1; index >= 0; index--) {
            SpecialStatusIr ir = catalog.rawById(st.statusId(index));
            if (isZoneIr(ir)) {
                return ir.type();
            }
        }
        return BattleDslState.NO_ZONE;
    }

    private static String resolveZoneName(
            StatusCatalog catalog, String zoneElement, int[] statusIds) {
        if (zoneElement != null && !zoneElement.isBlank()) {
            return zoneElement;
        }
        for (int index = statusIds.length - 1; index >= 0; index--) {
            SpecialStatusIr ir = catalog.rawById(statusIds[index]);
            if (isZoneIr(ir)) {
                return ir.type();
            }
        }
        return BattleDslState.NO_ZONE;
    }

    private static boolean isZoneIr(SpecialStatusIr ir) {
        if (ir == null || !ir.category().isEmpty()) {
            return false;
        }
        String type = ir.type();
        return "Zone".equals(type) || type.endsWith("Zone") || type.endsWith("Territory");
    }

    private static boolean isFront(int[] order, int memberIndex) {
        int frontSlots = Math.min(BattleRuntimeState.FRONT_SLOTS, order.length);
        for (int position = 0; position < frontSlots; position++) {
            if (order[position] == memberIndex) {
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

    private static Map<Integer, Integer> statusCounts(
            StatusCatalog catalog,
            int[] ids,
            int[] targets,
            int targetIndex) {
        if (ids.length == 0) {
            return Map.of();
        }
        Map<Integer, Integer> counts = null;
        for (int index = 0; index < targets.length; index++) {
            if (targets[index] == targetIndex) {
                if (counts == null) {
                    counts = new LinkedHashMap<>();
                }
                int statusId = ids[index];
                SpecialStatusIr ir = catalog.rawById(statusId);
                int typeId = ir != null ? ir.typeId() : statusId;
                counts.merge(typeId, 1, Integer::sum);
            }
        }
        return counts == null ? Map.of() : counts;
    }

    private static Map<Integer, Integer> statusCounts(
            StatusCatalog catalog,
            MutableBattleState st,
            int targetIndex) {
        int count = st.statusCount();
        if (count == 0) {
            return Map.of();
        }
        Map<Integer, Integer> counts = null;
        for (int index = 0; index < count; index++) {
            if (st.statusTarget(index) == targetIndex) {
                if (counts == null) {
                    counts = new LinkedHashMap<>();
                }
                int statusId = st.statusId(index);
                SpecialStatusIr ir = catalog.rawById(statusId);
                int typeId = ir != null ? ir.typeId() : statusId;
                counts.merge(typeId, 1, Integer::sum);
            }
        }
        return counts == null ? Map.of() : counts;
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
