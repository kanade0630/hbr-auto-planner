package com.hbr.planner.pipeline.compile;

import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.model.ir.CompiledMasterData;

/** 一次完整编译的内存结果。 */
public record CompilationResult(
        CompiledMasterData masterData,
        CatalogIndexResponse catalogIndex,
        CompiledManifest manifest) {
}
