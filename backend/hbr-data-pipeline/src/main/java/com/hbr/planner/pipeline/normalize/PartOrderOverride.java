package com.hbr.planner.pipeline.normalize;

import java.util.List;

/** 单个技能的部位置换顺序覆写。 */
public record PartOrderOverride(
        List<Integer> preEffects, List<Integer> attackParts, List<Integer> postEffects) {

}
