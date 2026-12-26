package com.hbr.planner.server.web;

/** 状态条目快照。 */
public record StatusEntrySnapshot(
        int id,
        double value,
        int remaining,
        int owner,
        int target,
        boolean passive,
        int exitCond) {
}
