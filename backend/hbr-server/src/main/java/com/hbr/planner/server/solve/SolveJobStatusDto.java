package com.hbr.planner.server.solve;

import java.time.Instant;

/** 求解任务完整状态快照。 */
public record SolveJobStatusDto(
        String jobId,
        SolveJobStatus status,
        SolveProgressDto progress,
        SolveResultDto result,
        String error,
        Instant createdAt,
        Instant updatedAt,
        Instant completedAt) {
}
