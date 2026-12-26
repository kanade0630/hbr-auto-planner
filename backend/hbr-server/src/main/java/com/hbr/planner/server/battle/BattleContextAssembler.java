package com.hbr.planner.server.battle;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.core.stat.BaseStatCalculator;
import com.hbr.planner.core.stat.BaseStatInput;
import com.hbr.planner.core.stat.BaseStatResult;
import com.hbr.planner.core.stat.EquipmentStatBonuses;
import com.hbr.planner.core.stat.ResourceStats;
import com.hbr.planner.core.stat.SixStats;
import com.hbr.planner.core.stat.StatOverrides;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledAccessory;
import com.hbr.planner.model.ir.CompiledBooster;
import com.hbr.planner.model.ir.CompiledCharacter;
import com.hbr.planner.model.ir.CompiledChip;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.server.data.MasterDataRegistry;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 将接口请求装配为战斗模拟上下文。 */
@Component
public class BattleContextAssembler {

    private static final String STYLE = "STYLE";
    private static final String GENERALIZED = "GENERALIZED";
    private static final String MASTER = "MASTER";
    private static final String ORB = "ORB";

    private final MasterDataRegistry registry;

    public BattleContextAssembler(MasterDataRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    public BattleContext assemble(BattleSetupRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("setup 不能为空");
        }
        BattleMode mode = request.mode() == null ? BattleMode.NORMAL : request.mode();
        int maxTurns = request.maxTurns() == null ? 10 : request.maxTurns();
        if (maxTurns <= 0) {
            throw new IllegalArgumentException("maxTurns 必须大于 0");
        }
        List<PartyMemberRequest> requests = request.party();
        if (requests == null || requests.isEmpty() || requests.size() > 6) {
            throw new IllegalArgumentException("party 人数必须为 1 到 6");
        }
        List<PartyMember> members = assembleMembers(requests).stream().map(AssembledMember::member).toList();
        EnemySetup enemy = assembleEnemy(request.enemy());
        List<ScoreAttackRuleIr> rules = resolveRules(request.scoreAttackId(), request.ruleIds(),
                request.ruleLabels());
        return new BattleContext(mode, registry.battleConfig(), members, enemy, rules,
                registry.statusCatalog(), maxTurns);
    }

    public List<AssembledMember> assembleMembers(List<PartyMemberRequest> requests) {
        if (requests == null || requests.isEmpty() || requests.size() > 6) {
            throw new IllegalArgumentException("party 人数必须为 1 到 6");
        }
        List<AssembledMember> result = new ArrayList<>();
        for (int position = 0; position < requests.size(); position++) {
            result.add(assembleMember(requests.get(position), position));
        }
        return List.copyOf(result);
    }

    private AssembledMember assembleMember(PartyMemberRequest request, int position) {
        if (request == null) {
            throw new IllegalArgumentException("party 成员不能为空");
        }
        int limitBreak = request.limitBreak() == null ? 0 : request.limitBreak();
        if (limitBreak < 0) {
            throw new IllegalArgumentException("limitBreak 不能小于 0");
        }
        CompiledStyle style = null;
        CompiledCharacter character = null;
        if (request.styleId() != null && request.styleId() > 0) {
            style = registry.findStyleById(request.styleId())
                    .orElseThrow(() -> new NoSuchElementException("未找到风格: " + request.styleId()));
            String characterLabel = request.characterLabel() == null || request.characterLabel().isBlank()
                    ? style.characterLabel() : request.characterLabel();
            character = registry.findCharacterByLabel(characterLabel)
                    .orElseThrow(() -> new NoSuchElementException("未找到角色: " + characterLabel));
        } else if (request.characterLabel() != null && !request.characterLabel().isBlank()) {
            character = registry.findCharacterByLabel(request.characterLabel())
                    .orElseThrow(() -> new NoSuchElementException("未找到角色: " + request.characterLabel()));
        }
        BaseStatResult statResult = computeMemberStats(request, style, character);
        List<AvailableSkillDto> available = resolveAvailableSkills(request, style, character);
        List<CompiledSkill> resolved = resolveSkillObjects(request, style, character, available);
        int index = request.index() == null ? position : request.index();
        String characterLabel = character == null ? "" : character.label();
        int styleId = style == null ? 0 : style.id();
        String role = style == null ? "" : style.role();
        String element = style == null || style.elements().isEmpty() ? "" : style.elements().getFirst();
        String weaponType = style == null ? "" : style.weaponType();
        EquipmentConfig equipment = equipment(request);
        List<SkillLoadout> loadouts = buildLoadouts(resolved, request.skillLevel(), limitBreak);
        List<CompiledPassive> passives = resolvePassives(style);
        MemberStats stats = memberStats(statResult);
        PartyMember member = new PartyMember(index, characterLabel, styleId, role, element, weaponType,
                stats, loadouts, passives, equipment, limitBreak);
        return new AssembledMember(member, statResult, available, resolved);
    }

