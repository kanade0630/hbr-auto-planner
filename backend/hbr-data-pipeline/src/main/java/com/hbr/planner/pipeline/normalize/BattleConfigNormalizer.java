package com.hbr.planner.pipeline.normalize;

import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.pipeline.util.JsonSupport;
import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import tools.jackson.databind.JsonNode;

/** 归一化战斗全局配置中的单位与倍率。 */
public final class BattleConfigNormalizer {

    public BattleConfigIr normalize(Path path) throws IOException {
        return normalize(JsonSupport.read(path));
    }

    public BattleConfigIr normalize(JsonNode root) {
        JsonNode asset = root.path("asset");
        JsonNode constants = root.path("constants");
        Map<String, Double> funnel = new LinkedHashMap<>();
        funnel.put("small", JsonSupport.decimal(constants, "funnel_small_rate", 0.06));
        funnel.put("medium", JsonSupport.decimal(constants, "funnel_medium_rate", 0.12));
        funnel.put("big", JsonSupport.decimal(constants, "funnel_big_rate", 0.25));
        funnel.put("super_big", JsonSupport.decimal(constants, "funnel_super_big_rate", 0.5));
        double normalThreshold = JsonSupport.decimal(constants, "damage_decay_threshold", 1.0e9);
        return new BattleConfigIr(
                1,
                JsonSupport.integer(asset, "sp_recovery_per_turn", 2),
                JsonSupport.integer(asset, "sp_max", 20),
                10,
                JsonSupport.integer(asset, "token_max", 10),
                JsonSupport.decimal(asset, "over_drive_point_per_hit", 250) / 100.0,
                scaleOd(JsonSupport.doubles(asset, "over_drive_damage_up_rate")),
                scaleOd(JsonSupport.doubles(asset, "over_drive_damage_up_rate_level5")),
                first(JsonSupport.integers(asset, "over_drive_recovery_sp"), 3),
                first(JsonSupport.integers(asset, "over_drive_recovery_sp_level5"), 5),
                JsonSupport.integers(asset, "over_drive_bonus_turn"),
                JsonSupport.integers(asset, "over_drive_bonus_turn_level5"),
                funnel,
                JsonSupport.decimal(asset, "critical_probability_base", 1.5) / 100.0,
                JsonSupport.decimal(asset, "critical_damage_rate", 1.5) - 1.0,
                JsonSupport.decimal(asset, "critical_ref_param_down", 50.0),
                normalThreshold,
                JsonSupport.decimal(constants, "damage_decay_parameter_a", 2.0e9),
                JsonSupport.decimal(constants, "damage_decay_parameter_c", 7.0e-10) * normalThreshold,
                1.0e7,
                443_400_000.0,
                0.02046);
    }

    private static List<Double> scaleOd(List<Double> values) {
        return values.stream().map(value -> 1.0 + value / 10000.0).toList();
    }

    private static List<Integer> first(List<Integer> values, int count) {
        return values.size() <= count ? values : values.subList(0, count);
    }
}
