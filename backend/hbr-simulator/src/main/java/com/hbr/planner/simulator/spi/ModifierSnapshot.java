package com.hbr.planner.simulator.spi;

import com.hbr.planner.core.damage.BuffSkillInput;
import com.hbr.planner.core.damage.CritDamageConfig;
import com.hbr.planner.core.damage.DebuffSkillInput;
import com.hbr.planner.dsl.BattleDslState;
import java.util.List;

/**
 * 伤害结算前的修正量快照。
 *
 * <p>所有百分比字段均使用“百分点”单位，例如 {@code 15.0} 表示 {@code +15%}；
 * 该约定与 {@code hbr-core} 的增益、减益及暴击配置保持一致。</p>
 */
public record ModifierSnapshot(
        List<BuffSkillInput> buffs,
        double passiveAtk,
        List<DebuffSkillInput> debuffs,
        double passiveDef,
        List<DebuffSkillInput> weaknesses,
        CritDamageConfig critDamage,
        boolean forceCrit,
        double critRateBonus,
        int superChain,
        int bigChain,
        int midChain,
        int smallChain,
        boolean mindEye,
        boolean charged,
        double breakRateBonus,
        double tokenMultiplier,
        double specialMultiplier,
        double whiteBonus,
        double odRiseBonus,
        String zone) {

    public ModifierSnapshot {
        buffs = List.copyOf(buffs == null ? List.of() : buffs);
        debuffs = List.copyOf(debuffs == null ? List.of() : debuffs);
        weaknesses = List.copyOf(weaknesses == null ? List.of() : weaknesses);
        critDamage = critDamage == null ? CritDamageConfig.DEFAULT : critDamage;
        zone = (zone == null || zone.isBlank()) ? BattleDslState.NO_ZONE : zone;
    }

    /** 返回无任何修正的默认快照。 */
    public static ModifierSnapshot empty() {
        return new ModifierSnapshot(
                List.of(),
                0.0,
                List.of(),
                0.0,
                List.of(),
                CritDamageConfig.DEFAULT,
                false,
                0.0,
                0,
                0,
                0,
                0,
                false,
                false,
                0.0,
                1.0,
                1.0,
                0.0,
                0.0,
                BattleDslState.NO_ZONE);
    }
}
