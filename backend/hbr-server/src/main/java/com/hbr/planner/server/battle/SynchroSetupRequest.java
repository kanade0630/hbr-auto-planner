package com.hbr.planner.server.battle;

/** 协战（Synchro）初始配置请求。 */
public record SynchroSetupRequest(String team, Double initialGauge) {
}
