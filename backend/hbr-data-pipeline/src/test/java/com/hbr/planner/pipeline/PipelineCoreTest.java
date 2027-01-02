package com.hbr.planner.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.NoOpReason;
import com.hbr.planner.pipeline.fetch.HttpResult;
import com.hbr.planner.pipeline.fetch.MasterDataFetcher;
import com.hbr.planner.pipeline.fetch.MasterHttpTransport;
import com.hbr.planner.pipeline.mapping.SkillTypeMapper;
import com.hbr.planner.pipeline.normalize.BattleConfigNormalizer;
import com.hbr.planner.pipeline.normalize.EnemyNormalizer;
import com.hbr.planner.pipeline.normalize.LocalizationOverlay;
import com.hbr.planner.pipeline.normalize.PartOrderOverride;
import com.hbr.planner.pipeline.normalize.ScoreAttackNormalizer;
import com.hbr.planner.pipeline.normalize.SkillNormalizer;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;

class PipelineCoreTest {

    @TempDir
    Path temp;

    @Test
    void 类型映射覆盖真实目录且拒绝未知类型() throws Exception {
        Path raw = Path.of("D:/MyProject/hbr/data/raw");
        if (!Files.isRegularFile(raw.resolve("skill_types.json"))) {
            return;
        }
        SkillTypeMapper mapper = new SkillTypeMapper();
        for (JsonNode item : JsonSupport.read(raw.resolve("skill_types.json"))) {
            assertTrue(mapper.map(item.get("name").asString()).isPresent());
        }
        assertEquals(337, mapper.mappedSkillTypes().size());
        assertEquals(8, mapper.mappedSkillTypes().stream()
                .map(mapper::map).flatMap(java.util.Optional::stream)
                .filter(EffectPrimitive.ExplicitNoOp.class::isInstance).count());
        assertEquals(NoOpReason.EMPTY_MARKER,
                ((EffectPrimitive.ExplicitNoOp) mapper.map("Nothing").orElseThrow()).reason());
        assertTrue(mapper.map("未知").isEmpty());
        assertTrue(mapper.map(null).isEmpty());
        assertFalse(mapper.collectStatefulMechanics(Map.of("Zone", List.of("Z"))).isEmpty());
        assertEquals(337, mapper.mappedSkillTypes().size());
        assertEquals(com.hbr.planner.model.ir.EffectPrimitive.StatusAilment.class,
                mapper.map("Collapse").orElseThrow().getClass());
    }

    @Test
    void 战斗配置按协议转换倍率() throws Exception {
        Path raw = Path.of("D:/MyProject/hbr/data/raw/battle_config.json");
        if (!Files.isRegularFile(raw)) {
            return;
        }
        var config = new BattleConfigNormalizer().normalize(raw);
        assertEquals(List.of(1.1, 1.2, 1.3), config.normalOdDamageMultipliers());
        assertEquals(List.of(1.5, 2.5, 3.0, 3.5, 4.0), config.exOdDamageMultipliers());
        assertEquals(2.5, config.baseHitOdPercent());
        assertEquals(0.5, config.funnelHitMultipliers().get("super_big"));
        assertEquals(0.015, config.baseCritRate());
        assertEquals(0.5, config.baseCritDamageBonus());
        assertEquals(1.0e9, config.normalAttenuationThreshold());
        assertEquals(2.0e9, config.normalAttenuationCap());
        assertEquals(0.7, config.normalAttenuationDecay(), 1e-9);
        assertEquals(1.0e7, config.exAttenuationThreshold());
        assertEquals(443_400_000.0, config.exAttenuationA());
        assertEquals(0.02046, config.exAttenuationB());
    }

