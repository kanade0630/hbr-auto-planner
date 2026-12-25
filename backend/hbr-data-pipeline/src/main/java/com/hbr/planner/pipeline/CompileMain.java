package com.hbr.planner.pipeline;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 离线或在线数据编译的独立入口。 */
public final class CompileMain {

    private CompileMain() {
    }

    public static void main(String[] args) {
        PipelineSummary summary = run(args);
        System.out.println("dryRun=" + summary.dryRun()
                + ", unmappedSkillTypes=" + summary.unmappedSkillTypes()
                + ", unknownDslSymbols=" + summary.unknownDslSymbols());
    }

    public static PipelineSummary run(String[] args) {
        List<String> arguments = args == null
                ? new ArrayList<>() : new ArrayList<>(Arrays.asList(args));
        if (!arguments.contains("--out")) {
            arguments.add("--out");
            arguments.add("data/compiled");
        }
        if (!arguments.contains("--base-url")) {
            arguments.add("--base-url");
            arguments.add("https://master.hbr.quest/v1/");
        }
        // 未显式传入 --overrides-dir 且默认目录存在时，默认启用 data/overrides。
        if (!arguments.contains("--overrides-dir")
                && Files.isDirectory(Path.of("data/overrides"))) {
            arguments.add("--overrides-dir");
            arguments.add("data/overrides");
        }
        return new DataPipelineCli().execute(arguments.toArray(String[]::new), true);
    }
}