    public BaseStatResult computeMemberStats(PartyMemberRequest request, CompiledStyle style,
            CompiledCharacter character) {
        if (request == null) {
            throw new IllegalArgumentException("party 成员不能为空");
        }
        int limitBreak = request.limitBreak() == null ? 0 : request.limitBreak();
        if (limitBreak < 0) {
            throw new IllegalArgumentException("limitBreak 不能小于 0");
        }
        int level = request.level() == null
                ? (character == null ? 1 : character.maxLevel()) : request.level();
        SixStats characterBase = character == null ? SixStats.ZERO : characterBase(character, level);
        SixStats styleGrowth = style == null ? SixStats.ZERO : styleBase(style);
        SixStats limitBreakBonus = request.limitBreakBonusOverride() != null
                ? request.limitBreakBonusOverride().toSixStats()
                : uniform(style == null ? 0 : style.statUpPerLimitBreak() * limitBreak);
        boolean useFullAbilityTree = request.abilityTreeBonusOverride() == null
                && (request.useFullAbilityTree() == null || request.useFullAbilityTree());
        SixStats abilityTreeBonus;
        if (request.abilityTreeBonusOverride() != null) {
            abilityTreeBonus = request.abilityTreeBonusOverride().toSixStats();
        } else if (useFullAbilityTree) {
            abilityTreeBonus = bonusInt(style == null ? null : style.abilityTreeStatTotals()).sixStats();
        } else {
            abilityTreeBonus = SixStats.ZERO;
        }
        SixStats reinforcement = request.reinforcementBonus() == null
                ? SixStats.ZERO : request.reinforcementBonus().toSixStats();
        SixStats reincarnation = request.reincarnationBonus() == null
                ? SixStats.ZERO : request.reincarnationBonus().toSixStats();
        EquipmentStatBonuses equipment = equipmentBonuses(request);
        ResourceStats baseResources = resourceStats(character, style, level, useFullAbilityTree);
        StatOverrides overrides = request.overrides() == null
                ? StatOverrides.NONE : request.overrides().toStatOverrides();
        return BaseStatCalculator.calculate(new BaseStatInput(characterBase, styleGrowth, limitBreakBonus,
                abilityTreeBonus, reinforcement, reincarnation, equipment, baseResources, overrides));
    }

    public List<AvailableSkillDto> resolveAvailableSkills(PartyMemberRequest request, CompiledStyle style,
            CompiledCharacter character) {
        if (request == null) {
            return List.of();
        }
        Map<Integer, AvailableSkillDto> result = new LinkedHashMap<>();
        if (style != null) {
            for (Integer skillId : style.skillIds()) {
                addAvailable(result, skillId, STYLE);
            }
            String characterLabel = style.characterLabel();
            for (CompiledStyle other : registry.findStylesByCharacter(characterLabel)) {
                if (other.id() != style.id() && other.generalized()) {
                    for (Integer skillId : other.skillIds()) {
                        addAvailable(result, skillId, GENERALIZED);
                    }
                }
            }
        }
        if (character != null) {
            for (CompiledSkill skill : character.masterSkills()) {
                result.putIfAbsent(skill.id(), dto(skill, MASTER));
            }
        }
        List<Integer> accessoryIds = request.accessoryIds() == null ? List.of() : request.accessoryIds();
        for (Integer accessoryId : accessoryIds) {
            CompiledAccessory accessory = registry.findAccessoryById(accessoryId)
                    .orElseThrow(() -> new NoSuchElementException("未找到饰品: " + accessoryId));
            for (CompiledSkill skill : accessory.orbSkills()) {
                result.putIfAbsent(skill.id(), dto(skill, ORB));
            }
        }
        return List.copyOf(result.values());
    }

