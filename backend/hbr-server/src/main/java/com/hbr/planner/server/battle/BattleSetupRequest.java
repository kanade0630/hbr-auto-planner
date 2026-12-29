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
        List<String> ruleLabels,
        SynchroSetupRequest synchro) {

    /** 兼容旧版 7 参构造器，默认不指定协战初始配置。 */
    public BattleSetupRequest(
            BattleMode mode,
            Integer maxTurns,
            List<PartyMemberRequest> party,
            EnemySetupRequest enemy,
            Integer scoreAttackId,
            List<Integer> ruleIds,
            List<String> ruleLabels) {
        this(mode, maxTurns, party, enemy, scoreAttackId, ruleIds, ruleLabels, null);
    }
}
