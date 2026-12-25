package com.hbr.planner.pipeline;

import com.hbr.planner.dsl.ConditionEvaluationContext;
import com.hbr.planner.dsl.ConditionEvaluator;
import com.hbr.planner.dsl.ConditionExpr;
import com.hbr.planner.model.ir.AuditReportIr;
import com.hbr.planner.pipeline.compile.CompilationResult;
import com.hbr.planner.pipeline.compile.MasterDataCompiler;
import com.hbr.planner.pipeline.fetch.MasterDataFetcher;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Phase 0 stub of the offline data compilation CLI.
 *
 * <p>Only flag parsing and a DSL smoke evaluation are wired up; real fetch / audit / compile stages
 * are added in later phases.
 */
public final class DataPipelineCli {

    public static final String DRY_RUN_FLAG = "--dry-run";
    private static final String DEFAULT_BASE_URL = "https://master.hbr.quest/v1/";
    /** 未显式传入 --overrides-dir 时默认启用的覆写目录。 */
    private static final String DEFAULT_OVERRIDES_DIR = "data/overrides";

    private static final String SMOKE_FUNCTION = "PipelineSmoke";

    public DataPipelineCli() {
    }

    public static void main(String[] args) {
        PipelineSummary summary = new DataPipelineCli().execute(args);
        System.out.println("dryRun=" + summary.dryRun()
                + ", unmappedSkillTypes=" + summary.unmappedSkillTypes()
                + ", unknownDslSymbols=" + summary.unknownDslSymbols());
    }

    /**
     * Parses the supported flags, performs a DSL smoke check and returns the run summary.
     *
     * @throws IllegalArgumentException if an unsupported argument is supplied
     */
    public PipelineSummary execute(String[] args) {
        return execute(args, false);
    }

    PipelineSummary execute(String[] args, boolean forceCompile) {
        boolean dryRun = false;
        boolean offline = false;
        boolean refresh = false;
        boolean failOnGate = false;
        boolean compileMode = forceCompile;
        String rawDirValue = "data/raw";
        String outValue = "data/compiled";
        String overridesValue = null;
        String baseUrl = DEFAULT_BASE_URL;
        if (args != null) {
            for (int index = 0; index < args.length; index++) {
                String arg = args[index];
                if (DRY_RUN_FLAG.equals(arg)) {
                    dryRun = true;
                } else if ("--offline".equals(arg)) {
                    offline = true;
                    compileMode = true;
                } else if ("--refresh".equals(arg)) {
                    refresh = true;
                    compileMode = true;
                } else if ("--fail-on-gate".equals(arg)) {
                    failOnGate = true;
                    compileMode = true;
                } else if ("--raw-dir".equals(arg)) {
                    rawDirValue = value(args, ++index, arg);
                    compileMode = true;
                } else if ("--out".equals(arg)) {
                    outValue = value(args, ++index, arg);
                    compileMode = true;
                } else if ("--base-url".equals(arg)) {
                    baseUrl = value(args, ++index, arg);
                    compileMode = true;
                } else if ("--overrides-dir".equals(arg)) {
                    overridesValue = value(args, ++index, arg);
                    compileMode = true;
                } else {
                    throw new IllegalArgumentException("unsupported argument: " + arg);
                }
            }
        }

        if (compileMode) {
            return compile(dryRun, offline, refresh, failOnGate,
                    Path.of(rawDirValue), Path.of(outValue),
                    resolveOverridesDir(overridesValue, Path.of(DEFAULT_OVERRIDES_DIR)),
                    URI.create(baseUrl));
        }
        int unknownDslSymbols = runDslSmokeCheck() ? 0 : 1;
        return new PipelineSummary(dryRun, 0, unknownDslSymbols);
    }

    /**
     * 解析覆写目录：显式传参优先，未传参时仅在默认目录确实存在时启用。
     *
     * @param overridesValue --overrides-dir 参数值，未传参时为 null
     * @param defaultDir 默认覆写目录
     * @return 生效的覆写目录；均不满足时返回 null
     */
    static Path resolveOverridesDir(String overridesValue, Path defaultDir) {
        if (overridesValue != null) {
            return Path.of(overridesValue);
        }
        if (defaultDir != null && Files.isDirectory(defaultDir)) {
            return defaultDir;
        }
        return null;
    }

    private PipelineSummary compile(boolean dryRun, boolean offline, boolean refresh,
            boolean failOnGate, Path rawDir, Path outDir, Path overridesDir, URI baseUri) {
        try {
            if (!offline) {
                new MasterDataFetcher(baseUri, rawDir, false, refresh).fetchAll();
            }
            CompilationResult result = new MasterDataCompiler()
                    .compile(rawDir, dryRun ? null : outDir, overridesDir, false);
            AuditReportIr audit = result.masterData().auditReport();
            if (failOnGate && !audit.gatePassed()) {
                throw new IllegalStateException("语料门禁未通过: " + audit);
            }
            return new PipelineSummary(dryRun, audit.unmappedSkillTypes().size(),
                    audit.unknownDslSymbols().size());
        } catch (IOException error) {
            throw new IllegalStateException("数据管线执行失败", error);
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("数据拉取被中断", error);
        }
    }

    private static String value(String[] args, int index, String option) {
        if (index >= args.length || args[index].startsWith("--")) {
            throw new IllegalArgumentException("参数缺少值: " + option);
        }
        return args[index];
    }

    private boolean runDslSmokeCheck() {
        ConditionEvaluationContext context =
                (name, arguments) -> SMOKE_FUNCTION.equals(name) && arguments.isEmpty();
        ConditionEvaluator evaluator = new ConditionEvaluator(context);
        ConditionExpr expr = new ConditionExpr.And(
                new ConditionExpr.Not(new ConditionExpr.Literal(false)),
                new ConditionExpr.FunctionCall(SMOKE_FUNCTION, List.of()));
        return evaluator.evaluate(expr);
    }
}
