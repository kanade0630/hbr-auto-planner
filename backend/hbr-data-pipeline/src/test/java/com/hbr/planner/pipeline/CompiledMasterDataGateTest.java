package com.hbr.planner.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.hbr.planner.pipeline.compile.CompiledDataReader;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class CompiledMasterDataGateTest {

    @Test
    void 编译产物可完整反序列化且达到零缺口门禁() throws Exception {
        Path dir = locateCompiled();
        var result = new CompiledDataReader().read(dir);
        var data = result.masterData();
        assertTrue(data.auditReport().gatePassed());
        assertTrue(data.styles().size() >= 386);
        assertTrue(data.skills().size() >= 746);
        assertTrue(data.passives().size() >= 915);
        assertTrue(data.latentAbilities().size() >= 139);
        assertTrue(data.accessories().size() >= 692);
        assertTrue(data.scoreAttacks().size() >= 107);
        assertTrue(data.enemies().size() >= 697);
        assertTrue(data.auditReport().totalSkillTypesCataloged() >= 330);
        assertTrue(data.auditReport().mappedSkillTypeCount() >= 330);
        int masterSkillCount = data.characters().stream()
                .mapToInt(character -> character.masterSkills().size()).sum();
        assertTrue(masterSkillCount >= 34);
        var ruka = data.characters().stream()
                .filter(character -> "RKayamori".equals(character.label())).findFirst().orElseThrow();
        assertEquals(200, ruka.maxLevel());
        assertEquals(com.hbr.planner.model.ir.EffectTiming.ON_FIRST_BATTLE_START,
                ruka.masterPassives().get(0).timing());
        var feeler = data.enemies().stream()
                .filter(enemy -> "Feeler_scoreattack_e".equals(enemy.label())).findFirst().orElseThrow();
        assertEquals("Feeler_scoreattack_e_dp01", feeler.dpBars().get(0).groupLabel());
        assertTrue(feeler.pattern().stream().noneMatch(entry -> entry.id() == 0));
        var score100 = data.scoreAttacks().stream()
                .filter(score -> "scoreAttack100".equals(score.label())).findFirst().orElseThrow();
        assertTrue(!score100.rules().get(0).ruleType().isBlank());
        assertTrue(data.styles().stream().filter(style -> !style.name().zhTw().isBlank()).count() > 100);
        assertTrue(data.styles().stream().filter(style -> !style.description().zhCn().isBlank()).count() > 100);
        assertTrue(data.styles().stream().filter(style -> !style.description().zhTw().isBlank()).count() > 100);
        assertEquals(1.0e9, data.battleConfig().normalAttenuationThreshold());
        assertEquals(2.0e9, data.battleConfig().normalAttenuationCap());
        assertEquals(0.7, data.battleConfig().normalAttenuationDecay(), 1e-9);
        assertEquals(1.0e7, data.battleConfig().exAttenuationThreshold());
        assertEquals(443_400_000.0, data.battleConfig().exAttenuationA());
        assertEquals(0.02046, data.battleConfig().exAttenuationB());
        var ring = data.accessories().stream()
                .filter(accessory -> "Acc.Ring001a".equals(accessory.label())).findFirst().orElseThrow();
        assertTrue(!ring.description().zhCn().isBlank());
        assertTrue(!ring.description().zhTw().isBlank());
        assertTrue(!ring.description().zhCn().equals(ring.name().zhCn()));
        assertTrue(!ring.description().zhTw().equals(ring.name().zhTw()));
        assertEquals(17, Files.list(dir).filter(path -> path.toString().endsWith(".json")).count());

        // D1：编译后的被动 ID 必须全局唯一，禁止出现重复 ID 冲突。
        Set<Integer> passiveIds = new LinkedHashSet<>();
        for (var passive : data.passives()) {
            passiveIds.add(passive.id());
        }
        assertEquals(data.passives().size(), passiveIds.size(),
                "compiled/passives.json 存在重复 ID");

        // D1：全部风格引用的被动 ID 必须 100% 命中编译产物索引。
        for (var style : data.styles()) {
            for (Integer referenced : style.passiveIds()) {
                assertTrue(passiveIds.contains(referenced),
                        "风格被动引用未命中编译产物: styleId=" + style.id() + ", passiveId=" + referenced);
            }
        }

        // D2：全风格通用被动 Passive.Overdrive_DamageUp 必须以原始 ID 57000002 存在。
        var overdrive = data.passives().stream()
                .filter(passive -> "Passive.Overdrive_DamageUp".equals(passive.label()))
                .findFirst().orElseThrow();
        assertEquals(57000002, overdrive.id());

        // EX#106：饰品固定被动必须从原始 effects 中的 PassiveSkill 条目完整提取。
        var fixedPassiveAccessory = data.accessories().stream()
                .filter(accessory -> accessory.id() == 5025007
                        && "Acc.Necklace006.F013".equals(accessory.label()))
                .findFirst().orElseThrow();
        assertEquals(Double.valueOf(3.0), fixedPassiveAccessory.statBonuses().get("Sp"));
        Set<String> fixedPassiveLabels = new LinkedHashSet<>();
        for (var passive : fixedPassiveAccessory.fixedPassives()) {
            fixedPassiveLabels.add(passive.label());
        }
        assertTrue(fixedPassiveLabels.contains("Passive.Start_SkillCountUp1_Light"),
                "缺失固定被动 Passive.Start_SkillCountUp1_Light");
        assertTrue(fixedPassiveLabels.contains("Passive.Start_SkillEnhance"),
                "缺失固定被动 Passive.Start_SkillEnhance");
        assertTrue(fixedPassiveLabels.contains("Passive.Start_DamageRateUp_10"),
                "缺失固定被动 Passive.Start_DamageRateUp_10");

        // EX#106：饰品条件/随机属性加成必须从原始 rng_eff 中的 Ability 条目完整提取。
        var conditionalAccessory = data.accessories().stream()
                .filter(accessory -> accessory.id() == 5023006
                        && "Acc.Necklace006.F006".equals(accessory.label()))
                .findFirst().orElseThrow();
        assertTrue(conditionalAccessory.conditionalStatBonuses().stream()
                .anyMatch(bonus -> "Luck".equals(bonus.type())
                        && bonus.value() == 48.0
                        && bonus.condition().isEmpty()),
                "缺失无条件 Luck 48.0 条件属性加成");
        for (String condition : List.of("IsAttacker()", "IsBreaker()", "IsDebuffer()", "IsBuffer()",
                "IsBlaster()", "IsHealer()", "IsDefender()")) {
            assertTrue(conditionalAccessory.conditionalStatBonuses().stream()
                    .anyMatch(bonus -> "Sp".equals(bonus.type())
                            && bonus.value() == 3.0
                            && condition.equals(bonus.condition())),
                    "缺失条件属性加成: Sp 3.0 " + condition);
        }
        assertTrue(conditionalAccessory.conditionalStatBonuses().stream()
                .filter(bonus -> "Sp".equals(bonus.type()) && bonus.value() == 3.0)
                .count() >= 7,
                "Sp 3.0 条件属性加成条目不足 7 条");

        // EX#106：全量饰品中携带固定被动的数量下限。
        long accessoriesWithFixedPassives = data.accessories().stream()
                .filter(accessory -> !accessory.fixedPassives().isEmpty())
                .count();
        assertTrue(accessoriesWithFixedPassives >= 329,
                "携带固定被动的饰品数量不足: " + accessoriesWithFixedPassives);

        // EX#106 P2：召唤子体必须已抓取并编译入 enemies.json，且主 Boss 的 SUMMON 部位必须保留子体标签。
        assertTrue(data.enemies().stream()
                        .anyMatch(enemy -> "FlatHandChild_scoreattack106_EX".equals(enemy.label())),
                "缺失召唤子体 FlatHandChild_scoreattack106_EX");
        var flatHandEx = data.enemies().stream()
                .filter(enemy -> "FlatHand2nd_scoreattack106_EX".equals(enemy.label()))
                .findFirst().orElseThrow();
        var summonPart = flatHandEx.skills().stream()
                .flatMap(skill -> java.util.stream.Stream.concat(
                        skill.preEffects().stream(), skill.postEffects().stream()))
                .filter(part -> part.primitive() instanceof com.hbr.planner.model.ir.EffectPrimitive.EnemyShieldAndSummon gimmick
                        && gimmick.mode() == com.hbr.planner.model.ir.EnemyGimmickMode.SUMMON)
                .findFirst().orElseThrow();
        assertEquals("FlatHandChild_scoreattack106_EX", summonPart.summonEnemyLabel(),
                "FlatHand2nd_scoreattack106_EX 的 SUMMON 部位子体标签不匹配");
    }

    @Test
    void 样式引用被动标签被编译产物完整覆盖() throws Exception {
        Path raw = locateRaw();
        assumeTrue(raw != null, "本地不存在真实原始语料");
        Path dir = locateCompiled();
        var data = new CompiledDataReader().read(dir).masterData();
        Set<String> compiledLabels = new LinkedHashSet<>();
        for (var passive : data.passives()) {
            compiledLabels.add(passive.label());
        }
        Set<String> rawLabels = new LinkedHashSet<>();
        for (JsonNode style : JsonSupport.read(raw.resolve("styles.json"))) {
            JsonNode passives = style.path("passives");
            if (passives.isArray()) {
                for (JsonNode passive : passives) {
                    collectPassiveLabel(passive, rawLabels);
                }
            }
            for (JsonNode step : JsonSupport.array(style.path("limit_break"), "bonus_per_level")) {
                for (JsonNode bonus : JsonSupport.array(step, "bonus")) {
                    if ("Passive".equals(JsonSupport.text(bonus, "category"))) {
                        collectPassiveLabel(bonus, rawLabels);
                    }
                }
            }
        }
        assertTrue(rawLabels.size() >= 415, "原始语料引用的被动标签数量异常: " + rawLabels.size());
        Set<String> missing = new LinkedHashSet<>(rawLabels);
        missing.removeAll(compiledLabels);
        assertTrue(missing.isEmpty(), "原始语料引用但编译产物缺失的被动标签: " + missing);
    }

    /** 收集单个被动节点上的非空标签。 */
    private static void collectPassiveLabel(JsonNode node, Set<String> labels) {
        if (node != null && node.isObject()) {
            String label = JsonSupport.text(node, "label");
            if (!label.isBlank()) {
                labels.add(label);
            }
        }
    }

    private static Path locateCompiled() {
        Path[] candidates = {
                Path.of("data/compiled"), Path.of("../../data/compiled"), Path.of("../../../data/compiled")};
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate.resolve("manifest.json"))) {
                return candidate;
            }
        }
        throw new IllegalStateException("未找到 data/compiled");
    }

    private static Path locateRaw() {
        Path[] candidates = {
                Path.of("data/raw"), Path.of("../../data/raw"), Path.of("../../../data/raw"),
                Path.of("D:/MyProject/hbr/data/raw")};
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate.resolve("styles.json"))) {
                return candidate;
            }
        }
        return null;
    }
}
