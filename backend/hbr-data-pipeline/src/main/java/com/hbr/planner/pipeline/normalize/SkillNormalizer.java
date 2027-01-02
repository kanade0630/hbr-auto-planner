package com.hbr.planner.pipeline.normalize;

import com.hbr.planner.model.ir.CompiledHit;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.CostModifierIr;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLifecycleIr;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.HitPhase;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.PartMultipliers;
import com.hbr.planner.model.ir.StatWeights;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.pipeline.mapping.SkillTypeMapper;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;

/** 将原始技能 JSON 归一化为精简 IR，并处理复合技时序与条件消费。 */
public final class SkillNormalizer {

    private final SkillTypeMapper mapper;
    private final Map<String, PartOrderOverride> overrides;

    public SkillNormalizer(SkillTypeMapper mapper) {
        this(mapper, Map.of());
    }

    public SkillNormalizer(SkillTypeMapper mapper, Map<String, PartOrderOverride> overrides) {
        this.mapper = mapper;
        this.overrides = overrides == null ? Map.of() : Map.copyOf(overrides);
    }

    public static Map<String, PartOrderOverride> loadOverrides(Path directory) throws IOException {
        if (directory == null) {
            return Map.of();
        }
        Path file = Files.isDirectory(directory) ? directory.resolve("skill-part-order.json") : directory;
        if (!Files.isRegularFile(file)) {
            return Map.of();
        }
        return JsonSupport.MAPPER.readValue(Files.readAllBytes(file),
                new TypeReference<Map<String, PartOrderOverride>>() { });
    }

    public CompiledSkill normalize(JsonNode skill, LocalizationOverlay localization) {
        String label = JsonSupport.text(skill, "label");
        List<CompiledSkillPart> parts = new ArrayList<>();
        List<JsonNode> rawParts = JsonSupport.array(skill, "parts");
        for (JsonNode part : rawParts) {
            parts.add(compilePart(part, localization));
        }
        markExtraEffects(parts);
        List<CompiledSkillPart> pre = new ArrayList<>();
        List<CompiledSkillPart> attack = new ArrayList<>();
        List<CompiledSkillPart> post = new ArrayList<>();
        arrange(label, parts, rawParts, pre, attack, post);
        String overwriteCond = JsonSupport.text(skill, "overwrite_cond");
        int overwrite = JsonSupport.integer(skill, "overwrite", 0);
        CostModifierIr modifier = overwriteCond.isBlank() && overwrite == 0
                ? null : new CostModifierIr(overwrite, overwriteCond);
        List<Integer> useCount = JsonSupport.integers(skill, "use_count");
        return new CompiledSkill(
                JsonSupport.integer(skill, "id", 0),
                label,
                localization == null ? new LocalizedText(JsonSupport.text(skill, "name"), "", "")
                        : localization.text(JsonSupport.text(skill, "name"), label),
                localization == null ? new LocalizedText(JsonSupport.text(skill, "desc"), "", "")
                        : localization.text(JsonSupport.text(skill, "desc"), label + ".desc"),
                JsonSupport.integer(skill, "hit_count", 0),
                TargetType.fromRaw(JsonSupport.text(skill, "target_type")).orElse(TargetType.NONE),
                consume(JsonSupport.text(skill, "consume_type")),
                JsonSupport.integer(skill, "sp_cost", 0),
                JsonSupport.integer(skill, "max_level", 0),
                JsonSupport.integer(skill, "interval_turn", 0),
                JsonSupport.bool(skill, "is_restricted", false),
                JsonSupport.bool(skill, "is_adv", false),
                useCount,
                modifier,
                JsonSupport.text(skill, "cond"),
                JsonSupport.text(skill, "iuc_cond"),
                JsonSupport.text(skill, "card_form"),
                hits(skill.get("hits")),
                pre,
                attack,
                post);
    }

    public List<CompiledSkillPart> compileParts(JsonNode parts, String parentLabel) {
        List<CompiledSkillPart> result = new ArrayList<>();
        if (parts != null && parts.isArray()) {
            for (JsonNode part : parts) {
                result.add(compilePart(part));
            }
        }
        return result;
    }

    public CompiledSkillPart compilePart(JsonNode part) {
        return compilePart(part, null);
    }