    @Test
    void 技能时序与消费条件保持确定性() throws Exception {
        Path raw = Path.of("D:/MyProject/hbr/data/raw");
        if (!Files.isRegularFile(raw.resolve("skills.json"))) {
            return;
        }
        Path overridesDir = locateOverrides();
        assertNotNull(overridesDir, "未找到本 worktree 的 data/overrides 目录");
        SkillTypeMapper mapper = new SkillTypeMapper();
        SkillNormalizer normalizer =
                new SkillNormalizer(mapper, SkillNormalizer.loadOverrides(overridesDir));
        LocalizationOverlay overlay = new LocalizationOverlay(raw);
        Map<String, JsonNode> byLabel = new java.util.HashMap<>();
        JsonSupport.read(raw.resolve("skills.json")).forEach(skill ->
                byLabel.put(JsonSupport.text(skill, "label"), skill));
        var tojo = normalizer.normalize(byLabel.get("TTojoSkill08"), overlay);
        assertEquals(2, tojo.preEffects().size());
        assertEquals("TTojoSkill08_2", tojo.preEffects().get(0).label());
        assertEquals("TTojoSkill08_3", tojo.preEffects().get(1).label());
        assertEquals(1, tojo.attackParts().size());
        assertEquals("TTojoSkill08", tojo.attackParts().get(0).label());
        assertEquals(1, tojo.postEffects().size());
        assertEquals("TTojoSkill08_4", tojo.postEffects().get(0).label());
        assertTrue(tojo.postEffects().get(0).primitive() instanceof EffectPrimitive.StatusAilment);
        assertEquals("ConfusionRandom",
                ((EffectPrimitive.StatusAilment) tojo.postEffects().get(0).primitive()).sourceSkillType());
        assertEquals(5, tojo.costModifier().overwriteCost());
        assertEquals(List.of(-1), tojo.useCountByRank());
        var r54 = normalizer.normalize(byLabel.get("RKayamoriSkill54"), overlay);
        assertEquals(1, r54.preEffects().size());
        assertEquals(1, r54.attackParts().size());
        assertNotNull(normalizer.normalize(byLabel.get("RKayamoriSkill59"), overlay));
        assertNotNull(normalizer.normalize(byLabel.get("YIzumiSkill53"), overlay));
        assertNotNull(normalizer.normalize(byLabel.get("YIzumiSkill51"), overlay));
    }

    @Test
    void 覆写文件从临时目录加载且缺省与null分段列表视为空() throws Exception {
        Path overridesDir = temp.resolve("overrides");
        Files.createDirectories(overridesDir);
        Files.writeString(overridesDir.resolve("skill-part-order.json"), """
                {
                  "S": {"preEffects": [0, 1], "attackParts": null},
                  "T": {"preEffects": [0, 1]}
                }
                """);
        SkillNormalizer normalizer = new SkillNormalizer(new SkillTypeMapper(),
                SkillNormalizer.loadOverrides(overridesDir));
        for (String label : List.of("S", "T")) {
            var skill = normalizer.normalize(sampleSkill(label), null);
            assertEquals(List.of("a", "b"),
                    skill.preEffects().stream().map(part -> part.label()).toList());
            assertTrue(skill.attackParts().isEmpty());
            assertTrue(skill.postEffects().isEmpty());
        }
    }

