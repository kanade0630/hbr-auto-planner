package com.hbr.planner.server.web;

import com.hbr.planner.server.battle.BattleContextAssembler;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 队伍面板偏向值与可用技能查询接口。 */
@RestController
@RequestMapping("/api/v1/calc")
public class CalcController {

    private final BattleContextAssembler assembler;

    public CalcController(BattleContextAssembler assembler) {
        this.assembler = assembler;
    }

    @PostMapping("/stats")
    public CalcStatsResponse stats(@RequestBody CalcStatsRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("请求不能为空");
        }
        List<MemberStatResponse> members = assembler.assembleMembersForCalc(request.party()).stream()
                .map(assembled -> new MemberStatResponse(
                        assembled.member().index(),
                        assembled.member().characterLabel(),
                        assembled.member().styleId(),
                        assembled.finalStats(),
                        assembled.finalDp(),
                        assembled.finalHp(),
                        assembled.biases(),
                        assembled.availableSkills(),
                        assembled.resonanceLabel(),
                        assembled.availableMasterPassives(),
                        assembled.availableLatentAbilities(),
                        assembled.roleAbility(),
                        assembled.hasDamageLimiterOrb()))
                .toList();
        return new CalcStatsResponse(members);
    }
}
