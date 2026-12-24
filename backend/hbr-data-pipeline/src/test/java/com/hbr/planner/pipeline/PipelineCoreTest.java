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
import com.hbr.planner.pipeline.normalize.SkillNormalizer;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.nio.file.Files;
import java.nio.file.Path;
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
        SkillTypeMapper mapper = new SkillTypeMapper();
        SkillNormalizer normalizer = new SkillNormalizer(mapper);
        LocalizationOverlay overlay = new LocalizationOverlay(raw);
        Map<String, JsonNode> byLabel = new java.util.HashMap<>();
        JsonSupport.read(raw.resolve("skills.json")).forEach(skill ->
                byLabel.put(JsonSupport.text(skill, "label"), skill));
        var tojo = normalizer.normalize(byLabel.get("TTojoSkill08"), overlay);
        assertTrue(tojo.preEffects().isEmpty());
        assertEquals(3, tojo.postEffects().size());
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
}
