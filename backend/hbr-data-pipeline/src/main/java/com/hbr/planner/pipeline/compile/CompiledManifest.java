package com.hbr.planner.pipeline.compile;

import com.hbr.planner.model.ir.MasterVersionInfo;
import java.util.Map;

/** 编译产物的版本、实体数量与门禁状态清单。 */
public record CompiledManifest(
        MasterVersionInfo versionInfo, Map<String, Integer> entityCounts, boolean gatePassed) {

    public CompiledManifest {
        entityCounts = entityCounts == null ? Map.of() : Map.copyOf(entityCounts);
    }
}
