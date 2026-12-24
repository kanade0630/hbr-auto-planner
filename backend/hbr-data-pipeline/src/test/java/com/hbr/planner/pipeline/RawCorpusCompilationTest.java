package com.hbr.planner.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.hbr.planner.pipeline.compile.MasterDataCompiler;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RawCorpusCompilationTest {

    @TempDir
    Path out;

    @Test
    void 本地真实语料可端到端编译通过门禁() throws Exception {
        Path raw = locateRaw();
        assumeTrue(raw != null, "本地不存在真实原始语料");
        var result = new MasterDataCompiler().compile(raw, out, null, true);
        assertTrue(result.manifest().gatePassed());
        assertTrue(result.masterData().auditReport().unmappedSkillTypes().isEmpty());
        assertTrue(result.masterData().auditReport().unknownDslSymbols().isEmpty());
        assertEquals(337, new com.hbr.planner.pipeline.mapping.SkillTypeMapper().mappedSkillTypes().size());
        int masterSkillCount = result.masterData().characters().stream()
                .mapToInt(character -> character.masterSkills().size()).sum();
        assertTrue(masterSkillCount >= 34);
        var ruka = result.masterData().characters().stream()
                .filter(character -> "RKayamori".equals(character.label())).findFirst().orElseThrow();
        assertEquals(200, ruka.maxLevel());
        assertEquals(com.hbr.planner.model.ir.EffectTiming.ON_FIRST_BATTLE_START,
                ruka.masterPassives().get(0).timing());
        var tojo = result.masterData().skills().stream()
                .filter(skill -> "TTojoSkill08".equals(skill.label())).findFirst().orElseThrow();
        assertEquals(3, tojo.postEffects().size());
        assertEquals(5, tojo.costModifier().overwriteCost());
        var shielded = result.masterData().enemies().stream()
                .filter(enemy -> "KaleidoOuroboros_scoreattack97_a_1".equals(enemy.label()))
                .findFirst().orElseThrow();
        assertEquals(6, shielded.hpBars().size());
        assertEquals(0.15, shielded.elementShield().defUpRate());
        assertEquals(2.5, shielded.resistances().elementDamageMultiplier().get("fire"));
        var feeler = result.masterData().enemies().stream()
                .filter(enemy -> "Feeler_scoreattack_e".equals(enemy.label())).findFirst().orElseThrow();
        assertEquals("Feeler_scoreattack_e_dp01", feeler.dpBars().get(0).groupLabel());
        assertTrue(feeler.pattern().stream().noneMatch(entry -> entry.id() == 0));
        var score100 = result.masterData().scoreAttacks().stream()
                .filter(score -> "scoreAttack100".equals(score.label())).findFirst().orElseThrow();
        assertTrue(!score100.rules().get(0).ruleType().isBlank());
        assertTrue(result.masterData().styles().stream()
                .filter(style -> !style.name().zhTw().isBlank()).count() > 100);
        assertTrue(result.masterData().styles().stream()
                .filter(style -> !style.description().zhCn().isBlank()).count() > 100);
    }

    private static Path locateRaw() {
        Path[] candidates = {
                Path.of("D:/MyProject/hbr/data/raw"),
                Path.of("data/raw"),
                Path.of("../../data/raw")};
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate.resolve("latest.json"))) {
                return candidate;
            }
        }
        return null;
    }
}
