package com.hbr.planner.server.web;

import com.hbr.planner.server.battle.BattleContextAssembler;
import java.util.List;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** 队伍白值计算接口。 */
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
        List<MemberStatResponse> members = assembler.assembleMembers(request.party()).stream()
                .map(assembled -> new MemberStatResponse(
                        assembled.member().index(),
                        assembled.member().characterLabel(),
                        assembled.member().styleId(),
                        assembled.statResult().computedStats(),
                        assembled.statResult().finalStats(),
                        assembled.statResult().computedResources().dp(),
                        assembled.statResult().computedResources().hp(),
                        assembled.statResult().finalResources().dp(),
                        assembled.statResult().finalResources().hp(),
                        assembled.statResult().biasStats(),
                        assembled.availableSkills()))
                .toList();
        return new CalcStatsResponse(members);
    }
}
