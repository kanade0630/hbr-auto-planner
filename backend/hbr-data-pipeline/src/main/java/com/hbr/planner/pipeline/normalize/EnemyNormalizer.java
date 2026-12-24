package com.hbr.planner.pipeline.normalize;

import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.ElementShieldIr;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.EnemyBaseParamIr;
import com.hbr.planner.model.ir.EnemyPatternEntryIr;
import com.hbr.planner.model.ir.EnemyResistancesIr;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** 将敌人原始记录归一化为多血条、属性盾和完整行动轴 IR。 */
public final class EnemyNormalizer {

    private final SkillNormalizer skills;
    private final LocalizationOverlay localization;

    public EnemyNormalizer(SkillNormalizer skills, LocalizationOverlay localization) {
        this.skills = skills;
        this.localization = localization;
    }

    public CompiledEnemy normalize(JsonNode raw) {
        String label = JsonSupport.text(raw, "label");
        JsonNode base = raw.path("base_param");
        EnemyBaseParamIr baseParam = new EnemyBaseParamIr(
                JsonSupport.longValue(base, "dp", 0), JsonSupport.longValue(base, "hp", 0),
                JsonSupport.integer(base, "param_border", 0), JsonSupport.decimal(base, "atk_rate", 0),
                JsonSupport.integer(base, "d_rate", 0), JsonSupport.integer(base, "max_d_rate", 0),
                JsonSupport.integer(base, "ini_d_rate", 0), JsonSupport.integer(base, "break_down_turn", 0),
                JsonSupport.integer(base, "od_rate", 0), JsonSupport.integer(base, "param_def", 0),
                JsonSupport.integer(base, "param_diff_rate", 0));
        List<EnemyBarIr> dpBars = new ArrayList<>();
        List<EnemyBarIr> hpBars = new ArrayList<>();
        readBars(raw.path("bars"), dpBars, hpBars);
        readExtraBars(raw.path("extra_gauge"), label, dpBars, hpBars);
        if (dpBars.isEmpty() && baseParam.dp() > 0) {
            dpBars.add(new EnemyBarIr("dp", baseParam.dp(), label, false));
        }
        if (hpBars.isEmpty() && baseParam.hp() > 0) {
            hpBars.add(new EnemyBarIr("hp", baseParam.hp(), label, false));
        }
        List<CompiledSkill> compiledSkills = new ArrayList<>();
        for (JsonNode skill : JsonSupport.array(raw, "skills")) {
            compiledSkills.add(skills.normalize(skill, localization));
        }
        return new CompiledEnemy(
                JsonSupport.integer(raw, "id", 0), label,
                localization.text(JsonSupport.text(raw, "name"), label),
                baseParam, resistances(raw.path("resistances")),
                dpBars, hpBars, extraSp(raw), elementShield(raw),
                compiledSkills, patterns(raw));
    }

    private static void readBars(JsonNode bars, List<EnemyBarIr> dpBars, List<EnemyBarIr> hpBars) {
        for (String group : List.of("main", "break")) {
            for (JsonNode bar : JsonSupport.array(bars, group)) {
                EnemyBarIr value = new EnemyBarIr(
                        JsonSupport.text(bar, "kind"), JsonSupport.longValue(bar, "v", 0),
                        JsonSupport.text(bar, "g"), JsonSupport.bool(bar, "inh", false));
                if ("hp".equals(value.kind())) {
                    hpBars.add(value);
                } else if ("dp".equals(value.kind())) {
                    dpBars.add(value);
                }
            }
        }
    }

    private static void readExtraBars(JsonNode extra, String label, List<EnemyBarIr> dpBars,
            List<EnemyBarIr> hpBars) {
        if (extra == null || extra.isNull()) {
            return;
        }
        if (dpBars.isEmpty() && extra.path("dp").isArray() && extra.path("dp").size() > 0) {
            addExtra(extra.path("dp"), "dp", label + "_dp", dpBars);
        }
        if (hpBars.isEmpty() && extra.path("hp").isArray() && extra.path("hp").size() > 0) {
            addExtra(extra.path("hp"), "hp", label + "_hp", hpBars);
        }
    }

