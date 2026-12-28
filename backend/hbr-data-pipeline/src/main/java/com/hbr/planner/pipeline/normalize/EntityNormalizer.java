package com.hbr.planner.pipeline.normalize;

import com.hbr.planner.model.ir.CompiledAccessory;
import com.hbr.planner.model.ir.CompiledBooster;
import com.hbr.planner.model.ir.CompiledCharacter;
import com.hbr.planner.model.ir.CompiledChip;
import com.hbr.planner.model.ir.CompiledLatentAbility;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.model.ir.CompiledSupportSkill;
import com.hbr.planner.model.ir.ConditionalStatBonus;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.RoleAbilityIr;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** 将角色、风格、技能、被动与附属实体编译为不可变 IR。 */
public final class EntityNormalizer {

    private final SkillNormalizer skills;
    private final LocalizationOverlay localization;

    public EntityNormalizer(SkillNormalizer skills, LocalizationOverlay localization) {
        this.skills = skills;
        this.localization = localization;
    }

    public List<SpecialStatusIr> specialStatuses(JsonNode statuses, JsonNode types) {
        Map<String, Integer> typeIds = new HashMap<>();
        for (JsonNode type : types) {
            typeIds.put(JsonSupport.text(type, "name"), JsonSupport.integer(type, "id", 0));
        }
        List<SpecialStatusIr> result = new ArrayList<>();
        for (JsonNode status : statuses) {
            String type = JsonSupport.text(status, "type");
            result.add(new SpecialStatusIr(
                    JsonSupport.integer(status, "id", 0), typeIds.getOrDefault(type, 0),
                    JsonSupport.text(status, "label"), type,
                    JsonSupport.text(status, "positive_type"), JsonSupport.text(status, "category"),
                    JsonSupport.text(status, "limit_category"),
                    JsonSupport.bool(status, "remove_buff", false),
                    JsonSupport.bool(status, "remove_debuff", false),
                    JsonSupport.bool(status, "debuff_guard", false),
                    JsonSupport.bool(status, "icon_element", false),
                    JsonSupport.bool(status, "show_icon_from_passive", false),
                    JsonSupport.bool(status, "forced_one", false)));
        }
        return result;
    }

    public List<RoleAbilityIr> roleAbilities(JsonNode root) {
        JsonNode ja = root.path("ja_JP");
        JsonNode cn = root.path("zh_CN");
        JsonNode tw = root.path("zh_TW");
        List<RoleAbilityIr> result = new ArrayList<>();
        for (var property : ja.properties()) {
            String label = property.getKey();
            JsonNode j = property.getValue();
            JsonNode c = cn.path(label);
            JsonNode t = tw.path(label);
            result.add(new RoleAbilityIr(
                    label, JsonSupport.text(j, "Icon"),
                    new LocalizedText(JsonSupport.text(j, "Name"), JsonSupport.text(c, "Name"),
                            JsonSupport.text(t, "Name")),
                    new LocalizedText(JsonSupport.text(j, "Desc"), JsonSupport.text(c, "Desc"),
                            JsonSupport.text(t, "Desc")),
                    new LocalizedText(JsonSupport.text(j, "Sub"), JsonSupport.text(c, "Sub"),
                            JsonSupport.text(t, "Sub"))));
        }
        return result;
    }

    public List<CompiledSkill> skills(JsonNode raw) {
        List<CompiledSkill> result = new ArrayList<>();
        for (JsonNode skill : raw) {
            result.add(skills.normalize(skill, localization));
        }
        return result;
    }

