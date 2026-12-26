package com.hbr.planner.server.battle;

import com.hbr.planner.model.BattleMode;
import java.util.List;

/** 战斗上下文装配请求。 */
public record BattleSetupRequest(
        BattleMode mode,
        Integer maxTurns,
        List<PartyMemberRequest> party,
        EnemySetupRequest enemy,
        Integer scoreAttackId,
        List<Integer> ruleIds,
        List<String> ruleLabels) {
}