    @Test
    void 覆写下标为null时抛出非法参数异常() throws Exception {
        SkillNormalizer normalizer = new SkillNormalizer(new SkillTypeMapper(),
                Map.of("S", new PartOrderOverride(Arrays.asList(1, null), List.of(0), List.of())));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> normalizer.normalize(sampleSkill("S"), null));
        assertTrue(error.getMessage().contains("S"));
        assertTrue(error.getMessage().contains("preEffects"));
    }

    @Test
    void 覆写下标遗漏时抛出非法参数异常() throws Exception {
        SkillNormalizer normalizer = new SkillNormalizer(new SkillTypeMapper(),
                Map.of("S", new PartOrderOverride(List.of(0), List.of(), List.of())));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> normalizer.normalize(sampleSkill("S"), null));
        assertTrue(error.getMessage().contains("S"));
        assertTrue(error.getMessage().contains("遗漏"));
    }

    @Test
    void 覆写下标重复时抛出非法参数异常() throws Exception {
        SkillNormalizer sameSection = new SkillNormalizer(new SkillTypeMapper(),
                Map.of("S", new PartOrderOverride(Arrays.asList(0, 0), List.of(1), List.of())));
        IllegalArgumentException duplicated = assertThrows(IllegalArgumentException.class,
                () -> sameSection.normalize(sampleSkill("S"), null));
        assertTrue(duplicated.getMessage().contains("S"));
        assertTrue(duplicated.getMessage().contains("重复"));

        SkillNormalizer crossSection = new SkillNormalizer(new SkillTypeMapper(),
                Map.of("S", new PartOrderOverride(List.of(0), List.of(0), List.of(1))));
        IllegalArgumentException crossed = assertThrows(IllegalArgumentException.class,
                () -> crossSection.normalize(sampleSkill("S"), null));
        assertTrue(crossed.getMessage().contains("S"));
        assertTrue(crossed.getMessage().contains("重复"));
    }

    @Test
    void 覆写下标越界时抛出非法参数异常() throws Exception {
        SkillNormalizer negative = new SkillNormalizer(new SkillTypeMapper(),
                Map.of("S", new PartOrderOverride(List.of(-1), List.of(0), List.of(1))));
        IllegalArgumentException belowRange = assertThrows(IllegalArgumentException.class,
                () -> negative.normalize(sampleSkill("S"), null));
        assertTrue(belowRange.getMessage().contains("S"));
        assertTrue(belowRange.getMessage().contains("越界"));

        SkillNormalizer aboveRange = new SkillNormalizer(new SkillTypeMapper(),
                Map.of("S", new PartOrderOverride(List.of(0), List.of(2), List.of(1))));
        IllegalArgumentException overRange = assertThrows(IllegalArgumentException.class,
                () -> aboveRange.normalize(sampleSkill("S"), null));
        assertTrue(overRange.getMessage().contains("S"));
        assertTrue(overRange.getMessage().contains("越界"));
    }

    @Test
    void CLI默认覆写目录解析规则() throws Exception {
        Path defaultDir = temp.resolve("overrides");
        Files.createDirectories(defaultDir);
        assertEquals(Path.of("explicit"),
                DataPipelineCli.resolveOverridesDir("explicit", defaultDir));
        assertEquals(defaultDir, DataPipelineCli.resolveOverridesDir(null, defaultDir));
        assertNull(DataPipelineCli.resolveOverridesDir(null, temp.resolve("missing")));
    }

    @Test
    void 敌人血条属性盾与耐性正确归一化() throws Exception {
        Path raw = Path.of("D:/MyProject/hbr/data/raw");
        if (!Files.isRegularFile(raw.resolve("enemies/KaleidoOuroboros_scoreattack97_a_1.json"))) {
            return;
        }
        SkillNormalizer skill = new SkillNormalizer(new SkillTypeMapper());
        EnemyNormalizer normalizer = new EnemyNormalizer(skill, new LocalizationOverlay(raw));
        var enemy = normalizer.normalize(JsonSupport.read(
                raw.resolve("enemies/KaleidoOuroboros_scoreattack97_a_1.json")));
        assertEquals(6, enemy.hpBars().size());
        assertEquals(0.15, enemy.elementShield().defUpRate());
        assertEquals(1.5, enemy.resistances().elementWeaknessBonus().get("fire"));
        assertEquals(2.5, enemy.resistances().elementDamageMultiplier().get("fire"));
        assertNotNull(enemy.pattern());
    }

    @Test
    void 离线拉取读取缓存并校验缺失必需文件() throws Exception {
        Files.writeString(temp.resolve("latest.json"), "{}");
        MasterDataFetcher fetcher = new MasterDataFetcher(
                java.net.URI.create("https://example.invalid/"), temp, true, false,
                uri -> { throw new AssertionError("离线模式不得请求网络"); });
        assertThrows(java.io.IOException.class, fetcher::fetchAll);
        assertTrue(new HttpResult(404, null).isNotFound());
        assertTrue(new HttpResult(200, new byte[] {1}).isOk());
    }

    @Test
    void CLI参数缺失值与失败门禁均明确报错() throws Exception {
        DataPipelineCli cli = new DataPipelineCli();
        assertThrows(IllegalArgumentException.class,
                () -> cli.execute(new String[] {"--raw-dir"}));
        assertThrows(IllegalArgumentException.class,
                () -> cli.execute(new String[] {"--bogus"}));
        Path raw = Path.of("D:/MyProject/hbr/data/raw");
        if (Files.isRegularFile(raw.resolve("latest.json"))) {
            PipelineSummary summary = cli.execute(new String[] {
                    "--offline", "--raw-dir", raw.toString(), "--dry-run"});
            assertTrue(summary.dryRun());
            assertTrue(summary.gatePassed());
        }
    }

    /** 定位本 worktree 的覆写目录，避免指向主仓库的同名目录。 */
    private static Path locateOverrides() {
        Path[] candidates = {Path.of("../../data/overrides"), Path.of("data/overrides")};
        for (Path candidate : candidates) {
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** 构造仅含两个 parts 的最小技能，用于覆写校验单测。 */
    private static JsonNode sampleSkill(String label) throws Exception {
        return JsonSupport.MAPPER.readTree("""
                {"id":1,"label":"%s","name":"n","desc":"d","parts":[
                  {"label":"a","skill_type":"AttackSkill","hits":[]},
                  {"label":"b","skill_type":"DefenseDown","hits":[{"id":99,"type":"Main"}]}]}
                """.formatted(label));
    }

    @Test
    void 召唤技能部位保留strval字符串目标() throws Exception {
        SkillNormalizer normalizer = new SkillNormalizer(new SkillTypeMapper());
        JsonNode summonSkillNode = JsonSupport.MAPPER.readTree("""
                {
                  "id": 46544174,
                  "label": "FlatHand2nd_scoreattack106_Summon_EX",
                  "name": "Summon",
                  "desc": "",
                  "target_type": "None",
                  "parts": [
                    {
                      "label": "FlatHand2nd_scoreattack106_Summon_EX_p0",
                      "skill_type": "Summon",
                      "target_type": "None",
                      "strval": ["FlatHandChild_scoreattack106_EX", -1],
                      "hits": []
                    }
                  ]
                }
                """);
        var compiled = normalizer.normalize(summonSkillNode, new LocalizationOverlay(temp));
        assertEquals(1, compiled.preEffects().size());
        var part = compiled.preEffects().getFirst();
        assertEquals(List.of(-1), part.strval());
        assertEquals(List.of("FlatHandChild_scoreattack106_EX"), part.strvalTexts());
        assertEquals("FlatHandChild_scoreattack106_EX", part.summonEnemyLabel());
    }

    @Test
    void 拉取器BFS递归补抓Summon子体敌人() throws Exception {
        java.util.Map<String, String> remote = new java.util.HashMap<>();
        for (String staticFile : MasterDataFetcher.STATIC_FILES) {
            remote.put(staticFile, "[]");
        }
        remote.put("latest.json", "{\"version\":\"1\"}");
        remote.put("battle_config.json", "{}");
        remote.put("characters.json", "{\"root\":[]}");
        remote.put("score_attack.json", """
                [{"id":106,"battles":[{"label":"b1","b":["FlatHand2nd_scoreattack106_EX"]}]}]
                """);
        remote.put("enemies/FlatHand2nd_scoreattack106_EX.json", """
                {
                  "label": "FlatHand2nd_scoreattack106_EX",
                  "skills": [
                    {
                      "id": 46544174,
                      "parts": [
                        {"skill_type": "Summon", "strval": ["FlatHandChild_scoreattack106_EX", -1]}
                      ]
                    }
                  ]
                }
                """);
        remote.put("enemies/FlatHandChild_scoreattack106_EX.json", """
                {
                  "label": "FlatHandChild_scoreattack106_EX",
                  "skills": []
                }
                """);
        MasterHttpTransport transport = uri -> {
            String path = uri.getPath();
            String relative = path.startsWith("/") ? path.substring(1) : path;
            String body = remote.get(relative);
            return body == null
                    ? new HttpResult(404, null)
                    : new HttpResult(200, body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        };
        MasterDataFetcher fetcher = new MasterDataFetcher(
                java.net.URI.create("https://example.invalid/"), temp, false, true, transport);
        fetcher.fetchAll();
        assertTrue(Files.isRegularFile(temp.resolve("enemies/FlatHand2nd_scoreattack106_EX.json")));
        assertTrue(Files.isRegularFile(temp.resolve("enemies/FlatHandChild_scoreattack106_EX.json")));
    }

    @Test
    void 指定技能追击部位保留内嵌技能对象id与label() throws Exception {
        SkillNormalizer normalizer = new SkillNormalizer(new SkillTypeMapper());
        LocalizationOverlay localization = new LocalizationOverlay(temp);
        JsonNode arrayObjPart = JsonSupport.MAPPER.readTree("""
                {
                  "label": "Passive.Start_UseSkill_Morale02",
                  "skill_type": "AdditionalHitOnSpecifiedSkill",
                  "target_type": "Self",
                  "strval": [-1, {"id": 46002515, "label": "KHiiragiSkill08"}],
                  "hits": []
                }
                """);
        var compiledArray = normalizer.compilePart(arrayObjPart, localization);
        assertEquals(List.of(-1, 46002515), compiledArray.strval());
        assertEquals(List.of("KHiiragiSkill08"), compiledArray.strvalTexts());

        JsonNode singleObjPart = JsonSupport.MAPPER.readTree("""
                {
                  "label": "Passive.SingleSkillObj",
                  "skill_type": "AdditionalHitOnSpecifiedSkill",
                  "target_type": "Self",
                  "strval": {"id": 46001527, "label": "KAsakuraSkill11"},
                  "hits": []
                }
                """);
        var compiledSingle = normalizer.compilePart(singleObjPart, localization);
        assertEquals(List.of(46001527), compiledSingle.strval());
        assertEquals(List.of("KAsakuraSkill11"), compiledSingle.strvalTexts());

        // SkillFormControl 仅将内嵌技能对象编译至 branches，不污染 strval / strvalTexts
        JsonNode formControlPart = JsonSupport.MAPPER.readTree("""
                {
                  "label": "FormControlTest",
                  "skill_type": "SkillCondition",
                  "target_type": "Self",
                  "strval": [
                    {
                      "id": 9001,
                      "label": "BranchA",
                      "name": "A",
                      "desc": "",
                      "parts": []
                    }
                  ],
                  "hits": []
                }
                """);
        var compiledForm = normalizer.compilePart(formControlPart, localization);
        assertEquals(1, compiledForm.branches().size());
        assertEquals(9001, compiledForm.branches().getFirst().id());
        assertTrue(compiledForm.strval().isEmpty());
        assertTrue(compiledForm.strvalTexts().isEmpty());
    }

    @Test
    void 积分挑战EX超越覆写提取perHit与perHitTaken基点() throws Exception {
        SkillNormalizer skillNormalizer = new SkillNormalizer(new SkillTypeMapper());
        LocalizationOverlay localization = new LocalizationOverlay(temp);
        var battleConfig = new BattleConfigNormalizer().normalize(JsonSupport.MAPPER.readTree("{}"));
        ScoreAttackNormalizer saNormalizer = new ScoreAttackNormalizer(skillNormalizer, localization, battleConfig);

        JsonNode saWithOd = JsonSupport.MAPPER.readTree("""
                {
                  "id": 145000107,
                  "label": "scoreAttack107",
                  "name": "#107",
                  "desc": "",
                  "score_calc": {},
                  "battles": [],
                  "rules": [],
                  "ex": {
                    "battle": {
                      "id": 138014199,
                      "label": "Battle.Scoreattack107_EX",
                      "d": 1,
                      "dn": "EX",
                      "b": ["BossA"],
                      "od": {
                        "per_hit": [100, 100, 100, 100, 100],
                        "per_status": [1200, 1200],
                        "per_hit_taken": [2000, 2000, 2000, 2000, 2000]
                      }
                    },
                    "rules": []
                  }
                }
                """);
        var compiled = saNormalizer.normalize(saWithOd);
        assertNotNull(compiled.exOdOverride());
        assertEquals(List.of(100, 100, 100, 100, 100), compiled.exOdOverride().perHitBps());
        assertEquals(List.of(1200, 1200), compiled.exOdOverride().perStatusBps());
        assertEquals(List.of(2000, 2000, 2000, 2000, 2000), compiled.exOdOverride().perHitTakenBps());

        JsonNode saWithoutOdFields = JsonSupport.MAPPER.readTree("""
                {
                  "id": 145000105,
                  "label": "scoreAttack105",
                  "name": "#105",
                  "desc": "",
                  "score_calc": {},
                  "battles": [],
                  "rules": [],
                  "ex": {
                    "battle": {
                      "id": 138014195,
                      "label": "Battle.Scoreattack105_EX",
                      "d": 1,
                      "dn": "EX",
                      "b": ["BossA"],
                      "od": {
                        "per_hit": [250, 250],
                        "per_status": null,
                        "per_hit_taken": null
                      }
                    },
                    "rules": []
                  }
                }
                """);
        var compiledNulls = saNormalizer.normalize(saWithoutOdFields);
        assertNotNull(compiledNulls.exOdOverride());
        assertEquals(List.of(250, 250), compiledNulls.exOdOverride().perHitBps());
        assertTrue(compiledNulls.exOdOverride().perStatusBps().isEmpty());
        assertTrue(compiledNulls.exOdOverride().perHitTakenBps().isEmpty());
    }

    @Test
    void skillNormalizerMarksExtraEffectsForAttackAndMultiBuffSkills() {
        SkillNormalizer normalizer = new SkillNormalizer(new SkillTypeMapper());
        JsonNode attackWithBuff = JsonSupport.MAPPER.readTree("""
                {
                  "id": 990001,
                  "label": "Test.AttackWithBuff",
                  "name": "测试攻击技",
                  "desc": "",
                  "hit_count": 1,
                  "target_type": "Single",
                  "consume_type": "Sp",
                  "sp_cost": 10,
                  "max_level": 10,
                  "parts": [
                    {
                      "label": "BuffPart",
                      "skill_type": "AttackUp",
                      "target_type": "Self",
                      "power": [0.5, 0.65],
                      "diff_for_max": 200,
                      "effect": {"exitCond": "PlayerTurnEnd", "exitVal": [1]}
                    },
                    {
                      "label": "AttackPart",
                      "skill_type": "AttackSkill",
                      "target_type": "Single",
                      "power": [1000, 2000],
                      "diff_for_max": 150,
                      "hits": [{"id": 1, "type": "Main", "power_ratio": 1.0}]
                    }
                  ]
                }
                """);
        var compiledAttack = normalizer.normalize(attackWithBuff, null);
        assertTrue(compiledAttack.preEffects().getFirst().extraEffect(), "攻击技的附加 Buff 应标记为额外效果");
        assertFalse(compiledAttack.attackParts().getFirst().extraEffect(), "攻击部位应为主效果");

        JsonNode multiBuff = JsonSupport.MAPPER.readTree("""
                {
                  "id": 990002,
                  "label": "Test.MultiBuff",
                  "name": "测试双Buff",
                  "desc": "",
                  "hit_count": 0,
                  "target_type": "AllyFront",
                  "consume_type": "Sp",
                  "sp_cost": 8,
                  "max_level": 10,
                  "parts": [
                    {
                      "label": "MainBuff",
                      "skill_type": "AttackUp",
                      "target_type": "AllyFront",
                      "power": [0.5, 0.65],
                      "diff_for_max": 200,
                      "effect": {"exitCond": "Count", "exitVal": [1]}
                    },
                    {
                      "label": "SubBuff",
                      "skill_type": "CriticalRateUp",
                      "target_type": "AllyFront",
                      "power": [0.3, 0.5],
                      "diff_for_max": 200,
                      "effect": {"exitCond": "Count", "exitVal": [1]}
                    }
                  ]
                }
                """);
        var compiledMulti = normalizer.normalize(multiBuff, null);
        assertFalse(compiledMulti.preEffects().get(0).extraEffect(), "首个含 power 的部位应为主效果");
        assertTrue(compiledMulti.preEffects().get(1).extraEffect(), "后续含 power 的部位应为额外效果");
    }
}
