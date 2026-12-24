package com.hbr.planner.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.pipeline.compile.CompiledDataReader;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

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
}
