package com.hbr.planner.server.solve;

/** 提交求解任务后的响应。 */
public record SolveSubmitResponse(String jobId, SolveJobStatus status) {
}
