package com.hbr.planner.solver;

/**
 * 接收搜索进度通知的监听器。
 */
@FunctionalInterface
public interface SolveProgressListener {

    void onProgress(SolveProgress progress);
}
