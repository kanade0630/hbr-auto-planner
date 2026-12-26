package com.hbr.planner.server.solve;

/** 异步求解任务状态。 */
public enum SolveJobStatus {
    PENDING,
    RUNNING,
    CANCELLING,
    COMPLETED,
    CANCELLED,
    FAILED;

    /** 判断任务是否已经结束。 */
    public boolean isTerminal() {
        return this == COMPLETED || this == CANCELLED || this == FAILED;
    }
}
