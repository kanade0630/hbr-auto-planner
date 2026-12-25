package com.hbr.planner.pipeline.compile;

import com.hbr.planner.model.CatalogIndexItem;
import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.model.ir.AuditReportIr;
import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.model.ir.CompiledCharacter;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledLatentAbility;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledScoreAttack;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.MasterVersionInfo;
import com.hbr.planner.pipeline.audit.CorpusAuditScanner;
import com.hbr.planner.pipeline.fetch.MasterDataFetcher;
import com.hbr.planner.pipeline.mapping.SkillTypeMapper;
import com.hbr.planner.pipeline.normalize.BattleConfigNormalizer;
import com.hbr.planner.pipeline.normalize.EntityNormalizer;
import com.hbr.planner.pipeline.normalize.EnemyNormalizer;
import com.hbr.planner.pipeline.normalize.LocalizationOverlay;
import com.hbr.planner.pipeline.normalize.ScoreAttackNormalizer;
import com.hbr.planner.pipeline.normalize.SkillNormalizer;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** 串联原始主数据加载、归一化、全量审计、产物写入的编译入口。 */
public final class MasterDataCompiler {

    public CompilationResult compile(Path rawDir, Path outDir, Path overridesDir, boolean failOnGate)
            throws IOException {
        JsonNode latest = JsonSupport.read(rawDir.resolve("latest.json"));
        JsonNode battleRaw = JsonSupport.read(rawDir.resolve("battle_config.json"));
        BattleConfigIr battleConfig = new BattleConfigNormalizer().normalize(battleRaw);
        MasterVersionInfo version = new MasterVersionInfo(
                JsonSupport.text(latest, "version"), JsonSupport.text(latest, "date"),
                JsonSupport.text(latest, "sha256"), JsonSupport.text(battleRaw, "asset_layout"));
        SkillTypeMapper mapper = new SkillTypeMapper();
        LocalizationOverlay localization = new LocalizationOverlay(rawDir);
        SkillNormalizer skillNormalizer = new SkillNormalizer(
                mapper, SkillNormalizer.loadOverrides(overridesDir));
        EntityNormalizer entities = new EntityNormalizer(skillNormalizer, localization);
        List<CompiledSkill> skills = entities.skills(JsonSupport.read(rawDir.resolve("skills.json")));
        JsonNode stylesRaw = JsonSupport.read(rawDir.resolve("styles.json"));
        List<CompiledPassive> passives = supplementEmbeddedPassives(entities,
                entities.passives(JsonSupport.read(rawDir.resolve("passives.json"))), stylesRaw);
        List<CompiledLatentAbility> latents = entities.latentAbilities(
                JsonSupport.read(rawDir.resolve("latent_abilities.json")));
        List<CompiledCharacter> characters = entities.characters(
                JsonSupport.read(rawDir.resolve("characters.json")), rawDir, skills, passives);
        List<CompiledStyle> styles = entities.styles(stylesRaw, latents, passives);
        List<CompiledEnemy> enemies = new ArrayList<>();
        Path enemyDir = rawDir.resolve("enemies");
        if (Files.isDirectory(enemyDir)) {
            EnemyNormalizer enemyNormalizer = new EnemyNormalizer(skillNormalizer, localization);
            try (var paths = Files.list(enemyDir)) {
                for (Path file : paths.filter(path -> path.toString().endsWith(".json")).sorted().toList()) {
                    enemies.add(enemyNormalizer.normalize(JsonSupport.read(file)));
                }
            }
        }
        ScoreAttackNormalizer scoreNormalizer =
                new ScoreAttackNormalizer(skillNormalizer, localization, battleConfig);
        List<CompiledScoreAttack> scores = new ArrayList<>();
        for (JsonNode score : JsonSupport.read(rawDir.resolve("score_attack.json"))) {
            scores.add(scoreNormalizer.normalize(score));
        }
        AuditReportIr audit = new CorpusAuditScanner(mapper).scan(rawDir);
        CompiledMasterData data = new CompiledMasterData(
                version, battleConfig,
                entities.specialStatuses(JsonSupport.read(rawDir.resolve("special_statuses.json")),
                        JsonSupport.read(rawDir.resolve("special_status_types.json"))),
                entities.roleAbilities(JsonSupport.read(rawDir.resolve("role_abilities.json"))),
                characters, styles, skills, passives, latents,
                entities.supportSkills(JsonSupport.read(rawDir.resolve("support_skills.json"))),
                entities.accessories(JsonSupport.read(rawDir.resolve("accessories.json"))),
                entities.boosters(JsonSupport.read(rawDir.resolve("boosters.json"))),
                entities.chips(JsonSupport.read(rawDir.resolve("chips.json"))),
                enemies, scores, audit);
        CatalogIndexResponse catalog = catalog(data);
        Map<String, Integer> counts = new LinkedHashMap<>();
        counts.put("specialStatuses", data.specialStatuses().size());
        counts.put("roleAbilities", data.roleAbilities().size());
        counts.put("characters", data.characters().size());
        counts.put("styles", data.styles().size());
        counts.put("skills", data.skills().size());
        counts.put("passives", data.passives().size());
        counts.put("latentAbilities", data.latentAbilities().size());
        counts.put("supportSkills", data.supportSkills().size());
        counts.put("accessories", data.accessories().size());
        counts.put("boosters", data.boosters().size());
        counts.put("chips", data.chips().size());
        counts.put("enemies", data.enemies().size());
        counts.put("scoreAttacks", data.scoreAttacks().size());
        CompiledManifest manifest = new CompiledManifest(version, counts, audit.gatePassed());
        if (outDir != null) {
            new CompiledDataWriter().write(outDir, data, catalog, manifest);
        }
        if (failOnGate && !audit.gatePassed()) {
            throw new IllegalStateException("语料门禁未通过: " + audit);
        }
        return new CompilationResult(data, catalog, manifest);
    }

