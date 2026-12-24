package com.hbr.planner.pipeline;

/**
 * Result summary of one data pipeline run.
 *
 * <p>The counters are the CI gate inputs: a release build requires both of them to be zero.
 */
public record PipelineSummary(boolean dryRun, int unmappedSkillTypes, int unknownDslSymbols) {

    /**
     * Returns {@code true} when the run satisfies the "0 unmapped / 0 unknown DSL symbol" CI gate.
     */
    public boolean gatePassed() {
        return unmappedSkillTypes == 0 && unknownDslSymbols == 0;
    }
}