    private void addAvailable(Map<Integer, AvailableSkillDto> result, Integer skillId, String source) {
        if (skillId == null) {
            return;
        }
        CompiledSkill skill = registry.findSkillById(skillId)
                .orElseThrow(() -> new NoSuchElementException("未找到技能: " + skillId));
        result.putIfAbsent(skill.id(), dto(skill, source));
    }

    private static AvailableSkillDto dto(CompiledSkill skill, String source) {
        return new AvailableSkillDto(skill.id(), skill.label(), skill.name().ja(), skill.name().displayZh(),
                skill.spCost(), skill.maxLevel(), skill.hitCount(), skill.targetType().name(), source);
    }

    private List<CompiledSkill> resolveSkillObjects(PartyMemberRequest request, CompiledStyle style,
            CompiledCharacter character, List<AvailableSkillDto> available) {
        if (request.skillIds() != null && !request.skillIds().isEmpty()) {
            List<CompiledSkill> result = new ArrayList<>();
            for (Integer skillId : request.skillIds()) {
                result.add(registry.findSkillById(skillId)
                        .orElseThrow(() -> new NoSuchElementException("未找到技能: " + skillId)));
            }
            return List.copyOf(result);
        }
        return available.stream().map(item -> registry.findSkillById(item.id()).orElseThrow()).toList();
    }

    private List<SkillLoadout> buildLoadouts(List<CompiledSkill> skills, Integer skillLevel,
            int limitBreak) {
        int level = skillLevel == null ? 10 : skillLevel;
        List<SkillLoadout> result = new ArrayList<>();
        for (CompiledSkill skill : skills) {
            int effectiveLevel = Math.max(1, Math.min(level, Math.max(1, skill.maxLevel())));
            int useCount = -1;
            List<Integer> byRank = skill.useCountByRank();
            if (!byRank.isEmpty()) {
                int rank = Math.min(limitBreak, byRank.size() - 1);
                useCount = Math.max(-1, byRank.get(rank));
            }
            result.add(new SkillLoadout(skill, effectiveLevel, useCount));
        }
        return List.copyOf(result);
    }

    private List<CompiledPassive> resolvePassives(CompiledStyle style) {
        if (style == null) {
            return List.of();
        }
        List<CompiledPassive> result = new ArrayList<>();
        for (Integer passiveId : style.passiveIds()) {
            registry.findPassiveById(passiveId).ifPresent(result::add);
        }
        return List.copyOf(result);
    }

    public EnemySetup assembleEnemy(EnemySetupRequest request) {
        if (request == null) {
            return EnemySetup.dummy(0, 0);
        }
        CompiledEnemy compiled = null;
        if (request.enemyLabel() != null && !request.enemyLabel().isBlank()) {
            compiled = registry.findEnemyByLabel(request.enemyLabel())
                    .orElseThrow(() -> new NoSuchElementException("未找到敌人: " + request.enemyLabel()));
        } else if (request.enemyId() != null) {
            compiled = registry.findEnemyById(request.enemyId())
                    .orElseThrow(() -> new NoSuchElementException("未找到敌人: " + request.enemyId()));
        }
        if (compiled != null) {
            EnemySetup base = EnemySetup.fromCompiled(compiled);
            return new EnemySetup(base.label(),
                    request.paramBorder() == null ? base.paramBorder() : request.paramBorder(),
                    request.atkRate() == null ? base.atkRate() : request.atkRate(),
                    base.paramDef(), base.paramDiffRate(), base.destructionRatePerHit(),
                    base.resistances(), base.dpBars(), base.hpBars(), base.elementShield(),
                    base.baseBreakRate(), base.maxBreakRate(), base.breakDownTurn(), base.odRate());
        }
        Double dp = request.dummyDp();
        Double hp = request.dummyHp();
        if (dp == null || hp == null || !Double.isFinite(dp) || !Double.isFinite(hp) || dp < 0 || hp < 0) {
            throw new IllegalArgumentException("木桩 DP/HP 必须为非负有限数");
        }
        return EnemySetup.dummy(dp, hp);
    }