    public CompiledSkillPart compilePart(JsonNode part, LocalizationOverlay localization) {
        String skillType = JsonSupport.text(part, "skill_type");
        EffectPrimitive primitive = mapper.map(skillType)
                .orElseThrow(() -> new IllegalArgumentException("未知 skill_type: " + skillType));
        JsonNode multipliers = part.path("multipliers");
        JsonNode parameters = part.path("parameters");
        JsonNode effect = part.path("effect");
        List<String> statusLabels = new ArrayList<>(new LinkedHashSet<>(JsonSupport.texts(part, "sstl")));
        if (statusLabels.isEmpty() && part.get("sstl") != null && part.get("sstl").isString()) {
            statusLabels.add(part.get("sstl").asString());
        }
        List<CompiledSkill> branches = new ArrayList<>();
        if (primitive instanceof EffectPrimitive.SkillFormControl) {
            for (JsonNode entry : JsonSupport.array(part, "strval")) {
                if (entry.isObject() && entry.path("parts").isArray()) {
                    branches.add(normalize(entry, localization));
                }
            }
        }
        List<String> strvalTexts = extractStrvalTexts(part, !(primitive instanceof EffectPrimitive.SkillFormControl));
        List<Integer> strvalIntegers = extractStrvalIntegers(part, !(primitive instanceof EffectPrimitive.SkillFormControl));
        return new CompiledSkillPart(
                JsonSupport.text(part, "label"),
                primitive,
                TargetType.fromRaw(JsonSupport.text(part, "target_type")).orElse(TargetType.NONE),
                JsonSupport.text(part, "type"),
                JsonSupport.texts(part, "elements"),
                JsonSupport.doubles(part, "power"),
                JsonSupport.doubles(part, "value"),
                strvalIntegers,
                JsonSupport.integer(part, "dv", 0),
                JsonSupport.integer(part, "diff_for_max", 0),
                new PartMultipliers(JsonSupport.decimal(multipliers, "dp", 1),
                        JsonSupport.decimal(multipliers, "hp", 1),
                        JsonSupport.decimal(multipliers, "dr", 0)),
                new StatWeights(JsonSupport.integer(parameters, "str", 0),
                        JsonSupport.integer(parameters, "wis", 0),
                        JsonSupport.integer(parameters, "dex", 0),
                        JsonSupport.integer(parameters, "spr", 0),
                        JsonSupport.integer(parameters, "luk", 0),
                        JsonSupport.integer(parameters, "con", 0)),
                JsonSupport.doubles(part, "growth"),
                hits(part.get("hits")),
                JsonSupport.text(part, "cond"),
                JsonSupport.text(part, "hit_condition"),
                JsonSupport.text(part, "target_condition"),
                statusLabels,
                new EffectLifecycleIr(
                        JsonSupport.bool(effect, "ir", false),
                        JsonSupport.text(effect, "category"),
                        EffectLimitType.fromRaw(JsonSupport.text(effect, "limitType")).orElse(EffectLimitType.NONE),
                        EffectExitCond.fromRaw(JsonSupport.text(effect, "exitCond")).orElse(EffectExitCond.NONE),
                        JsonSupport.integers(effect, "exitVal")),
                branches,
                strvalTexts);
    }

    /** 提取原始部位 {@code strval} 中的整数参数（含内嵌技能对象的 {@code id}，用于指定技能追击匹配）。 */
    private static List<Integer> extractStrvalIntegers(JsonNode part, boolean includeObjectId) {
        List<Integer> result = new ArrayList<>(JsonSupport.integers(part, "strval"));
        if (!includeObjectId || part == null || part.isNull()) {
            return result;
        }
        JsonNode node = part.get("strval");
        if (node != null && node.isArray()) {
            for (JsonNode item : node) {
                if (item != null && item.isObject()) {
                    JsonNode idNode = item.get("id");
                    if (idNode != null && idNode.isNumber()) {
                        int id = idNode.asInt();
                        if (!result.contains(id)) {
                            result.add(id);
                        }
                    }
                }
            }
        } else if (node != null && node.isObject()) {
            JsonNode idNode = node.get("id");
            if (idNode != null && idNode.isNumber()) {
                int id = idNode.asInt();
                if (!result.contains(id)) {
                    result.add(id);
                }
            }
        }
        return result;
    }

