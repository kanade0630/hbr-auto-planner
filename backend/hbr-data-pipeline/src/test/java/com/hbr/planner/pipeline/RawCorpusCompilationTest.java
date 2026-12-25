package com.hbr.planner.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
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
        Path overrides = locateOverrides();
        assertNotNull(overrides, "未找到本 worktree 的 data/overrides 目录");
        assertTrue(Files.isRegularFile(overrides.resolve("skill-part-order.json")));
        var result = new MasterDataCompiler().compile(raw, out, overrides, true);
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
        assertEquals(2, tojo.preEffects().size());
        assertEquals(1, tojo.attackParts().size());
        assertEquals(1, tojo.postEffects().size());
        assertEquals("TTojoSkill08_4", tojo.postEffects().get(0).label());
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
}