    public List<ScoreAttackRuleIr> resolveRules(Integer scoreAttackId, List<Integer> ruleIds,
            List<String> ruleLabels) {
        Set<ScoreAttackRuleIr> result = new LinkedHashSet<>();
        if (scoreAttackId != null) {
            var scoreAttack = registry.findScoreAttackById(scoreAttackId)
                    .orElseThrow(() -> new NoSuchElementException("未找到积分挑战: " + scoreAttackId));
            result.addAll(scoreAttack.rules());
        }
        if (ruleIds != null) {
            for (Integer ruleId : ruleIds) {
                result.add(registry.findRuleById(ruleId)
                        .orElseThrow(() -> new NoSuchElementException("未找到规则: " + ruleId)));
            }
        }
        if (ruleLabels != null) {
            for (String ruleLabel : ruleLabels) {
                result.add(registry.findRuleByLabel(ruleLabel)
                        .orElseThrow(() -> new NoSuchElementException("未找到规则: " + ruleLabel)));
            }
        }
        return List.copyOf(result);
    }

    private EquipmentConfig equipment(PartyMemberRequest request) {
        boolean ring = Boolean.TRUE.equals(request.ring());
        boolean silver = Boolean.TRUE.equals(request.silverNecklace());
        boolean earring = Boolean.TRUE.equals(request.hpEarring());
        int hitCount = request.hitCount() == null ? 0 : request.hitCount();
        if (earring && hitCount <= 0) {
            throw new IllegalArgumentException("装备 HP/DP 耳环时 hitCount 必须大于 0");
        }
        return new EquipmentConfig(ring, silver, earring, Math.max(0, hitCount));
    }

    private EquipmentStatBonuses equipmentBonuses(PartyMemberRequest request) {
        SixStats accessoryStats = SixStats.ZERO;
        ResourceStats accessoryResources = ResourceStats.ZERO;
        if (request.accessoryIds() != null) {
            for (Integer accessoryId : request.accessoryIds()) {
                CompiledAccessory accessory = registry.findAccessoryById(accessoryId)
                        .orElseThrow(() -> new NoSuchElementException("未找到饰品: " + accessoryId));
                Bonus bonus = bonus(accessory.statBonuses());
                accessoryStats = accessoryStats.plus(bonus.sixStats());
                accessoryResources = accessoryResources.plus(bonus.resources());
            }
        }
        SixStats boosterStats = SixStats.ZERO;
        ResourceStats boosterResources = ResourceStats.ZERO;
        if (request.boosterId() != null) {
            CompiledBooster booster = registry.findBoosterById(request.boosterId())
                    .orElseThrow(() -> new NoSuchElementException("未找到增幅器: " + request.boosterId()));
            Bonus bonus = bonus(booster.statBonuses());
            boosterStats = bonus.sixStats();
            boosterResources = bonus.resources();
        }
        SixStats chipStats = SixStats.ZERO;
        ResourceStats chipResources = ResourceStats.ZERO;
        if (request.chipIds() != null) {
            for (Integer chipId : request.chipIds()) {
                CompiledChip chip = registry.findChipById(chipId)
                        .orElseThrow(() -> new NoSuchElementException("未找到芯片: " + chipId));
                Bonus bonus = bonus(chip.statBonuses());
                chipStats = chipStats.plus(bonus.sixStats());
                chipResources = chipResources.plus(bonus.resources());
            }
        }
        return new EquipmentStatBonuses(accessoryStats, boosterStats, chipStats,
                accessoryResources, boosterResources, chipResources);
    }