    /** 提取原始部位 {@code strval} 与 {@code sv} 中的非空字符串项（去重保序），用于召唤子敌人标签及指定技能标签等文本参数。 */
    private static List<String> extractStrvalTexts(JsonNode part, boolean includeObjectLabel) {
        if (part == null || part.isNull()) {
            return List.of();
        }
        LinkedHashSet<String> texts = new LinkedHashSet<>();
        collectStringValues(part.get("strval"), texts, includeObjectLabel);
        collectStringValues(part.get("sv"), texts, includeObjectLabel);
        return texts.isEmpty() ? List.of() : List.copyOf(texts);
    }

    private static void collectStringValues(JsonNode node, LinkedHashSet<String> target, boolean includeObjectLabel) {
        if (node == null || node.isNull()) {
            return;
        }
        if (node.isString()) {
            String value = node.asString();
            if (!value.isBlank()) {
                target.add(value);
            }
            return;
        }
        if (includeObjectLabel && node.isObject()) {
            JsonNode labelNode = node.get("label");
            if (labelNode != null && labelNode.isString() && !labelNode.asString().isBlank()) {
                target.add(labelNode.asString());
            }
            return;
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item != null && item.isString()) {
                    String value = item.asString();
                    if (!value.isBlank()) {
                        target.add(value);
                    }
                } else if (includeObjectLabel && item != null && item.isObject()) {
                    JsonNode labelNode = item.get("label");
                    if (labelNode != null && labelNode.isString() && !labelNode.asString().isBlank()) {
                        target.add(labelNode.asString());
                    }
                }
            }
        }
    }

    public List<CompiledHit> hits(JsonNode hits) {
        List<CompiledHit> result = new ArrayList<>();
        if (hits != null && hits.isArray()) {
            for (JsonNode hit : hits) {
                result.add(new CompiledHit(
                        JsonSupport.integer(hit, "id", 0),
                        HitPhase.fromRaw(JsonSupport.text(hit, "type")).orElse(HitPhase.MAIN),
                        JsonSupport.decimal(hit, "power_ratio", 0)));
            }
        }
        return result;
    }

    private void arrange(String label, List<CompiledSkillPart> parts, List<JsonNode> rawParts,
            List<CompiledSkillPart> pre, List<CompiledSkillPart> attack, List<CompiledSkillPart> post) {
        PartOrderOverride override = overrides.get(label);
        if (override != null) {
            // 覆写分支：用布尔数组记录下标覆盖情况，确保不遗漏、不重复、不越界。
            boolean[] seen = new boolean[parts.size()];
            addIndexes(label, "preEffects", parts, override.preEffects(), pre, seen);
            addIndexes(label, "attackParts", parts, override.attackParts(), attack, seen);
            addIndexes(label, "postEffects", parts, override.postEffects(), post, seen);
            List<Integer> missing = new ArrayList<>();
            for (int index = 0; index < seen.length; index++) {
                if (!seen[index]) {
                    missing.add(index);
                }
            }
            if (!missing.isEmpty()) {
                throw new IllegalArgumentException(
                        "技能 " + label + " 的部位置换覆写遗漏下标: " + missing);
            }
            return;
        }
        int firstAttack = -1;
        for (int index = 0; index < parts.size(); index++) {
            if (isAttack(parts.get(index))) {
                firstAttack = index;
                break;
            }
        }
        List<IndexedPart> before = new ArrayList<>();
        List<IndexedPart> after = new ArrayList<>();
        for (int index = 0; index < parts.size(); index++) {
            CompiledSkillPart part = parts.get(index);
            if (isAttack(part)) {
                attack.add(part);
                continue;
            }
            int phase = phase(rawParts.get(index));
            if (phase == 0) {
                before.add(new IndexedPart(index, minHitId(rawParts.get(index)), part));
            } else if (phase == 2) {
                after.add(new IndexedPart(index, minHitId(rawParts.get(index)), part));
            } else if (firstAttack < 0 || index < firstAttack) {
                pre.add(part);
            } else {
                post.add(part);
            }
        }
        Comparator<IndexedPart> order = Comparator.comparingInt(IndexedPart::hitId)
                .thenComparingInt(IndexedPart::index);
        before.stream().sorted(order).map(IndexedPart::part).forEach(pre::add);
        after.stream().sorted(order).map(IndexedPart::part).forEach(post::add);
    }

    private static boolean isAttack(CompiledSkillPart part) {
        return part.primitive() instanceof EffectPrimitive.NormalAttack
                || part.primitive() instanceof EffectPrimitive.SkillAttack;
    }

    /**
     * 按指南第 03 节规则标记主效果与额外效果（额外效果不随技能等级提升）：
     * 含攻击部位的技能中，所有攻击部位为主效果，其余非攻击部位为额外效果；
     * 不含攻击部位的技能中，首个含正数 power 或非空 growth 的部位为主效果，其余含 power 的部位为额外效果。
     */
    private static void markExtraEffects(List<CompiledSkillPart> parts) {
        boolean hasAttack = false;
        for (int i = 0; i < parts.size(); i++) {
            if (isAttack(parts.get(i))) {
                hasAttack = true;
                break;
            }
        }
        if (hasAttack) {
            for (int i = 0; i < parts.size(); i++) {
                CompiledSkillPart part = parts.get(i);
                if (!isAttack(part) && !Boolean.TRUE.equals(part.extraEffect())) {
                    parts.set(i, withExtraEffect(part, true));
                }
            }
            return;
        }
        int mainIndex = -1;
        for (int i = 0; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (hasPositivePowerOrGrowth(part)) {
                mainIndex = i;
                break;
            }
        }
        if (mainIndex < 0) {
            return;
        }
        for (int i = mainIndex + 1; i < parts.size(); i++) {
            CompiledSkillPart part = parts.get(i);
            if (hasPositivePower(part) && !Boolean.TRUE.equals(part.extraEffect())) {
                parts.set(i, withExtraEffect(part, true));
            }
        }
    }

    private static boolean hasPositivePowerOrGrowth(CompiledSkillPart part) {
        return hasPositivePower(part) || (part.growth() != null && !part.growth().isEmpty());
    }

    private static boolean hasPositivePower(CompiledSkillPart part) {
        if (part.power() == null) {
            return false;
        }
        for (Double val : part.power()) {
            if (val != null && val > 0.0) {
                return true;
            }
        }
        return false;
    }

    private static CompiledSkillPart withExtraEffect(CompiledSkillPart part, boolean extraEffect) {
        return new CompiledSkillPart(
                part.label(),
                part.primitive(),
                part.targetType(),
                part.weaponType(),
                part.elements(),
                part.power(),
                part.value(),
                part.strval(),
                part.dv(),
                part.diffForMax(),
                part.multipliers(),
                part.statWeights(),
                part.growth(),
                part.hits(),
                part.cond(),
                part.hitCondition(),
                part.targetCondition(),
                part.specialStatusLabels(),
                part.lifecycle(),
                part.branches(),
                part.strvalTexts(),
                extraEffect);
    }

    private static int phase(JsonNode raw) {
        JsonNode hits = raw.get("hits");
        if (hits == null || !hits.isArray()) {
            return 1;
        }
        int result = 1;
        for (JsonNode hit : hits) {
            String type = JsonSupport.text(hit, "type");
            if ("Before".equals(type)) {
                return 0;
            }
            if ("After".equals(type)) {
                result = 2;
            }
        }
        return result;
    }

    private static int minHitId(JsonNode raw) {
        int min = Integer.MAX_VALUE;
        JsonNode hits = raw.get("hits");
        if (hits != null && hits.isArray()) {
            for (JsonNode hit : hits) {
                min = Math.min(min, JsonSupport.integer(hit, "id", Integer.MAX_VALUE));
            }
        }
        return min;
    }

    private static void addIndexes(String label, String section, List<CompiledSkillPart> parts,
            List<Integer> indexes, List<CompiledSkillPart> target, boolean[] seen) {
        // 覆写 JSON 省略或显式写 null 的分段列表，按空列表处理。
        if (indexes == null) {
            return;
        }
        for (Integer index : indexes) {
            if (index == null) {
                throw new IllegalArgumentException(
                        "技能 " + label + " 的覆写分段 " + section + " 含有 null 下标");
            }
            if (index < 0 || index >= parts.size()) {
                throw new IllegalArgumentException("技能 " + label + " 的覆写分段 " + section
                        + " 下标越界: " + index + "，parts.size()=" + parts.size());
            }
            if (seen[index]) {
                throw new IllegalArgumentException(
                        "技能 " + label + " 的覆写分段 " + section + " 下标重复: " + index);
            }
            seen[index] = true;
            target.add(parts.get(index));
        }
    }

    private static ConsumeType consume(String raw) {
        return switch (raw.toLowerCase()) {
            case "token" -> ConsumeType.TOKEN;
            case "ep" -> ConsumeType.EP;
            default -> ConsumeType.SP;
        };
    }

    private record IndexedPart(int index, int hitId, CompiledSkillPart part) {
    }
}
