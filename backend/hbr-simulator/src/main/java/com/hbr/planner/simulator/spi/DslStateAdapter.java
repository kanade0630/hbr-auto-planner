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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 将模拟器状态转换为 DSL 评估视图。 */
public final class DslStateAdapter {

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
                st.sp(),
                st.ep(),
                st.dp(),
                st.hp(),
                st.token(),
                st.morale(),
                st.motivation(),
                st.fireMark(),
                st.iceMark(),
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
            boolean charging = hasChargingStatus(ctx.statusCatalog(), st, memberIndex);
            Set<String> elements = natureElements(member);
            if (!member.weaponType().isEmpty()) {
                elements.add(member.weaponType());
            }
            Set<String> skills = new LinkedHashSet<>();
            Map<String, Integer> playedSkillCounts = new LinkedHashMap<>();
            List<SkillLoadout> loadouts = member.skills();
            for (int skillIndex = 0; skillIndex < loadouts.size(); skillIndex++) {
                SkillLoadout loadout = loadouts.get(skillIndex);
                int castCount = st.skillCastCount(memberIndex, skillIndex);
                if (!loadout.skill().label().isEmpty()) {
                    skills.add(loadout.skill().label());
                    if (castCount > 0) {
                        playedSkillCounts.put(loadout.skill().label(), castCount);
                    }
                }
                String idKey = String.valueOf(loadout.skill().id());
                skills.add(idKey);
                if (castCount > 0) {
                    playedSkillCounts.put(idKey, castCount);
                }
            }
            BattleUnitView view = BattleUnitView.builder()
                    .player(true)
                    .characterId(member.characterLabel())
                    .role(member.role())
                    .front(front)
                    .dead(st.hp(memberIndex) <= 0.0)
                    .charging(charging)
                    .dpRate(ratio(st.dp(memberIndex), member.stats().maxDp()))
                    .hpIndex(ratio(st.hp(memberIndex), member.stats().maxHp()))
                    .sp(st.sp(memberIndex))
                    .ep(st.ep(memberIndex))
                    .token(st.token(memberIndex))
                    .moraleLevel(st.morale(memberIndex))
                    .motivationLevel(st.motivation(memberIndex))
                    .fireMarkLevel(st.fireMark(memberIndex))
                    .iceMarkLevel(st.iceMark(memberIndex))
                    .reinforcedMode(st.reinforcedMode(memberIndex))
                    .natureElements(elements)
                    .skills(skills)
                    .playedSkillCounts(playedSkillCounts)
                    .specialStatusCounts(statusCounts)
                    .build();
            units.add(view);
            if (memberIndex == subjectMemberIndex) {
                selectedSubject = view;
            }
        }

        int aliveEnemies = 0;
        BattleUnitView firstEnemyUnit = null;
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
            BattleUnitView enemyUnit = BattleUnitView.builder()
                    .player(false)
                    .characterId(enemySetup.label())
                    .dead(enemyDead)
                    .broken(st.enemyBroken(slot))
                    .damageRate(st.enemyBreakRate(slot) * 100.0)
                    .dpRate(ratio(st.enemyDp(slot), enemySetup.initialDp()))
                    .weakElements(weakElements)
                    .specialStatusCounts(enemyStatusCounts)
                    .build();
            units.add(enemyUnit);
            if (firstEnemyUnit == null) {
                firstEnemyUnit = enemyUnit;
            }
            if (selectedSubject == null && subjectMemberIndex == targetIndex) {
                selectedSubject = enemyUnit;
            }
        }
        if (selectedSubject == null) {
            selectedSubject = firstEnemyUnit;
        }
        return BattleDslState.builder()
                .subject(selectedSubject)
                .allUnits(units)
                .turn(st.turn())
                .overDriveGauge(st.odGauge())
                .overDrive(st.activeOdLevel() > 0)
                .enemyCount(aliveEnemies)
                .zone(resolveZoneName(ctx.statusCatalog(), st.zoneElement(), st))
                .build();
    }

    private static BattleDslState convert(
            BattleContext ctx,
            int turn,
            int[] sp,
            int[] ep,
            double[] dp,
            double[] hp,
            int[] token,
            int[] morale,
            int[] motivation,
            int[] fireMark,
            int[] iceMark,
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
            int subjectMemberIndex) {
        List<BattleUnitView> units = new ArrayList<>(ctx.partySize() + 1);
        BattleUnitView selectedSubject = null;
        for (int memberIndex = 0; memberIndex < ctx.partySize(); memberIndex++) {
            PartyMember member = ctx.party().get(memberIndex);
            boolean front = isFront(order, memberIndex);
            Map<Integer, Integer> statusCounts =
                    statusCounts(ctx.statusCatalog(), statusIds, statusTargets, memberIndex);
            boolean charging = hasChargingStatus(ctx.statusCatalog(), statusIds, statusTargets, memberIndex);
            Set<String> elements = natureElements(member);
            if (!member.weaponType().isEmpty()) {
                elements.add(member.weaponType());
            }
            Set<String> skills = new LinkedHashSet<>();
            Map<String, Integer> playedSkillCounts = new LinkedHashMap<>();
            List<SkillLoadout> loadouts = member.skills();
            int baseOffset = skillUseOffsets[memberIndex];
            for (int skillIndex = 0; skillIndex < loadouts.size(); skillIndex++) {
                SkillLoadout loadout = loadouts.get(skillIndex);
                int castCount = skillCastCounts[baseOffset + skillIndex];
                if (!loadout.skill().label().isEmpty()) {
                    skills.add(loadout.skill().label());
                    if (castCount > 0) {
                        playedSkillCounts.put(loadout.skill().label(), castCount);
                    }
                }
                String idKey = String.valueOf(loadout.skill().id());
                skills.add(idKey);
                if (castCount > 0) {
                    playedSkillCounts.put(idKey, castCount);
                }
            }
            BattleUnitView view = BattleUnitView.builder()
                    .player(true)
                    .characterId(member.characterLabel())
                    .role(member.role())
                    .front(front)
                    .dead(hp[memberIndex] <= 0.0)
                    .charging(charging)
                    .dpRate(ratio(dp[memberIndex], member.stats().maxDp()))
                    .hpIndex(ratio(hp[memberIndex], member.stats().maxHp()))
                    .sp(sp[memberIndex])
                    .ep(ep[memberIndex])
                    .token(token[memberIndex])
                    .moraleLevel(morale[memberIndex])
                    .motivationLevel(motivation[memberIndex])
                    .fireMarkLevel(fireMark[memberIndex])
                    .iceMarkLevel(iceMark[memberIndex])
                    .reinforcedMode(reinforcedMode[memberIndex])
                    .natureElements(elements)
                    .skills(skills)
                    .playedSkillCounts(playedSkillCounts)
                    .specialStatusCounts(statusCounts)
                    .build();
            units.add(view);
            if (memberIndex == subjectMemberIndex) {
                selectedSubject = view;
            }
        }

        int aliveEnemies = 0;
        BattleUnitView firstEnemyUnit = null;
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
            BattleUnitView enemyUnit = BattleUnitView.builder()
                    .player(false)
                    .characterId(enemySetup.label())
                    .dead(enemyDead)
                    .broken(enemyBrokens[slot])
                    .damageRate(enemyBreakRates[slot] * 100.0)
                    .dpRate(ratio(enemyDps[slot], enemySetup.initialDp()))
                    .weakElements(weakElements)
                    .specialStatusCounts(enemyStatusCounts)
                    .build();
            units.add(enemyUnit);
            if (firstEnemyUnit == null) {
                firstEnemyUnit = enemyUnit;
            }
            if (selectedSubject == null && subjectMemberIndex == targetIndex) {
                selectedSubject = enemyUnit;
            }
        }
        if (selectedSubject == null) {
            selectedSubject = firstEnemyUnit;
        }
        return BattleDslState.builder()
                .subject(selectedSubject)
                .allUnits(units)
                .turn(turn)
                .overDriveGauge(odGauge)
                .overDrive(activeOdLevel > 0)
                .enemyCount(aliveEnemies)
                .zone(resolveZoneName(ctx.statusCatalog(), zoneElement, statusIds))
                .build();
    }

    private static Set<String> weakElementsOf(EnemySetup enemySetup) {
        Set<String> weakElements = new LinkedHashSet<>();
        EnemyResistancesIr resistances = enemySetup.resistances();
        if (resistances != null) {
            resistances.elementWeaknessBonus().forEach((element, bonus) -> {
                if (bonus != null && bonus > 0.0) {
                    weakElements.add(element);
                }
            });
        }
        return weakElements;
    }

    /**
     * 构造成员的属性集合；Void 属性视为同时具备全部元素属性。
     *
     * @param member 队伍成员
     * @return 属性集合，元素为空时返回空集合
     */
    private static Set<String> natureElements(PartyMember member) {
        Set<String> elements = new LinkedHashSet<>();
        if ("Void".equalsIgnoreCase(member.element())) {
            elements.add("Void");
            elements.add("Fire");
            elements.add("Ice");
            elements.add("Thunder");
            elements.add("Light");
            elements.add("Dark");
            return elements;
        }
        if (!member.element().isEmpty()) {
            elements.add(member.element());
        }
        return elements;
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
        SpecialStatusIr ir = catalog.findById(statusId).orElse(null);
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
            SpecialStatusIr ir = catalog.findById(st.statusId(index)).orElse(null);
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
            SpecialStatusIr ir = catalog.findById(statusIds[index]).orElse(null);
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
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (int index = 0; index < targets.length; index++) {
            if (targets[index] == targetIndex) {
                int statusId = ids[index];
                int typeId = catalog.findById(statusId).map(SpecialStatusIr::typeId).orElse(statusId);
                counts.merge(typeId, 1, Integer::sum);
            }
        }
        return counts;
    }

    private static Map<Integer, Integer> statusCounts(
            StatusCatalog catalog,
            MutableBattleState st,
            int targetIndex) {
        if (st.statusCount() == 0) {
            return Map.of();
        }
        Map<Integer, Integer> counts = new LinkedHashMap<>();
        for (int index = 0; index < st.statusCount(); index++) {
            if (st.statusTarget(index) == targetIndex) {
                int statusId = st.statusId(index);
                int typeId = catalog.findById(statusId).map(SpecialStatusIr::typeId).orElse(statusId);
                counts.merge(typeId, 1, Integer::sum);
            }
        }
        return counts;
    }

    private static double ratio(double value, double maximum) {
        return maximum <= 0.0 ? 0.0 : value / maximum;
    }
}
