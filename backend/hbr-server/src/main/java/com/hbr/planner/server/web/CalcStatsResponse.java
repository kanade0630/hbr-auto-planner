package com.hbr.planner.server.web;

import java.util.List;

/** 白值计算响应。 */
public record CalcStatsResponse(List<MemberStatResponse> members) {
}
