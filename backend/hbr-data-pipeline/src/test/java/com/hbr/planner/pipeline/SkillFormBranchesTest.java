package com.hbr.planner.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.HitPhase;
import com.hbr.planner.model.ir.SkillFormMode;
import com.hbr.planner.pipeline.mapping.SkillTypeMapper;
import com.hbr.planner.pipeline.normalize.SkillNormalizer;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * 验证 {@link SkillNormalizer} 会将 SkillSwitch / SkillCondition / ReplaceNormalSkill 等
 * {@link EffectPrimitive.SkillFormControl} 部位的 {@code strval} 嵌套分支对象完整编译进
 * {@link CompiledSkillPart#branches()}，同时保留整数 {@code strval}。
 */
class SkillFormBranchesTest {

    @Test
    void skillSwitchPartPreservesCompiledSubSkillBranches() throws Exception {
        JsonNode raw = JsonSupport.MAPPER.readTree("""
                {
                  "id": 46002211,
                  "label": "IMinaseSkill06",
                  "name": "コズミックレイ",
                  "desc": "switch",
                  "hit_count": 2,
                  "target_type": "All",
                  "consume_type": "Sp",
                  "sp_cost": 8,
                  "max_level": 10,
                  "use_count": -1,
                  "parts": [{
                    "label": "IMinaseSkill06",
                    "skill_type": "SkillSwitch",
                    "target_type": "All",
                    "type": "Stab",
                    "elements": ["Ice"],
                    "power": [0.0, 0.0],
                    "value": [0.0, 0.0],
                    "strval": [
                      {
                        "id": 46002212,
                        "label": "IMinaseSkill06a",
                        "name": "コズミックレイ",
                        "desc": "ice",
                        "hit_count": 2,
                        "target_type": "All",
                        "consume_type": "Sp",
                        "sp_cost": 8,
                        "max_level": 10,
                        "use_count": -1,
                        "overwrite": 0,
                        "overwrite_cond": "CountBC(IsPlayer() && IsCharacter(IMinase))>0",
                        "hits": [
                          {"id": 1, "type": "Main", "power_ratio": 0.4},
                          {"id": 2, "type": "Main", "power_ratio": 0.6}
                        ],
                        "parts": [
                          {
                            "label": "IMinaseSkill06a_pre",
                            "skill_type": "CriticalDamageUp",
                            "target_type": "Self",
                            "elements": ["Ice"],
                            "power": [0.5, 0.0],
                            "hits": [{"id": 1, "type": "Before", "power_ratio": 0.0}]
                          },
                          {
                            "label": "IMinaseSkill06a",
                            "skill_type": "AttackSkill",
                            "target_type": "All",
                            "type": "Stab",
                            "elements": ["Ice"],
                            "power": [2805.0, 5610.0],
                            "hits": []
                          },
                          {
                            "label": "IMinaseSkill06a_2",
                            "skill_type": "Morale",
                            "target_type": "AllyFront",
                            "power": [3.0, 0.0],
                            "hits": [{"id": 1, "type": "After", "power_ratio": 0.0}]
                          }
                        ]
                      },
                      {
                        "id": 46002213,
                        "label": "IMinaseSkill06b",
                        "name": "コズミックレイ",
                        "desc": "dark",
                        "hit_count": 2,
                        "target_type": "All",
                        "consume_type": "Sp",
                        "sp_cost": 6,
                        "max_level": 10,
                        "use_count": -1,
                        "overwrite": 3,
                        "overwrite_cond": "IsFront()==1",
                        "parts": [
                          {
                            "label": "IMinaseSkill06b",
                            "skill_type": "AttackSkill",
                            "target_type": "All",
                            "type": "Stab",
                            "elements": ["Dark"],
                            "power": [2805.0, 5610.0],
                            "hits": []
                          }
                        ]
                      }
                    ]
                  }]
                }
                """);

        CompiledSkill skill = new SkillNormalizer(new SkillTypeMapper()).normalize(raw, null);
        assertEquals(1, skill.preEffects().size());
        CompiledSkillPart switchPart = skill.preEffects().getFirst();
        assertTrue(switchPart.primitive() instanceof EffectPrimitive.SkillFormControl fc
                && fc.mode() == SkillFormMode.SKILL_SWITCH);
        assertTrue(switchPart.strval().isEmpty(), "对象分支不应污染整数 strval");
        assertEquals(2, switchPart.branches().size(), "SkillSwitch 应保留两个完整子技能分支");

        CompiledSkill iceBranch = switchPart.branches().get(0);
        assertEquals(46002212, iceBranch.id());
        assertEquals("IMinaseSkill06a", iceBranch.label());
        assertEquals(8, iceBranch.spCost());
        assertEquals(2, iceBranch.hitCount());
        assertNotNull(iceBranch.costModifier());
        assertEquals(0, iceBranch.costModifier().overwriteCost());
        assertEquals("CountBC(IsPlayer() && IsCharacter(IMinase))>0", iceBranch.costModifier().overwriteCond());
        assertEquals(2, iceBranch.skillHits().size());
        assertEquals(HitPhase.MAIN, iceBranch.skillHits().get(0).phase());
        assertEquals(0.4, iceBranch.skillHits().get(0).powerRatio());
        assertEquals(1, iceBranch.preEffects().size());
        assertEquals("IMinaseSkill06a_pre", iceBranch.preEffects().get(0).label());
        assertEquals(1, iceBranch.attackParts().size());
        assertEquals(List.of("Ice"), iceBranch.attackParts().get(0).elements());
        assertEquals(1, iceBranch.postEffects().size());
        assertEquals("IMinaseSkill06a_2", iceBranch.postEffects().get(0).label());

        CompiledSkill darkBranch = switchPart.branches().get(1);
        assertEquals(46002213, darkBranch.id());
        assertEquals(6, darkBranch.spCost());
        assertNotNull(darkBranch.costModifier());
        assertEquals(3, darkBranch.costModifier().overwriteCost());
        assertEquals("IsFront()==1", darkBranch.costModifier().overwriteCond());
        assertEquals(List.of("Dark"), darkBranch.attackParts().get(0).elements());
    }

    @Test
    void skillConditionAndReplaceKeepIntegerStrvalAlongsideBranches() throws Exception {
        JsonNode raw = JsonSupport.MAPPER.readTree("""
                {
                  "id": 46406401,
                  "label": "YoOhshimaPassiveSkill01",
                  "name": "追撃置換",
                  "desc": "desc",
                  "parts": [{
                    "label": "YoOhshimaPassiveSkill01",
                    "skill_type": "ReplacePursuit",
                    "target_type": "Self",
                    "cond": "HasSkill(YoOhshimaSkill53)==1",
                    "strval": [
                      {
                        "id": 46006408,
                        "label": "YoOhshimaSkill53",
                        "name": "sub",
                        "desc": "sub desc",
                        "hit_count": 3,
                        "target_type": "Single",
                        "consume_type": "Sp",
                        "sp_cost": 10,
                        "cond": "IsFront()==0",
                        "parts": [
                          {
                            "label": "YoOhshimaSkill53",
                            "skill_type": "AttackSkill",
                            "target_type": "Single",
                            "type": "Slash",
                            "elements": ["Dark"],
                            "power": [1000.0, 2000.0]
                          }
                        ]
                      },
                      -1
                    ]
                  }]
                }
                """);

        CompiledSkill skill = new SkillNormalizer(new SkillTypeMapper()).normalize(raw, null);
        CompiledSkillPart part = skill.preEffects().getFirst();
        assertEquals("HasSkill(YoOhshimaSkill53)==1", part.cond());
        assertEquals(List.of(-1), part.strval(), "必须保留整数 strval 元素");
        assertEquals(1, part.branches().size());
        CompiledSkill branch = part.branches().getFirst();
        assertEquals(46006408, branch.id());
        assertEquals("IsFront()==0", branch.cond());
        assertEquals(10, branch.spCost());
        assertEquals(3, branch.hitCount());
        assertFalse(branch.attackParts().isEmpty());
    }

    @Test
    void nonFormPartIgnoresNonObjectStrvalAndKeepsIntegers() throws Exception {
        JsonNode raw = JsonSupport.MAPPER.readTree("""
                {
                  "id": 1,
                  "label": "PlainSkill",
                  "name": "n",
                  "desc": "d",
                  "parts": [{
                    "label": "PlainSkill_1",
                    "skill_type": "AttackSkill",
                    "target_type": "Single",
                    "type": "Slash",
                    "elements": ["Fire"],
                    "power": [100.0, 200.0],
                    "strval": [42, -1]
                  }]
                }
                """);

        CompiledSkill skill = new SkillNormalizer(new SkillTypeMapper()).normalize(raw, null);
        CompiledSkillPart part = skill.attackParts().getFirst();
        assertEquals(List.of(42, -1), part.strval());
        assertTrue(part.branches().isEmpty());
    }
}
