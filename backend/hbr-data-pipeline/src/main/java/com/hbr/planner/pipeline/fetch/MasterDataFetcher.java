package com.hbr.planner.pipeline.fetch;

import com.hbr.planner.pipeline.util.JsonSupport;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import tools.jackson.databind.JsonNode;

/** 按清单拉取主数据，支持磁盘缓存与严格离线模式。 */
public final class MasterDataFetcher {

    public static final List<String> STATIC_FILES = List.of(
            "latest.json", "battle_config.json", "special_statuses.json",
            "special_status_types.json", "skill_types.json", "skill_templates.json",
            "role_abilities.json", "characters.json", "styles.json", "skills.json",
            "passives.json", "support_skills.json", "latent_abilities.json",
            "accessories.json", "boosters.json", "chips.json", "score_attack.json");
    public static final List<String> LOCALIZATION_FILES = List.of(
            "cn/styles.json", "cn/skills.json", "cn/passives.json", "cn/characters.json",
            "cn/accessories.json", "cn/score_attack.json", "zhTW.json", "translation.json");
    private static final Set<String> OPTIONAL = Set.of(
            "skill_templates.json", "zhTW.json", "translation.json");

    private final URI baseUri;
    private final Path cacheDir;
    private final boolean offline;
    private final boolean refresh;
    private final MasterHttpTransport transport;

    public MasterDataFetcher(URI baseUri, Path cacheDir, boolean offline, boolean refresh,
            MasterHttpTransport transport) {
        this.baseUri = baseUri;
        this.cacheDir = cacheDir;
        this.offline = offline;
        this.refresh = refresh;
        this.transport = transport;
    }

    public MasterDataFetcher(URI baseUri, Path cacheDir, boolean offline, boolean refresh) {
        this(baseUri, cacheDir, offline, refresh, new JdkHttpTransport(Duration.ofSeconds(20), 3));
    }

    public void fetchAll() throws IOException, InterruptedException {
        for (String file : STATIC_FILES) {
            fetch(file, OPTIONAL.contains(file));
        }
        for (String file : LOCALIZATION_FILES) {
            fetch(file, true);
        }
        Path characters = cacheDir.resolve("characters.json");
        for (JsonNode character : JsonSupport.array(JsonSupport.read(characters), "root")) {
            String label = JsonSupport.text(character, "label");
            if (!label.isBlank()) {
                fetch("masterSkills/" + label + ".json", true);
            }
        }
        Set<String> bosses = new LinkedHashSet<>();
        JsonNode scoreAttack = JsonSupport.read(cacheDir.resolve("score_attack.json"));
        for (JsonNode item : scoreAttack) {
            for (JsonNode battle : JsonSupport.array(item, "battles")) {
                addNonBlank(bosses, JsonSupport.texts(battle, "b"));
            }
            JsonNode exBattle = item.path("ex").path("battle");
            addNonBlank(bosses, JsonSupport.texts(exBattle, "b"));
        }
        Deque<String> queue = new ArrayDeque<>(bosses);
        Set<String> visited = new LinkedHashSet<>();
        while (!queue.isEmpty()) {
            String label = queue.poll();
            if (label == null || label.isBlank() || !visited.add(label)) {
                continue;
            }
            boolean isSummonChild = !bosses.contains(label);
            String relative = "enemies/" + label + ".json";
            fetch(relative, isSummonChild);
            Path enemyFile = cacheDir.resolve(relative);
            if (Files.isRegularFile(enemyFile) && Files.size(enemyFile) > 0) {
                try {
                    for (String childLabel : collectSummonEnemyLabels(JsonSupport.read(enemyFile))) {
                        if (!visited.contains(childLabel)) {
                            queue.add(childLabel);
                        }
                    }
                } catch (RuntimeException ignored) {
                    // 非 JSON 占位文件在拉取阶段跳过召唤子体扫描。
                }
            }
        }
    }

    public List<String> fetchedFiles() throws IOException {
        try (var paths = Files.walk(cacheDir)) {
            return paths.filter(Files::isRegularFile)
                    .map(path -> cacheDir.relativize(path).toString().replace('\\', '/'))
                    .sorted()
                    .toList();
        }
    }

    /** 扫描原始敌人 JSON 中所有 {@code Summon} 部位引用的子敌人标签（去重保序）。 */
    static List<String> collectSummonEnemyLabels(JsonNode enemyNode) {
        if (enemyNode == null || enemyNode.isNull()) {
            return List.of();
        }
        Set<String> labels = new LinkedHashSet<>();
        for (JsonNode skill : JsonSupport.array(enemyNode, "skills")) {
            for (JsonNode part : JsonSupport.array(skill, "parts")) {
                if (!"Summon".equals(JsonSupport.text(part, "skill_type"))) {
                    continue;
                }
                collectStringEntries(part.get("strval"), labels);
                collectStringEntries(part.get("sv"), labels);
            }
        }
        return labels.isEmpty() ? List.of() : List.copyOf(labels);
    }

    private static void collectStringEntries(JsonNode node, Set<String> target) {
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
        if (node.isArray()) {
            for (JsonNode item : node) {
                if (item != null && item.isString()) {
                    String value = item.asString();
                    if (!value.isBlank()) {
                        target.add(value);
                    }
                }
            }
        }
    }

    private void fetch(String relative, boolean allowNotFound) throws IOException, InterruptedException {
        Path target = cacheDir.resolve(relative);
        if (!offline && !refresh && Files.isRegularFile(target) && Files.size(target) > 0) {
            return;
        }
        if (offline) {
            if (!Files.isRegularFile(target) || Files.size(target) == 0) {
                if (allowNotFound) {
                    return;
                }
                throw new IOException("离线缓存缺少必需文件: " + relative);
            }
            return;
        }
        String base = baseUri.toString();
        URI uri = URI.create((base.endsWith("/") ? base : base + "/") + relative);
        HttpResult result = transport.get(uri);
        if (result.isNotFound() && allowNotFound) {
            return;
        }
        if (!result.isOk()) {
            throw new IOException("拉取失败 " + relative + "，HTTP " + result.statusCode());
        }
        Files.createDirectories(target.getParent());
        Files.write(target, result.body());
    }

    private static void addNonBlank(Set<String> target, List<String> values) {
        values.stream().filter(value -> !value.isBlank()).forEach(target::add);
    }
}
