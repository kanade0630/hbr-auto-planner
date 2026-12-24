package com.hbr.planner.pipeline;

import com.hbr.planner.dsl.ConditionEvaluationContext;
import com.hbr.planner.dsl.ConditionEvaluator;
import com.hbr.planner.dsl.ConditionExpr;
import java.util.List;

/**
 * Phase 0 stub of the offline data compilation CLI.
 *
 * <p>Only flag parsing and a DSL smoke evaluation are wired up; real fetch / audit / compile stages
 * are added in later phases.
 */
public final class DataPipelineCli {

    public static final String DRY_RUN_FLAG = "--dry-run";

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
        boolean dryRun = false;
        if (args != null) {
            for (String arg : args) {
                if (DRY_RUN_FLAG.equals(arg)) {
                    dryRun = true;
                } else {
                    throw new IllegalArgumentException("unsupported argument: " + arg);
                }
            }
        }

        int unknownDslSymbols = runDslSmokeCheck() ? 0 : 1;
        return new PipelineSummary(dryRun, 0, unknownDslSymbols);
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
