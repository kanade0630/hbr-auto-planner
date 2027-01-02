package com.hbr.planner.server.battle;

import com.hbr.planner.model.BattleMode;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.ProbabilisticMode;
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
        IncomingDamageMode incomingDamageMode,
        ProbabilisticMode probabilisticMode,
        ElementTranscendenceSetupRequest elementTranscendence) {

    /** 兼容旧版 10 参构造器，默认不显式覆盖元素超越量表（按队伍被动自动探测）。 */
    public BattleSetupRequest(
            BattleMode mode,
            Integer maxTurns,
            List<PartyMemberRequest> party,
            EnemySetupRequest enemy,
            Integer scoreAttackId,
            List<Integer> ruleIds,
            List<String> ruleLabels,
            SynchroSetupRequest synchro,
            IncomingDamageMode incomingDamageMode,
            ProbabilisticMode probabilisticMode) {
        this(mode, maxTurns, party, enemy, scoreAttackId, ruleIds, ruleLabels, synchro,
                incomingDamageMode, probabilisticMode, null);
    }

    /** 兼容旧版 7 参构造器，默认不指定协战初始配置、按均伤口径结算承伤并按悲观口径求值概率条件。 */
    public BattleSetupRequest(
            BattleMode mode,
            Integer maxTurns,
            List<PartyMemberRequest> party,
            EnemySetupRequest enemy,
            Integer scoreAttackId,
            List<Integer> ruleIds,
            List<String> ruleLabels) {
        this(mode, maxTurns, party, enemy, scoreAttackId, ruleIds, ruleLabels, null, null, null);
    }

    /** 兼容旧版 8 参构造器，默认按均伤口径结算我方受击伤害并按悲观口径求值概率条件。 */
    public BattleSetupRequest(
            BattleMode mode,
            Integer maxTurns,
            List<PartyMemberRequest> party,
            EnemySetupRequest enemy,
            Integer scoreAttackId,
            List<Integer> ruleIds,
            List<String> ruleLabels,
            SynchroSetupRequest synchro) {
        this(mode, maxTurns, party, enemy, scoreAttackId, ruleIds, ruleLabels, synchro, null, null);
    }

    /** 兼容旧版 9 参构造器，概率条件默认按悲观口径求值。 */
    public BattleSetupRequest(
            BattleMode mode,
            Integer maxTurns,
            List<PartyMemberRequest> party,
            EnemySetupRequest enemy,
            Integer scoreAttackId,
            List<Integer> ruleIds,
            List<String> ruleLabels,
            SynchroSetupRequest synchro,
            IncomingDamageMode incomingDamageMode) {
        this(mode, maxTurns, party, enemy, scoreAttackId, ruleIds, ruleLabels, synchro,
                incomingDamageMode, null);
    }
}