    public List<CompiledPassive> passives(JsonNode raw) {
        // 采集原始条目：原始 ID 形如 styleId * 100 + lb，部分条目带 .5 小数，必须向下取整。
        List<PassiveEntry> entries = new ArrayList<>();
        int index = 0;
        for (JsonNode passive : raw) {
            JsonNode idNode = passive == null ? null : passive.get("id");
            long truncated = idNode == null || idNode.isNull()
                    ? 0L : (long) Math.floor(idNode.asDouble());
            int styleId = truncated <= 0 ? 0 : Math.toIntExact(truncated / 100);
            entries.add(new PassiveEntry(passive, index++,
                    styleId, JsonSupport.integer(passive, "lb", 0),
                    JsonSupport.text(passive, "label")));
        }
        // 按 (styleId, lb, label) 确定性排序，原始下标仅用于稳定兜底。
        entries.sort(Comparator
                .comparingInt(PassiveEntry::styleId)
                .thenComparingInt(PassiveEntry::limitBreak)
                .thenComparing(PassiveEntry::label)
                .thenComparingInt(PassiveEntry::index));
        List<CompiledPassive> result = new ArrayList<>();
        Map<Integer, Integer> sequenceByStyle = new HashMap<>();
        for (PassiveEntry entry : entries) {
            int styleId = entry.styleId();
            int uniqueId;
            if (styleId > 0) {
                int sequence = sequenceByStyle.getOrDefault(styleId, 0);
                if (sequence >= 100) {
                    throw new IllegalStateException("单个风格的被动数量超过 100，无法生成唯一 ID: styleId="
                            + styleId);
                }
                // 保持 uniqueId / 100 == styleId，且不会与共享被动 ID（如 57000002）冲突。
                uniqueId = Math.addExact(Math.multiplyExact(styleId, 100), sequence);
                sequenceByStyle.put(styleId, sequence + 1);
            } else {
                uniqueId = JsonSupport.integer(entry.raw(), "id", 0);
            }
            result.add(passive(entry.raw(), uniqueId));
        }
        return result;
    }

    public CompiledPassive passive(JsonNode raw) {
        return passive(raw, JsonSupport.integer(raw, "id", 0));
    }

    private CompiledPassive passive(JsonNode raw, int idOverride) {
        JsonNode metadata = raw.path("passive");
        JsonNode source = metadata.isObject() && !metadata.isEmpty() ? metadata : raw;
        String label = JsonSupport.text(raw, "label");
        return new CompiledPassive(
                idOverride, label,
                localization.text(JsonSupport.text(raw, "name"), label),
                localization.text(JsonSupport.text(raw, "desc"), label + ".desc"),
                EffectTiming.fromRaw(JsonSupport.text(source, "timing")).orElse(EffectTiming.NONE),
                JsonSupport.text(source, "condition"), JsonSupport.integer(source, "activ_rate", 0),
                JsonSupport.integer(source, "limit", 0), JsonSupport.integer(raw, "lb", 0),
                JsonSupport.text(raw, "card_form"),
                skills.compileParts(raw.get("parts"), label));
    }

    /** 被动原始条目及其排序键。 */
    private record PassiveEntry(JsonNode raw, int index, int styleId, int limitBreak, String label) {
    }

    public List<CompiledLatentAbility> latentAbilities(JsonNode raw) {
        List<CompiledLatentAbility> result = new ArrayList<>();
        for (JsonNode latent : raw) {
            String label = JsonSupport.text(latent, "label");
            JsonNode passive = null;
            for (JsonNode effect : JsonSupport.array(latent, "effects")) {
                if ("PassiveSkill".equals(JsonSupport.text(effect, "type"))
                        && effect.path("skill").isObject()) {
                    passive = effect.path("skill");
                    break;
                }
            }
            JsonNode source = passive == null ? latent : passive;
            result.add(new CompiledLatentAbility(
                    JsonSupport.integer(latent, "id", 0), label,
                    JsonSupport.text(latent, "chara_label"),
                    localization.text(JsonSupport.text(latent, "name"), label),
                    localization.text(JsonSupport.text(latent, "desc"), label + ".desc"),
                    EffectTiming.fromRaw(JsonSupport.text(source, "timing")).orElse(EffectTiming.NONE),
                    JsonSupport.text(source, "condition"), JsonSupport.integer(source, "limit", 0),
                    skills.compileParts(source.get("parts"), label)));
        }
        return result;
    }

    public List<CompiledSupportSkill> supportSkills(JsonNode raw) {
        List<CompiledSupportSkill> result = new ArrayList<>();
        for (JsonNode group : raw) {
            for (JsonNode entry : JsonSupport.array(group, "list")) {
                JsonNode passive = entry.path("passive");
                String label = JsonSupport.text(entry, "label");
                result.add(new CompiledSupportSkill(
                        JsonSupport.integer(entry, "id", 0), label,
                        localization.text(JsonSupport.text(passive, "name"), label),
                        localization.text(JsonSupport.text(passive, "desc"), label + ".desc"),
                        EffectTiming.fromRaw(JsonSupport.text(passive, "timing")).orElse(EffectTiming.NONE),
                        JsonSupport.text(passive, "condition"),
                        skills.compileParts(passive.get("parts"), label)));
            }
        }
        return result;
    }

