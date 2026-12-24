package com.hbr.planner.pipeline.audit;

import com.hbr.planner.dsl.ConditionParseException;
import com.hbr.planner.dsl.ConditionParser;
import com.hbr.planner.dsl.DslAstInspector;
import com.hbr.planner.dsl.DslValidationReport;
import com.hbr.planner.model.ir.AuditReportIr;
import com.hbr.planner.model.ir.ConsumeType;
import com.hbr.planner.model.ir.EffectExitCond;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.TargetType;
import com.hbr.planner.pipeline.mapping.SkillTypeMapper;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** 扫描原始主数据的技能类型、战斗 DSL 与枚举，生成零缺口审计报告。 */
public final class CorpusAuditScanner {

    private final SkillTypeMapper mapper;
    private final DslAstInspector inspector = new DslAstInspector();
    private final Set<String> unmapped = new LinkedHashSet<>();
    private final Set<String> unknownDsl = new LinkedHashSet<>();
    private final Set<String> dslErrors = new LinkedHashSet<>();
    private final Set<String> unknownTimings = new LinkedHashSet<>();
    private final Set<String> unknownExits = new LinkedHashSet<>();
    private final Set<String> unknownTargets = new LinkedHashSet<>();
    private final Set<String> unknownConsumes = new LinkedHashSet<>();
    private final Map<String, Set<String>> samples = new LinkedHashMap<>();
    private int dslCount;
    private int cataloged;

    public CorpusAuditScanner(SkillTypeMapper mapper) {
        this.mapper = mapper;
    }

    public AuditReportIr scan(Path rawDir) throws IOException {
        JsonNode catalog = JsonSupport.read(rawDir.resolve("skill_types.json"));
        for (JsonNode type : catalog) {
            String name = JsonSupport.text(type, "name");
            cataloged++;
            auditSkillType(name, "skill_types.json");
        }
        auditSkills(JsonSupport.read(rawDir.resolve("skills.json")), "skills.json");
        auditPassives(JsonSupport.read(rawDir.resolve("passives.json")), "passives.json");
        auditLatent(JsonSupport.read(rawDir.resolve("latent_abilities.json")));
        auditSupport(JsonSupport.read(rawDir.resolve("support_skills.json")));
        auditAccessories(JsonSupport.read(rawDir.resolve("accessories.json")));
        auditCharacters(JsonSupport.read(rawDir.resolve("characters.json")), rawDir);
        auditScoreAttack(JsonSupport.read(rawDir.resolve("score_attack.json")));
        auditEnemies(rawDir.resolve("enemies"));
        return new AuditReportIr(
                cataloged, mapper.mappedSkillTypes().size(), dslCount,
                new ArrayList<>(unmapped), new ArrayList<>(unknownDsl), new ArrayList<>(dslErrors),
                new ArrayList<>(unknownTimings), new ArrayList<>(unknownExits),
                new ArrayList<>(unknownTargets), new ArrayList<>(unknownConsumes),
                mapper.collectStatefulMechanics(samples.entrySet().stream()
                        .collect(java.util.stream.Collectors.toMap(
                                Map.Entry::getKey, entry -> new ArrayList<>(entry.getValue()),
                                (left, right) -> left, LinkedHashMap::new))));
    }

    private void auditSkills(JsonNode root, String source) {
        for (JsonNode skill : root) {
            String label = JsonSupport.text(skill, "label");
            auditCondition(skill.get("cond"), source + ":" + label + ".cond");
            auditCondition(skill.get("overwrite_cond"), source + ":" + label + ".overwrite_cond");
            auditCondition(skill.get("iuc_cond"), source + ":" + label + ".iuc_cond");
            auditTiming(skill.get("timing"), label);
            auditTarget(skill.get("target_type"), label);
            auditConsume(skill.get("consume_type"), label);
            auditParts(skill.get("parts"), source + ":" + label);
        }
    }

