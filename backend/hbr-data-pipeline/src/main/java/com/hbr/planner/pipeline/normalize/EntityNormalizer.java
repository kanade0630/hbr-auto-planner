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
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.RoleAbilityIr;
import com.hbr.planner.model.ir.SpecialStatusIr;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
        List<CompiledPassive> result = new ArrayList<>();
        for (JsonNode passive : raw) {
            result.add(passive(passive));
        }
        return result;
    }

    public CompiledPassive passive(JsonNode raw) {
        JsonNode metadata = raw.path("passive");
        JsonNode source = metadata.isObject() && !metadata.isEmpty() ? metadata : raw;
        String label = JsonSupport.text(raw, "label");
        return new CompiledPassive(
                JsonSupport.integer(raw, "id", 0), label,
                localization.text(JsonSupport.text(raw, "name"), label),
                localization.text(JsonSupport.text(raw, "desc"), label + ".desc"),
                EffectTiming.fromRaw(JsonSupport.text(source, "timing")).orElse(EffectTiming.NONE),
                JsonSupport.text(source, "condition"), JsonSupport.integer(source, "activ_rate", 0),
                JsonSupport.integer(source, "limit", 0), JsonSupport.integer(raw, "lb", 0),
                JsonSupport.text(raw, "card_form"),
                skills.compileParts(raw.get("parts"), label));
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
            List<CompiledPassive> random = new ArrayList<>();
            for (JsonNode group : JsonSupport.array(accessory, "rng_eff")) {
                if (group.isArray()) {
                    for (JsonNode effect : group) {
                        if ("PassiveSkill".equals(JsonSupport.text(effect, "type"))
                                && effect.path("skill").isObject()) {
                            random.add(passive(effect.path("skill")));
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
                    statBonuses(accessory.get("effects")), random, orbSkills));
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

    public List<CompiledStyle> styles(JsonNode raw, List<CompiledLatentAbility> latentAbilities) {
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
            Set<Integer> passiveIds = new LinkedHashSet<>();
            JsonNode passives = style.path("passives");
            if (passives.isArray()) {
                for (JsonNode passive : passives) {
                    passiveIds.add(JsonSupport.integer(passive, "id", 0));
                }
            } else {
                passiveIds.addAll(JsonSupport.integers(style, "passives"));
            }
            JsonNode lb = style.path("limit_break");
            for (JsonNode step : JsonSupport.array(lb, "bonus_per_level")) {
                for (JsonNode bonus : JsonSupport.array(step, "bonus")) {
                    if ("Passive".equals(JsonSupport.text(bonus, "category"))) {
                        passiveIds.add(JsonSupport.integer(bonus, "id", 0));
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
                    JsonSupport.integer(style, "id", 0), label, character,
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