    private static void addExtra(JsonNode values, String kind, String prefix, List<EnemyBarIr> target) {
        if (values != null && values.isArray()) {
            for (int index = 0; index < values.size(); index++) {
                target.add(new EnemyBarIr(kind, values.get(index).asLong(), prefix + index, false));
            }
        }
    }

    private static int extraSp(JsonNode raw) {
        JsonNode extra = raw.path("extra_gauge").path("esp");
        if (extra.isNumber() && extra.asInt() != 0) {
            return extra.asInt();
        }
        return JsonSupport.integer(raw.path("bars"), "esp", 0);
    }

    private static ElementShieldIr elementShield(JsonNode raw) {
        JsonNode shield = raw.path("extra_gauge").path("eshield");
        if (shield.isMissingNode() || shield.isNull()) {
            return null;
        }
        double rate = JsonSupport.decimal(shield, "def_up_rate", 0);
        long limit = JsonSupport.longValue(shield, "dmg_limit", 0);
        List<String> elements = JsonSupport.texts(shield, "ele_list");
        if (rate <= 0 && limit <= 0 && elements.isEmpty()) {
            return null;
        }
        return new ElementShieldIr(rate / 10000.0, limit, elements);
    }

    private static EnemyResistancesIr resistances(JsonNode raw) {
        JsonNode element = raw.path("element");
        Map<String, Integer> rawElements = new LinkedHashMap<>();
        List<String> absorb = JsonSupport.texts(element, "absorb_element_list");
        if (element.isObject()) {
            for (var property : element.properties()) {
                if (property.getValue().isNumber()) {
                    rawElements.put(property.getKey(), property.getValue().asInt());
                }
            }
        }
        return EnemyResistancesIr.fromRaw(rawElements, JsonSupport.intMap(raw, "debuff"),
                JsonSupport.bool(element, "ignore_penetration", false), absorb);
    }

    private static List<EnemyPatternEntryIr> patterns(JsonNode raw) {
        List<EnemyPatternEntryIr> result = new ArrayList<>();
        readPatternGroups(raw.path("pattern"), result);
        readPatternGroups(raw.path("extra_gauge").path("pattern"), result);
        Map<String, EnemyPatternEntryIr> unique = new LinkedHashMap<>();
        for (EnemyPatternEntryIr entry : result) {
            unique.putIfAbsent(entry.phaseGroup() + ":" + entry.id(), entry);
        }
        return new ArrayList<>(unique.values());
    }

    private static void readPatternGroups(JsonNode node, List<EnemyPatternEntryIr> target) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return;
        }
        if (node.isArray()) {
            for (JsonNode item : node) {
                readPatternGroups(item, target);
            }
            return;
        }
        for (String group : List.of("dp", "hp")) {
            JsonNode phase = node.path(group);
            if (phase.isObject()) {
                String label = JsonSupport.text(phase, "l");
                for (JsonNode entry : JsonSupport.array(phase, "p")) {
                    target.add(patternEntry(entry, label));
                }
            } else if (phase.isArray()) {
                for (JsonNode groupNode : phase) {
                    if (groupNode.path("p").isArray()) {
                        String label = JsonSupport.text(groupNode, "l");
                        for (JsonNode entry : JsonSupport.array(groupNode, "p")) {
                            target.add(patternEntry(entry, label));
                        }
                    } else if (groupNode.has("skill_list")) {
                        target.add(patternEntry(groupNode, JsonSupport.text(groupNode, "l")));
                    }
                }
            }
        }
        if (node.has("p")) {
            String label = JsonSupport.text(node, "l");
            for (JsonNode entry : JsonSupport.array(node, "p")) {
                target.add(patternEntry(entry, label));
            }
        }
    }

    private static EnemyPatternEntryIr patternEntry(JsonNode entry, String group) {
        return new EnemyPatternEntryIr(
                JsonSupport.integer(entry, "id", 0), group,
                JsonSupport.integer(entry, "order", 0), JsonSupport.bool(entry, "is_preemptive", false),
                JsonSupport.bool(entry, "once", false), JsonSupport.integer(entry, "weight", 0),
                JsonSupport.text(entry, "condition"), JsonSupport.integers(entry, "skill_list"));
    }
}