    private static SixStats characterBase(CompiledCharacter character, int level) {
        double ratio = levelRatio(character, level);
        Map<String, List<Integer>> ranges = character.baseParamRanges();
        return new SixStats(interpolate(ranges, "str", ratio), interpolate(ranges, "dex", ratio),
                interpolate(ranges, "con", ratio), interpolate(ranges, "spr", ratio),
                interpolate(ranges, "wis", ratio), interpolate(ranges, "luk", ratio));
    }

    private static double levelRatio(CompiledCharacter character, int level) {
        int minLevel = character.minLevel();
        int maxLevel = character.maxLevel();
        if (maxLevel <= minLevel) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, (double) (level - minLevel) / (maxLevel - minLevel)));
    }

    private static double interpolate(Map<String, List<Integer>> ranges, String key, double ratio) {
        List<Integer> range = ranges.get(key);
        if (range == null || range.isEmpty()) {
            return 0.0;
        }
        double min = range.get(0);
        double max = range.size() > 1 ? range.get(1) : min;
        return min + (max - min) * ratio;
    }

    private static SixStats styleBase(CompiledStyle style) {
        Map<String, Integer> values = style.baseParams();
        return new SixStats(values.getOrDefault("str", 0), values.getOrDefault("dex", 0),
                values.getOrDefault("con", 0), values.getOrDefault("spr", 0),
                values.getOrDefault("wis", 0), values.getOrDefault("luk", 0));
    }

    private static ResourceStats resourceStats(CompiledCharacter character, CompiledStyle style, int level,
            boolean useFullAbilityTree) {
        double dp = 0.0;
        double hp = 0.0;
        if (character != null) {
            double ratio = levelRatio(character, level);
            dp += interpolate(character.baseParamRanges(), "dp", ratio);
            hp += interpolate(character.baseParamRanges(), "hp", ratio);
        }
        if (style != null) {
            dp += style.baseParams().getOrDefault("dp", 0);
            hp += style.baseParams().getOrDefault("hp", 0);
            // 能力树 DP/HP 加成仅在启用完整能力树且未手动覆盖时计入基础资源。
            if (useFullAbilityTree) {
                ResourceStats treeResources = bonusInt(style.abilityTreeStatTotals()).resources();
                dp += treeResources.dp();
                hp += treeResources.hp();
            }
        }
        return new ResourceStats(dp, hp);
    }

    private static Bonus bonusInt(Map<String, Integer> values) {
        Map<String, Double> converted = new LinkedHashMap<>();
        if (values != null) {
            values.forEach((key, value) -> converted.put(key, value == null ? 0.0 : value.doubleValue()));
        }
        return bonus(converted);
    }

    private static Bonus bonus(Map<String, Double> values) {
        Map<String, Double> source = values == null ? Map.of() : values;
        double str = value(source, "Power");
        double dex = value(source, "Dexterity");
        double vit = value(source, "Toughness");
        double spr = value(source, "Spirit");
        double intel = value(source, "Wisdom");
        double luck = value(source, "Luck");
        double all = value(source, "ParamAll");
        return new Bonus(new SixStats(str + all, dex + all, vit + all, spr + all, intel + all, luck + all),
                new ResourceStats(value(source, "Dp"), value(source, "Hp")));
    }

    private static double value(Map<String, Double> source, String key) {
        Double value = source.get(key);
        return value == null ? 0.0 : value;
    }

    private static SixStats uniform(double value) {
        return new SixStats(value, value, value, value, value, value);
    }

    private static MemberStats memberStats(BaseStatResult result) {
        return new MemberStats(round(result.finalStats().str()), round(result.finalStats().dex()),
                round(result.finalStats().vit()), round(result.finalStats().spr()),
                round(result.finalStats().intel()), round(result.finalStats().luck()),
                roundLong(result.finalResources().dp()), roundLong(result.finalResources().hp()));
    }

    private static int round(double value) {
        return (int) Math.max(0, Math.round(value));
    }

    private static long roundLong(double value) {
        return Math.max(0L, Math.round(value));
    }

    private record Bonus(SixStats sixStats, ResourceStats resources) {
    }
}
