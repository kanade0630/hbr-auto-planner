package com.hbr.planner.pipeline.normalize;

import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.model.ir.CompiledScoreAttack;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.ScoreAttackBattleIr;
import com.hbr.planner.model.ir.ScoreAttackCalcIr;
import com.hbr.planner.model.ir.ScoreAttackOdOverrideIr;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.util.ArrayList;
import java.util.List;
import tools.jackson.databind.JsonNode;

/** 编译积分挑战的 Normal 与 EX 战斗、规则及超越覆盖。 */
public final class ScoreAttackNormalizer {

    private final SkillNormalizer skills;
    private final LocalizationOverlay localization;
    private final BattleConfigIr battleConfig;

    public ScoreAttackNormalizer(SkillNormalizer skills, LocalizationOverlay localization,
            BattleConfigIr battleConfig) {
        this.skills = skills;
        this.localization = localization;
        this.battleConfig = battleConfig;
    }

    public CompiledScoreAttack normalize(JsonNode raw) {
        String label = JsonSupport.text(raw, "label");
        JsonNode calc = raw.path("score_calc");
        ScoreAttackCalcIr calcIr = new ScoreAttackCalcIr(
                JsonSupport.decimal(calc, "sbtr", 0), JsonSupport.decimal(calc, "lsbtr", 0),
                JsonSupport.integer(calc, "sbnb", 0), JsonSupport.decimal(calc, "tmdc", 0),
                JsonSupport.integer(calc, "etc", 0), JsonSupport.decimal(calc, "min_tr", 0),
                JsonSupport.decimal(calc, "max_tr", 0), JsonSupport.decimal(calc, "btcfr", 0),
                JsonSupport.decimal(calc, "btr", 0), JsonSupport.integer(calc, "calc_ver", 0));
        List<ScoreAttackBattleIr> battles = new ArrayList<>();
        for (JsonNode battle : JsonSupport.array(raw, "battles")) {
            battles.add(battle(battle, JsonSupport.integer(battle, "id", 0)));
        }
        JsonNode ex = raw.path("ex");
        JsonNode exBattle = ex.path("battle");
        ScoreAttackOdOverrideIr override = null;
        if (!ex.isMissingNode() && !ex.isNull() && exBattle.isObject() && !exBattle.isEmpty()) {
            int id = JsonSupport.integer(exBattle, "id", 0);
            battles.add(battle(exBattle, id));
            JsonNode odNode = exBattle.path("od");
            if (!odNode.isMissingNode() && !odNode.isNull()) {
                override = new ScoreAttackOdOverrideIr(true,
                        battleConfig.exOdDamageMultipliers(),
                        battleConfig.exOdSpRecovery(), battleConfig.exOdTurnCounts(), 5,
                        JsonSupport.integers(odNode, "per_hit"),
                        JsonSupport.integers(odNode, "per_status"),
                        JsonSupport.integers(odNode, "per_hit_taken"));
            }
        }
        List<ScoreAttackRuleIr> rules = new ArrayList<>();
        for (JsonNode rule : JsonSupport.array(raw, "rules")) {
            rules.add(rule(rule));
        }
        for (JsonNode rule : JsonSupport.array(ex, "rules")) {
            rules.add(rule(rule));
        }
        return new CompiledScoreAttack(
                JsonSupport.integer(raw, "id", 0), label,
                localization.text(JsonSupport.text(raw, "name"), label),
                localization.text(JsonSupport.text(raw, "desc"), label + ".desc"),
                calcIr, override, JsonSupport.integer(raw, "max_rules", 0), battles, rules);
    }

    private static ScoreAttackBattleIr battle(JsonNode battle, int id) {
        return new ScoreAttackBattleIr(
                id, JsonSupport.text(battle, "label"), JsonSupport.integer(battle, "d", 0),
                new LocalizedText(JsonSupport.text(battle, "dn"), "", ""),
                JsonSupport.integer(battle, "ds", 0), JsonSupport.integer(battle, "rs", 0),
                JsonSupport.texts(battle, "b").stream().filter(value -> !value.isBlank()).toList(),
                JsonSupport.integers(battle, "rbl"), JsonSupport.longs(battle, "dl"),
                JsonSupport.longs(battle, "hl"), JsonSupport.doubles(battle, "al"),
                JsonSupport.integer(battle, "tl", 0));
    }

    private ScoreAttackRuleIr rule(JsonNode rule) {
        List<EffectTiming> timings = new ArrayList<>();
        for (JsonNode timing : JsonSupport.array(rule, "timing")) {
            timings.add(EffectTiming.fromRaw(timing.asString()).orElse(EffectTiming.NONE));
        }
        List<CompiledSkillPart> parts = skills.compileParts(rule.get("parts"), JsonSupport.text(rule, "label"));
        String label = JsonSupport.text(rule, "label");
        return new ScoreAttackRuleIr(
                JsonSupport.integer(rule, "id", 0), label,
                localization.text(JsonSupport.text(rule, "name"), label),
                localization.text(JsonSupport.text(rule, "desc"), label + ".desc"),
                firstText(rule, "type", "rule_type"), JsonSupport.text(rule, "target"),
                JsonSupport.integer(rule, "grade", 0), JsonSupport.integer(rule, "interval", 0),
                JsonSupport.integer(rule, "term", 0), JsonSupport.integer(rule, "arg", 0),
                JsonSupport.integer(rule, "arg2", 0), timings, parts);
    }

    private static String firstText(JsonNode node, String first, String fallback) {
        String value = JsonSupport.text(node, first);
        return value.isBlank() ? JsonSupport.text(node, fallback) : value;
    }
}