    private void auditParts(JsonNode parts, String source) {
        if (parts == null || !parts.isArray()) {
            return;
        }
        for (JsonNode part : parts) {
            auditSkillType(JsonSupport.text(part, "skill_type"), source);
            auditCondition(part.get("cond"), source + ".cond");
            auditCondition(part.get("hit_condition"), source + ".hit_condition");
            auditCondition(part.get("target_condition"), source + ".target_condition");
            auditTarget(part.get("target_type"), source);
            JsonNode effect = part.get("effect");
            if (effect != null && effect.isObject()) {
                auditExit(effect.get("exitCond"), source + ".exitCond");
                auditLimit(effect.get("limitType"), source + ".limitType");
            }
        }
    }

    private void auditPassives(JsonNode root, String source) {
        for (JsonNode passive : root) {
            String label = JsonSupport.text(passive, "label");
            auditCondition(passive.get("condition"), source + ":" + label + ".condition");
            auditTiming(passive.get("timing"), label);
            auditParts(passive.get("parts"), source + ":" + label);
        }
    }

    private void auditLatent(JsonNode root) {
        for (JsonNode latent : root) {
            String label = JsonSupport.text(latent, "label");
            auditCondition(latent.get("condition"), "latent:" + label + ".condition");
            auditTiming(latent.get("timing"), label);
            auditParts(latent.get("parts"), "latent:" + label);
            for (JsonNode effect : JsonSupport.array(latent, "effects")) {
                if (effect.path("skill").isObject()) {
                    auditPassives(JsonSupport.MAPPER.createArrayNode().add(effect.path("skill")),
                            "latent:" + label);
                }
            }
        }
    }

    private void auditSupport(JsonNode root) {
        for (JsonNode group : root) {
            for (JsonNode entry : JsonSupport.array(group, "list")) {
                JsonNode passive = entry.path("passive");
                auditPassives(JsonSupport.MAPPER.createArrayNode().add(passive),
                        "support:" + JsonSupport.text(entry, "label"));
            }
        }
    }

    private void auditAccessories(JsonNode root) {
        for (JsonNode accessory : root) {
            String label = JsonSupport.text(accessory, "label");
            auditSkills(JsonSupport.MAPPER.createArrayNode().addAll(JsonSupport.array(accessory, "skill")),
                    "accessory:" + label);
            for (JsonNode group : JsonSupport.array(accessory, "rng_eff")) {
                if (!group.isArray()) {
                    continue;
                }
                for (JsonNode effect : group) {
                    if (effect.path("skill").isObject()) {
                        auditPassives(JsonSupport.MAPPER.createArrayNode().add(effect.path("skill")),
                                "accessory:" + label);
                    }
                }
            }
        }
    }

    private void auditCharacters(JsonNode root, Path rawDir) throws IOException {
        for (JsonNode character : root) {
            String label = JsonSupport.text(character, "label");
            JsonNode master = character.path("masterly");
            if (master.path("skill").isObject()) {
                auditSkills(JsonSupport.MAPPER.createArrayNode().add(master.path("skill")),
                        "character:" + label);
                auditPassives(JsonSupport.MAPPER.createArrayNode().add(master.path("skill")),
                        "character:" + label);
            }
            Path file = rawDir.resolve("masterSkills").resolve(label + ".json");
            if (Files.isRegularFile(file)) {
                JsonNode entries = JsonSupport.read(file);
                JsonNode array = entries.isArray() ? entries : entries.get("root");
                if (array != null && array.isArray()) {
                    for (JsonNode entry : array) {
                        JsonNode skill = entry.has("skill") ? entry.get("skill") : entry;
                        auditSkills(JsonSupport.MAPPER.createArrayNode().add(skill),
                                "masterSkill:" + label);
                    }
                } else if (entries.isObject() && entries.path("skill").isObject()) {
                    auditSkills(JsonSupport.MAPPER.createArrayNode().add(entries.path("skill")),
                            "masterSkill:" + label);
                }
            }
        }
    }

    private void auditScoreAttack(JsonNode root) {
        for (JsonNode score : root) {
            String label = JsonSupport.text(score, "label");
            auditRules(score.get("rules"), "score:" + label);
            auditRules(score.path("ex").get("rules"), "scoreEx:" + label);
        }
    }