    public List<CompiledAccessory> accessories(JsonNode raw) {
        List<CompiledAccessory> result = new ArrayList<>();
        for (JsonNode accessory : raw) {
            String label = JsonSupport.text(accessory, "label");
            // 固定被动：来自 effects 中 type 为 PassiveSkill 且 skill 为对象的条目。
            List<CompiledPassive> fixedPassives = new ArrayList<>();
            for (JsonNode effect : JsonSupport.array(accessory, "effects")) {
                if ("PassiveSkill".equals(JsonSupport.text(effect, "type"))
                        && effect.path("skill").isObject()) {
                    fixedPassives.add(passive(effect.path("skill")));
                }
            }
            List<CompiledPassive> random = new ArrayList<>();
            // 条件/随机属性加成：来自 rng_eff 中 category 为 Ability 且无 skill 的条目。
            List<ConditionalStatBonus> conditionalStatBonuses = new ArrayList<>();
            for (JsonNode group : JsonSupport.array(accessory, "rng_eff")) {
                if (group.isArray()) {
                    for (JsonNode effect : group) {
                        if ("PassiveSkill".equals(JsonSupport.text(effect, "type"))
                                && effect.path("skill").isObject()) {
                            random.add(passive(effect.path("skill")));
                        } else if ("Ability".equals(JsonSupport.text(effect, "category"))
                                && (!effect.has("skill") || effect.get("skill").isNull())) {
                            String type = JsonSupport.text(effect, "type");
                            JsonNode value = effect.get("value");
                            double amount = value != null && value.isArray() && !value.isEmpty()
                                    ? value.get(0).asDouble() : 0.0;
                            String condition = JsonSupport.text(effect, "condition");
                            conditionalStatBonuses.add(
                                    new ConditionalStatBonus(type, amount, condition));
                        }
                    }
                }
            }
            List<CompiledSkill> orbSkills = new ArrayList<>();
            for (JsonNode skill : JsonSupport.array(accessory, "skill")) {
                orbSkills.add(skills.normalize(skill, localization));
            }
            result.add(new CompiledAccessory(
                    JsonSupport.integer(accessory, "id", 0), label,
                    localization.text(JsonSupport.text(accessory, "name"), label),
                    localization.text(JsonSupport.text(accessory, "text"), label + ".text"),
                    JsonSupport.integer(accessory, "rarity", 0),
                    JsonSupport.integer(accessory, "max_lv", 0),
                    JsonSupport.text(accessory, "location"),
                    statBonuses(accessory.get("effects")), random, orbSkills,
                    fixedPassives, conditionalStatBonuses));
        }
        return result;
    }

    public List<CompiledBooster> boosters(JsonNode raw) {
        List<CompiledBooster> result = new ArrayList<>();
        for (JsonNode booster : raw) {
            String label = JsonSupport.text(booster, "label");
            result.add(new CompiledBooster(
                    JsonSupport.integer(booster, "id", 0), label,
                    localization.text(JsonSupport.text(booster, "name"), label),
                    JsonSupport.integer(booster, "max_slot", 0),
                    statBonuses(booster.get("effects"))));
        }
        return result;
    }

    public List<CompiledChip> chips(JsonNode raw) {
        List<CompiledChip> result = new ArrayList<>();
        for (JsonNode chip : raw) {
            String label = JsonSupport.text(chip, "label");
            result.add(new CompiledChip(
                    JsonSupport.integer(chip, "id", 0), label,
                    localization.text(JsonSupport.text(chip, "name"), label),
                    JsonSupport.integer(chip, "rarity", 0),
                    statBonuses(chip.get("effects"))));
        }
        return result;
    }

