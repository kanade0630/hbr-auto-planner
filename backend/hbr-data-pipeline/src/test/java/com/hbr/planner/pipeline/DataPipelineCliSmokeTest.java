package com.hbr.planner.pipeline;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class DataPipelineCliSmokeTest {

    private final DataPipelineCli cli = new DataPipelineCli();

    @Test
    void executeWithDefaultArgsRunsSmokeCheck() {
        PipelineSummary summary = cli.execute(new String[0]);

        assertFalse(summary.dryRun());
        assertEquals(0, summary.unmappedSkillTypes());
        assertEquals(0, summary.unknownDslSymbols());
        assertTrue(summary.gatePassed());
    }

    @Test
    void executeWithNullArgsRunsSmokeCheck() {
        PipelineSummary summary = cli.execute(null);

        assertFalse(summary.dryRun());
        assertTrue(summary.gatePassed());
    }

    @Test
    void executeSupportsDryRunFlag() {
        PipelineSummary summary = cli.execute(new String[] {"--dry-run"});

        assertTrue(summary.dryRun());
        assertEquals(0, summary.unmappedSkillTypes());
        assertEquals(0, summary.unknownDslSymbols());
    }

    @Test
    void executeRejectsUnknownArgument() {
        assertThrows(IllegalArgumentException.class, () -> cli.execute(new String[] {"--unknown"}));
    }
}
