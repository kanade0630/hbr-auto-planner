package com.hbr.planner.server.battle;

/**
 * 元素超越量表显式配置请求。
 *
 * @param element      生效元素（Fire/Ice/Thunder/Light/Dark）；为空白时回退为按队伍被动自动探测
 * @param initialGauge 初始超越量表进度（0 ~ 100）
 */
public record ElementTranscendenceSetupRequest(String element, Double initialGauge) {
}