    public List<CompiledStyle> styles(JsonNode raw, List<CompiledLatentAbility> latentAbilities,
            List<CompiledPassive> passives) {
        // 采集全部风格 ID，用于区分风格专属被动与跨风格共享被动。
        Set<Integer> styleIds = new LinkedHashSet<>();
        for (JsonNode style : raw) {
            styleIds.add(JsonSupport.integer(style, "id", 0));
        }
        // 风格专属被动：styleId -> (label -> 编译后唯一 ID)。
        Map<Integer, Map<String, Integer>> stylePassiveIds = new HashMap<>();
        // 共享被动：label -> 编译后唯一 ID（例如 Passive.Overdrive_DamageUp = 57000002）。
        Map<String, Integer> sharedPassiveIds = new HashMap<>();
        for (CompiledPassive passive : passives) {
            int ownerStyleId = passive.id() / 100;
            if (styleIds.contains(ownerStyleId)) {
                Map<String, Integer> byLabel = stylePassiveIds
                        .computeIfAbsent(ownerStyleId, key -> new HashMap<>());
                Integer previous = byLabel.putIfAbsent(passive.label(), passive.id());
                if (previous != null && previous != passive.id()) {
                    throw new IllegalStateException("风格被动 ID 冲突: styleId=" + ownerStyleId
                            + ", label=" + passive.label() + ", id=" + previous + "/" + passive.id());
                }
            } else {
                Integer previous = sharedPassiveIds.putIfAbsent(passive.label(), passive.id());
                if (previous != null && previous != passive.id()) {
                    throw new IllegalStateException("共享被动 ID 冲突: label=" + passive.label()
                            + ", id=" + previous + "/" + passive.id());
                }
            }
        }
        Map<String, List<Integer>> latentsByCharacter = new LinkedHashMap<>();
        for (CompiledLatentAbility latent : latentAbilities) {
            if (!latent.styleLabel().isBlank()) {
                latentsByCharacter.computeIfAbsent(latent.styleLabel(), key -> new ArrayList<>())
                        .add(latent.id());
            }
        }
        List<CompiledStyle> result = new ArrayList<>();
        for (JsonNode style : raw) {
            String label = JsonSupport.text(style, "label");
            String character = JsonSupport.text(style, "chara_label");
            int styleId = JsonSupport.integer(style, "id", 0);
            Map<String, Integer> ownPassiveIds = stylePassiveIds.getOrDefault(styleId, Map.of());
            Set<Integer> passiveIds = new LinkedHashSet<>();
            JsonNode rawPassives = style.path("passives");
            if (rawPassives.isArray() && allObjectNodes(rawPassives)) {
                for (JsonNode passive : rawPassives) {
                    passiveIds.add(resolvePassiveId(passive, ownPassiveIds, sharedPassiveIds));
                }
            } else {
                passiveIds.addAll(JsonSupport.integers(style, "passives"));
            }
            JsonNode lb = style.path("limit_break");
            for (JsonNode step : JsonSupport.array(lb, "bonus_per_level")) {
                for (JsonNode bonus : JsonSupport.array(step, "bonus")) {
                    if ("Passive".equals(JsonSupport.text(bonus, "category"))) {
                        passiveIds.add(resolvePassiveId(bonus, ownPassiveIds, sharedPassiveIds));
                    }
                }
            }
            passiveIds.remove(0);
            List<Integer> skillIds = new ArrayList<>();
            for (JsonNode skill : JsonSupport.array(style, "skills")) {
                skillIds.add(JsonSupport.integer(skill, "id", 0));
            }
            List<String> elements = JsonSupport.texts(style, "elements");
            if (elements.isEmpty()) {
                elements = JsonSupport.texts(style, "ele");
            }
            result.add(new CompiledStyle(
                    styleId, label, character,
                    localization.text(JsonSupport.text(style, "name"), label),
                    localization.text(JsonSupport.text(style, "desc"), label + ".desc"),
                    JsonSupport.text(style, "team"), JsonSupport.text(style, "role"),
                    JsonSupport.text(style, "tier"), JsonSupport.text(style, "type"),
                    elements, JsonSupport.bool(style, "generalize", false),
                    JsonSupport.text(style, "resonance"),
                    JsonSupport.text(style.path("roleabi"), "label"),
                    JsonSupport.intMap(style, "base_param"),
                    JsonSupport.integer(lb, "stat_up_per_level", 0), skillIds,
                    new ArrayList<>(passiveIds),
                    latentsByCharacter.getOrDefault(character, List.of()),
                    abilityTreeTotals(style.get("ability_tree"))));
        }
        return result;
    }

    /**
     * 将风格引用的被动节点对齐到编译产物的唯一 ID。
     *
     * <p>优先按本风格的 (styleId, label) 索引查找，其次回退到共享被动索引；
     * 均未命中时保留原始 ID，使未解析引用仍可被门禁发现。
     */
    private static int resolvePassiveId(JsonNode node, Map<String, Integer> ownPassiveIds,
            Map<String, Integer> sharedPassiveIds) {
        if (node != null && node.isObject()) {
            String label = JsonSupport.text(node, "label");
            if (!label.isBlank()) {
                Integer resolved = ownPassiveIds.get(label);
                if (resolved == null) {
                    resolved = sharedPassiveIds.get(label);
                }
                if (resolved != null) {
                    return resolved;
                }
            }
        }
        return JsonSupport.integer(node, "id", 0);
    }

