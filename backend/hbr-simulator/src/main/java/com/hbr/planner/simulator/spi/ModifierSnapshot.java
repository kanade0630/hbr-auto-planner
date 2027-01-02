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
        String zone,
        double mindEyeBonus,
        double chargeBonus,
        double zoneMultiplier,
        String zoneElement,
        double takenDamageLimit,
        List<DebuffSkillInput> fragiles,
        double enemyWhiteDebuff,
        double superBreakBonus,
        double superDownBonus,
        double outgoingDamageMultiplier,
        double enemyDrResist) {

    public ModifierSnapshot {
        buffs = List.copyOf(buffs == null ? List.of() : buffs);
        debuffs = List.copyOf(debuffs == null ? List.of() : debuffs);
        weaknesses = List.copyOf(weaknesses == null ? List.of() : weaknesses);
        fragiles = List.copyOf(fragiles == null ? List.of() : fragiles);
        critDamage = critDamage == null ? CritDamageConfig.DEFAULT : critDamage;
        zone = (zone == null || zone.isBlank()) ? BattleDslState.NO_ZONE : zone;
        zoneMultiplier = zoneMultiplier <= 0.0 ? 1.0 : zoneMultiplier;
        zoneElement = zoneElement == null ? "" : zoneElement;
        takenDamageLimit = (!Double.isFinite(takenDamageLimit) || takenDamageLimit <= 0.0)
                ? 0.0
                : takenDamageLimit;
        enemyWhiteDebuff = (!Double.isFinite(enemyWhiteDebuff) || enemyWhiteDebuff <= 0.0)
                ? 0.0
                : enemyWhiteDebuff;
        superBreakBonus = (!Double.isFinite(superBreakBonus) || superBreakBonus <= 0.0)
                ? 0.0
                : superBreakBonus;
        superDownBonus = (!Double.isFinite(superDownBonus) || superDownBonus <= 0.0)
                ? 0.0
                : superDownBonus;
        outgoingDamageMultiplier = (!Double.isFinite(outgoingDamageMultiplier) || outgoingDamageMultiplier < 0.0)
                ? 1.0
                : outgoingDamageMultiplier;
        enemyDrResist = (!Double.isFinite(enemyDrResist) || enemyDrResist <= 0.0)
                ? 0.0
                : Math.min(1.0, enemyDrResist);
    }

    /** 兼容既有 30 参数构造器，敌人破坏率耐性默认为 0.0。 */
    public ModifierSnapshot(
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
            String zone,
            double mindEyeBonus,
            double chargeBonus,
            double zoneMultiplier,
            String zoneElement,
            double takenDamageLimit,
            List<DebuffSkillInput> fragiles,
            double enemyWhiteDebuff,
            double superBreakBonus,
            double superDownBonus,
            double outgoingDamageMultiplier) {
        this(
                buffs,
                passiveAtk,
                debuffs,
                passiveDef,
                weaknesses,
                critDamage,
                forceCrit,
                critRateBonus,
                superChain,
                bigChain,
                midChain,
                smallChain,
                mindEye,
                charged,
                breakRateBonus,
                tokenMultiplier,
                specialMultiplier,
                whiteBonus,
                odRiseBonus,
                zone,
                mindEyeBonus,
                chargeBonus,
                zoneMultiplier,
                zoneElement,
                takenDamageLimit,
                fragiles,
                enemyWhiteDebuff,
                superBreakBonus,
                superDownBonus,
                outgoingDamageMultiplier,
                0.0);
    }

    /** 兼容既有 29 参数构造器，敌方加防/我方减攻乘数默认为 1.0。 */
    public ModifierSnapshot(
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
            String zone,
            double mindEyeBonus,
            double chargeBonus,
            double zoneMultiplier,
            String zoneElement,
            double takenDamageLimit,
            List<DebuffSkillInput> fragiles,
            double enemyWhiteDebuff,
            double superBreakBonus,
            double superDownBonus) {
        this(
                buffs,
                passiveAtk,
                debuffs,
                passiveDef,
                weaknesses,
                critDamage,
                forceCrit,
                critRateBonus,
                superChain,
                bigChain,
                midChain,
                smallChain,
                mindEye,
                charged,
                breakRateBonus,
                tokenMultiplier,
                specialMultiplier,
                whiteBonus,
                odRiseBonus,
                zone,
                mindEyeBonus,
                chargeBonus,
                zoneMultiplier,
                zoneElement,
                takenDamageLimit,
                fragiles,
                enemyWhiteDebuff,
                superBreakBonus,
                superDownBonus,
                1.0);
    }

    /** 兼容既有 26 参数构造器，敌方白值减益与强击破/超倒下上限加成默认为 0.0。 */
    public ModifierSnapshot(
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
            String zone,
            double mindEyeBonus,
            double chargeBonus,
            double zoneMultiplier,
            String zoneElement,
            double takenDamageLimit,
            List<DebuffSkillInput> fragiles) {
        this(
                buffs,
                passiveAtk,
                debuffs,
                passiveDef,
                weaknesses,
                critDamage,
                forceCrit,
                critRateBonus,
                superChain,
                bigChain,
                midChain,
                smallChain,
                mindEye,
                charged,
                breakRateBonus,
                tokenMultiplier,
                specialMultiplier,
                whiteBonus,
                odRiseBonus,
                zone,
                mindEyeBonus,
                chargeBonus,
                zoneMultiplier,
                zoneElement,
                takenDamageLimit,
                fragiles,
                0.0,
                0.0,
                0.0);
    }

    /** 兼容既有 25 参数构造器，脆弱列表默认为空。 */
    public ModifierSnapshot(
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
            String zone,
            double mindEyeBonus,
            double chargeBonus,
            double zoneMultiplier,
            String zoneElement,
            double takenDamageLimit) {
        this(
                buffs,
                passiveAtk,
                debuffs,
                passiveDef,
                weaknesses,
                critDamage,
                forceCrit,
                critRateBonus,
                superChain,
                bigChain,
                midChain,
                smallChain,
                mindEye,
                charged,
                breakRateBonus,
                tokenMultiplier,
                specialMultiplier,
                whiteBonus,
                odRiseBonus,
                zone,
                mindEyeBonus,
                chargeBonus,
                zoneMultiplier,
                zoneElement,
                takenDamageLimit,
                List.of());
    }

    /** 兼容既有 24 参数构造器，承伤上限默认取 0.0（表示无上限）。 */
    public ModifierSnapshot(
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
            String zone,
            double mindEyeBonus,
            double chargeBonus,
            double zoneMultiplier,
            String zoneElement) {
        this(
                buffs,
                passiveAtk,
                debuffs,
                passiveDef,
                weaknesses,
                critDamage,
                forceCrit,
                critRateBonus,
                superChain,
                bigChain,
                midChain,
                smallChain,
                mindEye,
                charged,
                breakRateBonus,
                tokenMultiplier,
                specialMultiplier,
                whiteBonus,
                odRiseBonus,
                zone,
                mindEyeBonus,
                chargeBonus,
                zoneMultiplier,
                zoneElement,
                0.0);
    }

    /** 兼容既有 20 参数构造器。 */
    public ModifierSnapshot(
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
        this(
                buffs,
                passiveAtk,
                debuffs,
                passiveDef,
                weaknesses,
                critDamage,
                forceCrit,
                critRateBonus,
                superChain,
                bigChain,
                midChain,
                smallChain,
                mindEye,
                charged,
                breakRateBonus,
                tokenMultiplier,
                specialMultiplier,
                whiteBonus,
                odRiseBonus,
                zone,
                0.0,
                0.0,
                1.0,
                "");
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
                BattleDslState.NO_ZONE,
                0.0,
                0.0,
                1.0,
                "",
                0.0,
                List.of(),
                0.0,
                0.0,
                0.0,
                1.0);
    }
}