    /**
     * 补录仅内嵌于 {@code styles.json}、未出现在 {@code passives.json} 的被动。
     *
     * <p>按 {@code label} 做差集补录，保留内嵌节点自身的原始 ID（例如
     * {@code Passive.Overdrive_DamageUp} 的 {@code 57000002}），并校验 ID 不与既有被动冲突。
     */
    private static List<CompiledPassive> supplementEmbeddedPassives(EntityNormalizer entities,
            List<CompiledPassive> basePassives, JsonNode stylesRaw) {
        List<CompiledPassive> result = new ArrayList<>(basePassives);
        Set<String> existingLabels = new HashSet<>();
        Set<Integer> existingIds = new HashSet<>();
        for (CompiledPassive passive : basePassives) {
            existingLabels.add(passive.label());
            existingIds.add(passive.id());
        }
        for (JsonNode style : stylesRaw) {
            JsonNode rawPassives = style.path("passives");
            if (rawPassives.isArray()) {
                for (JsonNode embedded : rawPassives) {
                    appendEmbeddedPassive(entities, embedded, result, existingLabels, existingIds);
                }
            }
            for (JsonNode step : JsonSupport.array(style.path("limit_break"), "bonus_per_level")) {
                for (JsonNode bonus : JsonSupport.array(step, "bonus")) {
                    if ("Passive".equals(JsonSupport.text(bonus, "category"))) {
                        appendEmbeddedPassive(entities, bonus, result, existingLabels, existingIds);
                    }
                }
            }
        }
        return result;
    }

    /** 编译单个内嵌被动并追加到结果列表，label 已存在时跳过。 */
    private static void appendEmbeddedPassive(EntityNormalizer entities, JsonNode embedded,
            List<CompiledPassive> result, Set<String> existingLabels, Set<Integer> existingIds) {
        if (embedded == null || !embedded.isObject()) {
            return;
        }
        String label = JsonSupport.text(embedded, "label");
        if (label.isBlank() || existingLabels.contains(label)) {
            return;
        }
        CompiledPassive compiled = entities.passive(embedded);
        if (compiled.id() <= 0 || existingIds.contains(compiled.id())) {
            throw new IllegalStateException("内嵌被动 ID 非法或与既有被动冲突: label=" + label
                    + ", id=" + compiled.id());
        }
        result.add(compiled);
        existingLabels.add(label);
        existingIds.add(compiled.id());
    }

    public CatalogIndexResponse catalog(CompiledMasterData data) {
        List<CatalogIndexItem> styles = new ArrayList<>();
        for (CompiledStyle style : data.styles()) {
            styles.add(item(style.id(), style.label(), style.name(), "style"));
        }
        List<CatalogIndexItem> skills = new ArrayList<>();
        for (CompiledSkill skill : data.skills()) {
            skills.add(item(skill.id(), skill.label(), skill.name(), "skill"));
        }
        List<CatalogIndexItem> enemies = new ArrayList<>();
        for (CompiledEnemy enemy : data.enemies()) {
            enemies.add(item(enemy.id(), enemy.label(), enemy.name(), "enemy"));
        }
        return new CatalogIndexResponse(styles, skills, enemies);
    }

    private static CatalogIndexItem item(int id, String label, LocalizedText name, String category) {
        return new CatalogIndexItem(String.valueOf(id), label, name.ja(), name.displayZh(), category);
    }
}
