package com.hbr.planner.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.pipeline.compile.CompiledDataWriter;
import com.hbr.planner.pipeline.compile.CompiledManifest;
import com.hbr.planner.pipeline.compile.MasterDataCompiler;
import com.hbr.planner.pipeline.fetch.MasterDataFetcher;
import com.hbr.planner.pipeline.fetch.MasterHttpTransport;
import com.hbr.planner.pipeline.mapping.SkillTypeMapper;
import com.hbr.planner.pipeline.normalize.PartOrderOverride;
import com.hbr.planner.pipeline.normalize.SkillNormalizer;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PipelineBranchCoverageTest {

    @TempDir
    Path temp;

    @Test
    void 拉取器支持在线缓存刷新与404容忍() throws Exception {
        Path raw = temp.resolve("cache");
        byte[] skillTypes = "[]".getBytes();
        byte[] characters = "[{\"label\":\"Hero\"}]".getBytes();
        byte[] scores = "[{\"battles\":[{\"b\":[\"BossA\",\"BossA\",\"\"]}],\"ex\":{\"battle\":{\"b\":[\"BossB\"]}}}]".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        List<URI> box = new java.util.ArrayList<>();
        MasterHttpTransport transport = uri -> {
            String path = uri.getPath();
            box.add(uri);
            if (path.endsWith("skill_types.json")) return new com.hbr.planner.pipeline.fetch.HttpResult(200, skillTypes);
            if (path.endsWith("characters.json")) return new com.hbr.planner.pipeline.fetch.HttpResult(200, characters);
            if (path.endsWith("score_attack.json")) return new com.hbr.planner.pipeline.fetch.HttpResult(200, scores);
            if (path.endsWith("masterSkills/Hero.json") || path.endsWith("cn/styles.json")) {
                return new com.hbr.planner.pipeline.fetch.HttpResult(404, null);
            }
            return new com.hbr.planner.pipeline.fetch.HttpResult(200, new byte[] {1});
        };
        MasterDataFetcher fetcher = new MasterDataFetcher(
                URI.create("https://example.invalid/v1"), raw, false, false, transport);
        fetcher.fetchAll();
        assertTrue(Files.isRegularFile(raw.resolve("characters.json")));
        assertFalse(Files.exists(raw.resolve("masterSkills/Hero.json")));
        int requests = box.size();
        MasterDataFetcher offline = new MasterDataFetcher(
                URI.create("https://example.invalid/v1"), raw, true, false,
                uri -> { throw new AssertionError("不应联网"); });
        offline.fetchAll();
        assertTrue(requests > 0);
    }

    @Test
    void 拉取器完成动态敌人和主技能并刷新缓存() throws Exception {
        Path raw = temp.resolve("full");
        byte[] empty = "[]".getBytes();
        MasterHttpTransport transport = uri -> {
            String path = uri.getPath();
            if (path.endsWith("characters.json")) {
                return new com.hbr.planner.pipeline.fetch.HttpResult(200, "[{\"label\":\"Hero\"}]".getBytes());
            }
            if (path.endsWith("score_attack.json")) {
                return new com.hbr.planner.pipeline.fetch.HttpResult(200,
                        "[{\"battles\":[{\"b\":[\"BossA\",\"BossA\",\"\"]}],\"ex\":{\"battle\":{\"b\":[\"BossB\"]}}}]".getBytes());
            }
            return new com.hbr.planner.pipeline.fetch.HttpResult(200, empty);
        };
        MasterDataFetcher fetcher = new MasterDataFetcher(
                URI.create("https://example.invalid/"), raw, false, true, transport);
        fetcher.fetchAll();
        assertTrue(Files.isRegularFile(raw.resolve("masterSkills/Hero.json")));
        assertTrue(Files.isRegularFile(raw.resolve("enemies/BossA.json")));
        assertTrue(Files.isRegularFile(raw.resolve("enemies/BossB.json")));
        assertFalse(fetcher.fetchedFiles().isEmpty());
    }

    @Test
    void 顺序覆写与空值字段覆盖边界() throws Exception {
        SkillNormalizer normalizer = new SkillNormalizer(new SkillTypeMapper(),
                Map.of("S", new PartOrderOverride(List.of(1), List.of(0), List.of())));
        var skill = normalizer.normalize(JsonSupport.MAPPER.readTree("""
                {"id":1,"label":"S","name":"n","desc":"d","use_count":[1,2],"overwrite":0,
                 "overwrite_cond":"cond","parts":[
                  {"label":"a","skill_type":"AttackSkill","hits":[]},
                  {"label":"b","skill_type":"DefenseDown","hits":[{"id":2,"type":"After"}],"sstl":"X"}]}
                """), null);
        assertEquals("b", skill.preEffects().get(0).label());
        assertEquals("a", skill.attackParts().get(0).label());
        assertNotNull(skill.costModifier());
        assertEquals(List.of(1, 2), skill.useCountByRank());
        assertEquals("X", skill.preEffects().get(0).specialStatusLabels().get(0));
    }

    @Test
    void CLI覆盖全部参数与写盘读回() throws Exception {
        Path raw = temp.resolve("raw");
        Path out = temp.resolve("out");
        Files.createDirectories(raw.resolve("masterSkills"));
        Files.createDirectories(raw.resolve("enemies"));
        Files.createDirectories(raw.resolve("cn"));
        write(raw, "latest.json", "{\"version\":\"v\"}");
        write(raw, "battle_config.json", "{\"asset\":{},\"constants\":{}}");
        write(raw, "skill_types.json", "[{\"name\":\"AttackSkill\"}]");
        write(raw, "special_statuses.json", "[]");
        write(raw, "special_status_types.json", "[]");
        write(raw, "role_abilities.json", "{\"ja_JP\":{}}");
        write(raw, "characters.json", "[]");
        write(raw, "styles.json", "[]");
        write(raw, "skills.json", "[]");
        write(raw, "passives.json", "[]");
        write(raw, "latent_abilities.json", "[]");
        write(raw, "support_skills.json", "[]");
        write(raw, "accessories.json", "[]");
        write(raw, "boosters.json", "[]");
        write(raw, "chips.json", "[]");
        write(raw, "score_attack.json", "[]");
        Files.writeString(raw.resolve("cn/extra.json"), "{}");
        Files.writeString(raw.resolve("zhTW.json"), "{\"x\":{\"name\":\"tw\",\"description\":\"d\"}}");
        PipelineSummary summary = new DataPipelineCli().execute(new String[] {
                "--offline", "--raw-dir", raw.toString(), "--out", out.toString(),
                "--overrides-dir", temp.resolve("none").toString(), "--base-url", "https://example.invalid/",
                "--refresh", "--fail-on-gate"});
        assertFalse(summary.dryRun());
        assertTrue(summary.gatePassed());
        assertEquals(17, Files.list(out).filter(p -> p.toString().endsWith(".json")).count());
        CompileMain.run(new String[] {"--offline", "--raw-dir", raw.toString(),
                "--out", temp.resolve("out2").toString()});
        assertTrue(Files.isRegularFile(temp.resolve("out2/manifest.json")));
    }

    @Test
    void 空语料编译与门禁异常路径() throws Exception {
        Path raw = temp.resolve("empty");
        Files.createDirectories(raw);
        write(raw, "latest.json", "{}");
        write(raw, "battle_config.json", "{\"asset\":{},\"constants\":{}}");
        write(raw, "skill_types.json", "[{\"name\":\"Bogus\"}]");
        write(raw, "special_statuses.json", "[]");
        write(raw, "special_status_types.json", "[]");
        write(raw, "role_abilities.json", "{\"ja_JP\":{}}");
        write(raw, "characters.json", "[]");
        write(raw, "styles.json", "[]");
        write(raw, "skills.json", "[]");
        write(raw, "passives.json", "[]");
        write(raw, "latent_abilities.json", "[]");
        write(raw, "support_skills.json", "[]");
        write(raw, "accessories.json", "[]");
        write(raw, "boosters.json", "[]");
        write(raw, "chips.json", "[]");
        write(raw, "score_attack.json", "[]");
        assertThrows(IllegalStateException.class, () -> new DataPipelineCli().execute(new String[] {
                "--offline", "--raw-dir", raw.toString(), "--out", temp.resolve("bad").toString(),
                "--fail-on-gate"}));
    }

    private static void write(Path dir, String name, String content) throws Exception {
        Files.createDirectories(dir.resolve(name).getParent());
        Files.writeString(dir.resolve(name), content);
    }
}
