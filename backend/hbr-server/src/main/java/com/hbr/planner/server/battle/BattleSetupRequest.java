package com.hbr.planner.server.battle;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.simulator.IncomingDamageMode;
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
        SynchroSetupRequest synchro,
        IncomingDamageMode incomingDamageMode) {

    /** 兼容旧版 7 参构造器，默认不指定协战初始配置且按均伤口径结算承伤。 */
    public BattleSetupRequest(
            BattleMode mode,
            Integer maxTurns,
            List<PartyMemberRequest> party,
            EnemySetupRequest enemy,
            Integer scoreAttackId,
            List<Integer> ruleIds,
            List<String> ruleLabels) {
        this(mode, maxTurns, party, enemy, scoreAttackId, ruleIds, ruleLabels, null, null);
    }

    /** 兼容旧版 8 参构造器，默认按均伤口径结算我方受击伤害。 */
    public BattleSetupRequest(
            BattleMode mode,
            Integer maxTurns,
            List<PartyMemberRequest> party,
            EnemySetupRequest enemy,
            Integer scoreAttackId,
            List<Integer> ruleIds,
            List<String> ruleLabels,
            SynchroSetupRequest synchro) {
        this(mode, maxTurns, party, enemy, scoreAttackId, ruleIds, ruleLabels, synchro, null);
    }
}