    /** 判断数组元素是否全部为对象节点。 */
    private static boolean allObjectNodes(JsonNode array) {
        if (array == null || !array.isArray()) {
            return false;
        }
        for (JsonNode item : array) {
            if (!item.isObject()) {
                return false;
            }
        }
        return true;
    }

    public List<CompiledCharacter> characters(JsonNode raw, Path rawDir,
            List<CompiledSkill> allSkills, List<CompiledPassive> allPassives) {
        Map<Integer, CompiledSkill> skillById = new HashMap<>();
        allSkills.forEach(skill -> skillById.put(skill.id(), skill));
        Map<Integer, CompiledPassive> passiveById = new HashMap<>();
        allPassives.forEach(passive -> passiveById.put(passive.id(), passive));
        List<CompiledCharacter> result = new ArrayList<>();
        for (JsonNode character : raw) {
            String label = JsonSupport.text(character, "label");
            List<CompiledSkill> masterSkills = new ArrayList<>();
            Path masterFile = rawDir.resolve("masterSkills").resolve(label + ".json");
            if (Files.isRegularFile(masterFile)) {
                try {
                    JsonNode root = JsonSupport.read(masterFile);
                    JsonNode entries = root.isArray() ? root : root.get("root");
                    if (entries != null && entries.isArray()) {
                        for (JsonNode entry : entries) {
                            JsonNode skill = entry.has("skill") ? entry.get("skill") : entry;
                            masterSkills.add(skills.normalize(skill, localization));
                        }
                    } else if (root.isObject() && root.path("skill").isObject()) {
                        masterSkills.add(skills.normalize(root.path("skill"), localization));
                    }
                } catch (IOException ignored) {
                    // 跳过损坏的单个角色附加技能文件，不阻塞其余主数据。
                }
            }
            List<CompiledPassive> masterPassives = new ArrayList<>();
            JsonNode masterly = character.path("masterly");
            if (masterly.isObject() && masterly.path("skill").isObject()) {
                masterPassives.add(passive(masterly.path("skill")));
            }
            JsonNode levelRange = character.path("base_param").path("level");
            int minLevel = levelRange.isArray() && levelRange.size() > 0
                    ? levelRange.get(0).asInt() : 1;
            int maxLevel = levelRange.isArray() && levelRange.size() > 1
                    ? levelRange.get(1).asInt() : 100;
            result.add(new CompiledCharacter(
                    JsonSupport.integer(character, "id", 0), label,
                    localization.text(JsonSupport.text(character, "name"), label),
                    JsonSupport.text(character, "team"), minLevel, maxLevel,
                    JsonSupport.intListMap(character, "base_param"),
                    JsonSupport.integer(character, "reincarnation", 0),
                    masterSkills, masterPassives));
        }
        return result;
    }

    public static Map<String, Double> statBonuses(JsonNode effects) {
        Map<String, Double> result = new LinkedHashMap<>();
        if (effects == null || !effects.isArray()) {
            return result;
        }
        for (JsonNode effect : effects) {
            if ("Ability".equals(JsonSupport.text(effect, "category"))
                    && effect.has("skill") && effect.get("skill").isNull()) {
                String type = JsonSupport.text(effect, "type");
                JsonNode value = effect.get("value");
                double amount = value != null && value.isArray() && !value.isEmpty()
                        ? value.get(0).asDouble() : 0;
                result.merge(type, amount, Double::sum);
            }
        }
        return result;
    }

    private static Map<String, Integer> abilityTreeTotals(JsonNode tree) {
        Map<String, Integer> result = new LinkedHashMap<>();
        if (tree == null || !tree.isArray()) {
            return result;
        }
        for (JsonNode node : tree) {
            for (JsonNode ability : JsonSupport.array(node, "ability_list")) {
                if ("Ability".equals(JsonSupport.text(ability, "category"))) {
                    String type = JsonSupport.text(ability, "type");
                    JsonNode value = ability.get("value");
                    int amount = value != null && value.isArray() && !value.isEmpty()
                            ? value.get(0).asInt() : 0;
                    result.merge(type, amount, Integer::sum);
                }
            }
        }
        return result;
    }
}
