package com.hbr.planner.server.web;

import com.hbr.planner.server.battle.PartyMemberRequest;
import java.util.List;

/** 白值计算请求。 */
public record CalcStatsRequest(List<PartyMemberRequest> party) {
}