    private void auditRules(JsonNode rules, String source) {
        if (rules == null || !rules.isArray()) {
            return;
        }
        for (JsonNode rule : rules) {
            String label = source + ":" + JsonSupport.text(rule, "label");
            auditCondition(rule.get("condition"), label + ".condition");
            auditParts(rule.get("parts"), label);
            JsonNode timings = rule.get("timing");
            if (timings != null && timings.isArray()) {
                timings.forEach(value -> auditTiming(value, label));
            } else {
                auditTiming(timings, label);
            }
        }
    }

    private void auditEnemies(Path directory) throws IOException {
        if (!Files.isDirectory(directory)) {
            return;
        }
        try (var paths = Files.list(directory)) {
            for (Path path : paths.filter(item -> item.toString().endsWith(".json")).toList()) {
                JsonNode enemy = JsonSupport.read(path);
                String label = JsonSupport.text(enemy, "label");
                auditSkills(JsonSupport.MAPPER.createArrayNode().addAll(JsonSupport.array(enemy, "skills")),
                        "enemy:" + label);
                auditPatterns(enemy.path("pattern"), label);
                auditPatterns(enemy.path("extra_gauge").path("pattern"), label);
            }
        }
    }

    private void auditPatterns(JsonNode node, String source) {
        if (node == null || node.isMissingNode() || node.isNull()) {
            return;
        }
        if (node.isArray()) {
            node.forEach(item -> auditPatterns(item, source));
            return;
        }
        if (node.has("condition")) {
            auditCondition(node.get("condition"), source + ".pattern");
        }
        node.properties().forEach(entry -> {
            if (entry.getValue().isObject() || entry.getValue().isArray()) {
                auditPatterns(entry.getValue(), source);
            }
        });
    }

    private void auditSkillType(String type, String source) {
        if (type == null || type.isBlank()) {
            return;
        }
        if (mapper.map(type).isEmpty()) {
            unmapped.add(type);
            return;
        }
        if (!"skill_types.json".equals(source)) {
            Set<String> entries = samples.computeIfAbsent(type, key -> new LinkedHashSet<>());
            if (entries.size() < 5) {
                entries.add(source);
            }
        }
    }

    private void auditCondition(JsonNode node, String source) {
        if (node == null || node.isNull()) {
            return;
        }
        String expression = node.asString();
        if (expression.isBlank() || "None".equals(expression.trim())) {
            return;
        }
        dslCount++;
        try {
            DslValidationReport report = inspector.inspect(ConditionParser.parse(expression));
            unknownDsl.addAll(report.unknownFunctions());
            for (var issue : report.issues()) {
                if (issue.type() != com.hbr.planner.dsl.DslValidationIssueType.UNKNOWN_FUNCTION) {
                    dslErrors.add(source + ": " + issue.message());
                }
            }
        } catch (ConditionParseException error) {
            dslErrors.add(source + ": " + error.getMessage());
        }
    }

    private void auditTiming(JsonNode node, String source) {
        if (node == null || node.isNull()) {
            return;
        }
        String raw = node.asString();
        if (!raw.isBlank() && EffectTiming.fromRaw(raw).isEmpty()) {
            unknownTimings.add(raw);
        }
    }

    private void auditExit(JsonNode node, String source) {
        if (node == null || node.isNull()) {
            return;
        }
        String raw = node.asString();
        if (!raw.isBlank() && EffectExitCond.fromRaw(raw).isEmpty()) {
            unknownExits.add(raw);
        }
    }

    private void auditTarget(JsonNode node, String source) {
        if (node == null || node.isNull()) {
            return;
        }
        String raw = node.asString();
        if (!raw.isBlank() && TargetType.fromRaw(raw).isEmpty()) {
            unknownTargets.add(raw);
        }
    }

    private void auditConsume(JsonNode node, String source) {
        if (node == null || node.isNull()) {
            return;
        }
        String raw = node.asString();
        if (!raw.isBlank() && ConsumeType.fromRaw(raw).isEmpty()) {
            unknownConsumes.add(raw);
        }
    }

    private void auditLimit(JsonNode node, String source) {
        if (node == null || node.isNull()) {
            return;
        }
        String raw = node.asString();
        if (!raw.isBlank() && EffectLimitType.fromRaw(raw).isEmpty()) {
            dslErrors.add(source + ": 未知 limitType=" + raw);
        }
    }
}
