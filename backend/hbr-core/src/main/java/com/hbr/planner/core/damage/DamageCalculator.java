package com.hbr.planner.core.damage;

import com.hbr.planner.core.BattleMath;
import com.hbr.planner.model.BattleMode;
import java.util.ArrayList;
import java.util.List;

/**
 * Pure damage kernel: skill power, per-zone multipliers, multi-body aggregation and attenuation.
 *
 * <p>All formulas follow {@code 伤害计算逻辑.md}; the only intentional corrections over the legacy
 * calculator are the earring floor (delegated to {@link BattleMath#earringRate(int)}) and the
 * structured critical damage zone.
 */
public final class DamageCalculator {

    private static final String COMMAND_SKILL_NAME = "\u6307\u6325(\u522b\u6539)";

    private static final double SKILL_ORB_RATE = 0.02;

    private static final double SKILL_ORB_THRESHOLD_PER_LEVEL = 20.0;

    /** 属性差严格低于该阈值时攻击强制 Miss（伤害倍率归零）。 */
    public static final double FORCE_MISS_DELTA_THRESHOLD = -1000.0;

    private static final double SKILL_OVER_DIFF_RATE = 25.0 / 10000.0;

    private static final double BUFF_ORB_RATE = 0.04;

    private static final double BUFF_ORB_OFFSET = 300.0;

    private static final double BUFF_OVER_DIFF_RATE = 2.0 / 10000.0;

    private static final double DEBUFF_ORB_RATE = 0.02;

    private static final double DEBUFF_ORB_OFFSET = 100.0;

    private static final double DEBUFF_OVER_DIFF_RATE = 10.0 / 10000.0;

    private static final double HEAL_ORB_RATE = 0.06;

    private static final double HEAL_ORB_THRESHOLD_PER_LEVEL = 60.0;

    private static final double HEAL_OVER_DIFF_RATE = 5.0 / 10000.0;

    private static final double BUFF_ORB_THRESHOLD_PER_LEVEL = 60.0;

    private static final double DEBUFF_ORB_THRESHOLD_PER_LEVEL = 20.0;

    private static final double CRIT_RATE_ORB_RATE = 0.02;

    private static final double CRIT_RATE_ORB_THRESHOLD_PER_LEVEL = 60.0;

    private static final double EQUIP_FLAT_BONUS = 10.0;

    private DamageCalculator() {
    }

    /**
     * SP model: level-1 maximum power derived from the SP cost.
     *
     * @param sp      SP cost, must be finite and non-negative
     * @param isGroup whether the skill targets a group
     */
    public static double spModelMaxPower(double sp, boolean isGroup) {
        requireSp(sp);
        return 750.0 + (isGroup ? 45.0 : 60.0) * sp * sp;
    }

    /**
     * SP model: base difference derived from the SP cost.
     *
     * @param sp SP cost, must be finite and non-negative
     */
    public static double spModelBaseDiff(double sp) {
        requireSp(sp);
        return Math.ceil(105.0 + 3.0 * sp);
    }

    /**
     * Converts the four panel stats into the four attribute biases.
     *
     * @throws IllegalArgumentException if any stat is not finite
     */
    public static StatDeviations calcDeviations(double str, double dex, double intelligence, double luck) {
        DamageValidation.requireFinite(str, "str");
        DamageValidation.requireFinite(dex, "dex");
        DamageValidation.requireFinite(intelligence, "intelligence");
        DamageValidation.requireFinite(luck, "luck");
        return new StatDeviations(
                (2.0 * str + dex) / 3.0,
                (2.0 * dex + str) / 3.0,
                (2.0 * intelligence + luck) / 3.0,
                (2.0 * luck + intelligence) / 3.0);
    }

    /**
     * Computes the main skill power and its final multiplier.
     *
     * @throws IllegalArgumentException if {@code skill} is {@code null}
     */
    public static SkillPowerResult calcSkillPower(SkillInput skill) {
        DamageValidation.requireNonNull(skill, "skill");
        double maxPower = skill.maxPower();
        double minPower = maxPower / 2.0;
        double levelOffset = skill.skillLevel() - 1;
        double minPowerLv = minPower * (1.0 + 0.05 * levelOffset);
        double maxPowerLv = maxPower * (1.0 + 0.02 * levelOffset);

        double delta0 = skill.currentWeighted() + skill.whiteBonus() + (skill.isCrit() ? 50.0 : 0.0)
                - skill.enemyAttr();
        if (delta0 < FORCE_MISS_DELTA_THRESHOLD) {
            // 属性差严格小于 -1000 时强制 Miss，伤害倍率归零。
            return new SkillPowerResult(minPowerLv, maxPowerLv, delta0, delta0 - skill.baseDiff(),
                    0.0, 0.0, 0.0, 0.0, 0.0);
        }
        double deltaEff = delta0 - skill.baseDiff();

        double currentPower;
        if (deltaEff >= 0.0) {
            currentPower = maxPowerLv;
        } else if (delta0 >= 0.0 && delta0 < skill.baseDiff()) {
            currentPower = minPowerLv + (maxPowerLv - minPowerLv) * (delta0 / skill.baseDiff());
        } else if (delta0 >= -skill.baseDiff() && delta0 < 0.0) {
            currentPower = ((delta0 + skill.baseDiff()) / skill.baseDiff()) * minPowerLv;
        } else {
            currentPower = 0.0;
        }

        double orbThreshold = SKILL_ORB_THRESHOLD_PER_LEVEL * skill.orb();
        double orbSpan = skill.baseDiff() + orbThreshold;
        double orbPower;
        if (skill.orb() == 0) {
            orbPower = 0.0;
        } else if (deltaEff >= orbThreshold) {
            orbPower = SKILL_ORB_RATE * skill.orb() * maxPower;
        } else if (delta0 >= 0.0 && delta0 < orbSpan) {
            orbPower = SKILL_ORB_RATE * skill.orb()
                    * (minPower + (maxPower - minPower) * (delta0 / orbSpan));
        } else if (delta0 >= -orbSpan && delta0 < 0.0) {
            orbPower = SKILL_ORB_RATE * skill.orb() * minPower * ((delta0 + orbSpan) / orbSpan);
        } else {
            orbPower = 0.0;
        }

        double overDiffPower = deltaEff > 0.0 ? currentPower * SKILL_OVER_DIFF_RATE * deltaEff : 0.0;
        double skillPower = currentPower + orbPower + overDiffPower;
        double multiplier = Math.max(1.0, skillPower * skill.deviation() * skill.token() * skill.special());
        return new SkillPowerResult(minPowerLv, maxPowerLv, delta0, deltaEff, currentPower, orbPower, overDiffPower,
                skillPower, multiplier);
    }

    /**
     * 按指南第 03/04 节口径计算主动升攻（Buff）效果量。
     *
     * <p>包含等级线性插值（min 每级 +5%、max 每级 +2%）、升攻宝珠（每级 +4%、额外差值 +60）与超差增幅（+0.0002 * max）。
     * 指挥类 Buff 宝珠直接封顶且不享受超差增幅。</p>
     */
    public static double calcActiveBuffPower(
            double minPower,
            double maxPower,
            double border,
            double stat,
            double whiteBonus,
            int orb,
            int skillLevel,
            boolean isCommand) {
        double x = Math.max(0.0, stat + whiteBonus);
        int lv = Math.max(1, skillLevel);
        double minLv = minPower * (1.0 + 0.05 * (lv - 1));
        double maxLv = maxPower * (1.0 + 0.02 * (lv - 1));
        double base = (border <= 0.0 || x >= border)
                ? maxLv
                : minLv + (maxLv - minLv) * (x / border);
        double orbPower = 0.0;
        if (orb > 0) {
            double orbSpan = border + BUFF_ORB_THRESHOLD_PER_LEVEL * orb;
            double orbRatio = (isCommand || orbSpan <= 0.0 || x >= orbSpan) ? 1.0 : x / orbSpan;
            orbPower = BUFF_ORB_RATE * orb * (minPower + (maxPower - minPower) * orbRatio);
        }
        double overDiff = (!isCommand && border > 0.0 && x > border)
                ? (x - border) * (1.0 + 0.02 * (lv - 1)) * maxPower * BUFF_OVER_DIFF_RATE
                : 0.0;
        return base + orbPower + overDiff;
    }

    /**
     * 按指南第 03/04 节口径计算主动减益（Debuff）效果量。
     *
     * <p>包含等级线性插值（min 每级 +5%、max 每级 +2%）、减益宝珠（每级 +2%、额外差值 +20）与超差增幅（+0.0010 * max）。
     * 当属性差 {@code delta <= 0} 时保底取等级缩放后的 {@code min}。</p>
     */
    public static double calcActiveDebuffPower(
            double minPower,
            double maxPower,
            double border,
            double stat,
            double whiteBonus,
            double enemyAttr,
            int orb,
            int skillLevel) {
        double delta = (stat + whiteBonus) - enemyAttr;
        int lv = Math.max(1, skillLevel);
        double minLv = minPower * (1.0 + 0.05 * (lv - 1));
        double maxLv = maxPower * (1.0 + 0.02 * (lv - 1));
        double base;
        if (delta <= 0.0) {
            base = minLv;
        } else if (border > 0.0 && delta < border) {
            base = minLv + (maxLv - minLv) * (delta / border);
        } else {
            base = maxLv;
        }
        double orbPower = 0.0;
        if (orb > 0) {
            double orbSpan = border + DEBUFF_ORB_THRESHOLD_PER_LEVEL * orb;
            double orbRatio = delta <= 0.0
                    ? 0.0
                    : (orbSpan <= 0.0 || delta >= orbSpan ? 1.0 : delta / orbSpan);
            orbPower = DEBUFF_ORB_RATE * orb * (minPower + (maxPower - minPower) * orbRatio);
        }
        double overDiff = (border > 0.0 && delta > border)
                ? (delta - border) * (1.0 + 0.02 * (lv - 1)) * maxPower * DEBUFF_OVER_DIFF_RATE
                : 0.0;
        return base + orbPower + overDiff;
    }

    /**
     * 按指南第 03/04 节口径计算主动回复效果量。
     *
     * <p>包含等级线性插值、回复宝珠（每级 +6%、额外差值 +60）与 DP 回复超差增幅（+0.0005 * max）。</p>
     */
    public static double calcActiveHealPower(
            double minPower,
            double maxPower,
            double border,
            double stat,
            double whiteBonus,
            int orb,
            int skillLevel) {
        double x = Math.max(0.0, stat + whiteBonus);
        int lv = Math.max(1, skillLevel);
        double minLv = minPower * (1.0 + 0.05 * (lv - 1));
        double maxLv = maxPower * (1.0 + 0.02 * (lv - 1));
        double base = (border <= 0.0 || x >= border)
                ? maxLv
                : minLv + (maxLv - minLv) * (x / border);
        double orbPower = 0.0;
        if (orb > 0) {
            double orbSpan = border + HEAL_ORB_THRESHOLD_PER_LEVEL * orb;
            double orbRatio = (orbSpan <= 0.0 || x >= orbSpan) ? 1.0 : x / orbSpan;
            orbPower = HEAL_ORB_RATE * orb * (minPower + (maxPower - minPower) * orbRatio);
        }
        double overDiff = (border > 0.0 && x > border)
                ? (x - border) * (1.0 + 0.02 * (lv - 1)) * maxPower * HEAL_OVER_DIFF_RATE
                : 0.0;
        return base + orbPower + overDiff;
    }

    /**
     * 按指南第 03/04 节口径计算主动暴击率提升效果量。
     *
     * <p>包含等级线性插值与暴击率宝珠（每级 +2%、额外差值 +60），无超差增幅。</p>
     */
    public static double calcActiveCritRatePower(
            double minPower,
            double maxPower,
            double border,
            double stat,
            double whiteBonus,
            int orb,
            int skillLevel) {
        double x = Math.max(0.0, stat + whiteBonus);
        int lv = Math.max(1, skillLevel);
        double minLv = minPower * (1.0 + 0.05 * (lv - 1));
        double maxLv = maxPower * (1.0 + 0.02 * (lv - 1));
        double base = (border <= 0.0 || x >= border)
                ? maxLv
                : minLv + (maxLv - minLv) * (x / border);
        double orbPower = 0.0;
        if (orb > 0) {
            double orbSpan = border + CRIT_RATE_ORB_THRESHOLD_PER_LEVEL * orb;
            double orbRatio = (orbSpan <= 0.0 || x >= orbSpan) ? 1.0 : x / orbSpan;
            orbPower = CRIT_RATE_ORB_RATE * orb * (minPower + (maxPower - minPower) * orbRatio);
        }
        return base + orbPower;
    }

    /**
     * Computes one active attack-buff row.
     *
     * @throws IllegalArgumentException if {@code buff} is {@code null}
     */
    public static BuffPowerDetail calcBuffPowerDetail(BuffSkillInput buff) {
        DamageValidation.requireNonNull(buff, "buff");
        double mergedAttr = buff.currentAttr() + buff.moraleFighting();
        double levelScale = 0.98 + 0.02 * buff.skillLevel();
        double rowMultiplier = (buff.passive() == 0.0 ? 1.0 : buff.passive()) * buff.layers();
        boolean command = buff.isCommand() || COMMAND_SKILL_NAME.equals(buff.name());

        double basePower;
        if (mergedAttr <= 0.0 || mergedAttr > buff.border() || buff.border() == 0.0) {
            basePower = buff.maxPower() * levelScale;
        } else {
            basePower = (mergedAttr / buff.border()) * buff.maxPower() * levelScale;
        }

        double orbPower;
        if (command) {
            orbPower = BUFF_ORB_RATE * buff.orb() * buff.maxPower();
        } else if (mergedAttr > 0.0 && (mergedAttr - BUFF_ORB_OFFSET) <= buff.border()) {
            orbPower = (mergedAttr / (buff.border() + BUFF_ORB_OFFSET)) * BUFF_ORB_RATE * buff.orb()
                    * buff.maxPower();
        } else {
            orbPower = BUFF_ORB_RATE * buff.orb() * buff.maxPower();
        }

        double overDiffPower = 0.0;
        if (!command && mergedAttr > buff.border()) {
            overDiffPower = (mergedAttr - buff.border()) * levelScale * buff.maxPower() * BUFF_OVER_DIFF_RATE;
        }

        double finalPower = (basePower + orbPower + overDiffPower) * rowMultiplier;
        return new BuffPowerDetail(basePower, orbPower, overDiffPower, rowMultiplier, finalPower);
    }

    /**
     * Sums the final power of every active attack-buff row.
     *
     * @throws IllegalArgumentException if the list or any row is {@code null}
     */
    public static double calcBuffTotal(List<BuffSkillInput> buffs) {
        DamageValidation.requireNonNull(buffs, "buffs");
        double total = 0.0;
        // 直接累加 finalPower 标量，避免每行分配 BuffPowerDetail 记录与 List 迭代器；运算顺序与 calcBuffPowerDetail 完全一致。
        for (int i = 0; i < buffs.size(); i++) {
            total += calcBuffFinalPower(buffs.get(i));
        }
        return total;
    }

    private static double calcBuffFinalPower(BuffSkillInput buff) {
        DamageValidation.requireNonNull(buff, "buff");
        double mergedAttr = buff.currentAttr() + buff.moraleFighting();
        double levelScale = 0.98 + 0.02 * buff.skillLevel();
        double rowMultiplier = (buff.passive() == 0.0 ? 1.0 : buff.passive()) * buff.layers();
        boolean command = buff.isCommand() || COMMAND_SKILL_NAME.equals(buff.name());

        double basePower;
        if (mergedAttr <= 0.0 || mergedAttr > buff.border() || buff.border() == 0.0) {
            basePower = buff.maxPower() * levelScale;
        } else {
            basePower = (mergedAttr / buff.border()) * buff.maxPower() * levelScale;
        }

        double orbPower;
        if (command) {
            orbPower = BUFF_ORB_RATE * buff.orb() * buff.maxPower();
        } else if (mergedAttr > 0.0 && (mergedAttr - BUFF_ORB_OFFSET) <= buff.border()) {
            orbPower = (mergedAttr / (buff.border() + BUFF_ORB_OFFSET)) * BUFF_ORB_RATE * buff.orb()
                    * buff.maxPower();
        } else {
            orbPower = BUFF_ORB_RATE * buff.orb() * buff.maxPower();
        }

        double overDiffPower = 0.0;
        if (!command && mergedAttr > buff.border()) {
            overDiffPower = (mergedAttr - buff.border()) * levelScale * buff.maxPower() * BUFF_OVER_DIFF_RATE;
        }

        return (basePower + orbPower + overDiffPower) * rowMultiplier;
    }

    /**
     * Computes the equipment attack bonus in percent.
     *
     * @throws IllegalArgumentException if {@code equipment} is {@code null}
     */
    public static double calcEquipmentBonus(EquipmentConfig equipment) {
        DamageValidation.requireNonNull(equipment, "equipment");
        double bonus = 0.0;
        if (equipment.ring()) {
            bonus += EQUIP_FLAT_BONUS;
        }
        if (equipment.silverNecklace()) {
            bonus += EQUIP_FLAT_BONUS;
        }
        if (equipment.hpEarring()) {
            bonus += BattleMath.earringRate(equipment.hitCount()) * 100.0;
        }
        return bonus;
    }

    /**
     * Computes one active defence-down row.
     *
     * @throws IllegalArgumentException if {@code debuff} is {@code null} or {@code enemyAttr} is not finite
     */
    public static DebuffPowerDetail calcDebuffPowerDetail(DebuffSkillInput debuff, double enemyAttr) {
        DamageValidation.requireNonNull(debuff, "debuff");
        DamageValidation.requireFinite(enemyAttr, "enemyAttr");
        double mergedAttr = debuff.currentAttr() + debuff.moraleDebuffs();
        double delta = mergedAttr - enemyAttr;
        double minScale = 0.95 + 0.05 * debuff.skillLevel();
        double maxScale = 0.98 + 0.02 * debuff.skillLevel();
        double rowMultiplier = (debuff.passive() == 0.0 ? 1.0 : debuff.passive()) * debuff.layers();

        double basePower;
        if (delta <= 0.0) {
            basePower = debuff.minPower() * minScale;
        } else if (debuff.border() > 0.0 && delta <= debuff.border()) {
            basePower = debuff.minPower() * minScale
                    + (delta / debuff.border())
                            * (debuff.maxPower() * maxScale - debuff.minPower() * minScale);
        } else {
            basePower = debuff.maxPower() * maxScale;
        }

        double orbSpan = debuff.border() + DEBUFF_ORB_OFFSET;
        double orbPower;
        if (delta <= 0.0) {
            orbPower = DEBUFF_ORB_RATE * debuff.orb() * debuff.minPower();
        } else if (delta <= orbSpan) {
            orbPower = DEBUFF_ORB_RATE * debuff.orb()
                    * (debuff.minPower()
                            + (delta / orbSpan) * (debuff.maxPower() - debuff.minPower()));
        } else {
            orbPower = DEBUFF_ORB_RATE * debuff.orb() * debuff.maxPower();
        }

        double overDiffPower = 0.0;
        if (delta > debuff.border()) {
            overDiffPower = (delta - debuff.border()) * maxScale * debuff.maxPower() * DEBUFF_OVER_DIFF_RATE;
        }

        double finalPower = (basePower + orbPower + overDiffPower) * rowMultiplier;
        return new DebuffPowerDetail(basePower, orbPower, overDiffPower, rowMultiplier, finalPower);
    }

    /**
     * Sums the final power of every active defence-down row.
     *
     * @throws IllegalArgumentException if the list or any row is {@code null}, or {@code enemyAttr} is not finite
     */
    public static double calcDebuffTotal(List<DebuffSkillInput> debuffs, double enemyAttr) {
        DamageValidation.requireNonNull(debuffs, "debuffs");
        DamageValidation.requireFinite(enemyAttr, "enemyAttr");
        double total = 0.0;
        // 直接累加 finalPower 标量，避免每行分配 DebuffPowerDetail 记录与 List 迭代器；运算顺序与 calcDebuffPowerDetail 完全一致。
        for (int i = 0; i < debuffs.size(); i++) {
            total += calcDebuffFinalPower(debuffs.get(i), enemyAttr);
        }
        return total;
    }

    private static double calcDebuffFinalPower(DebuffSkillInput debuff, double enemyAttr) {
        DamageValidation.requireNonNull(debuff, "debuff");
        double mergedAttr = debuff.currentAttr() + debuff.moraleDebuffs();
        double delta = mergedAttr - enemyAttr;
        double minScale = 0.95 + 0.05 * debuff.skillLevel();
        double maxScale = 0.98 + 0.02 * debuff.skillLevel();
        double rowMultiplier = (debuff.passive() == 0.0 ? 1.0 : debuff.passive()) * debuff.layers();

        double basePower;
        if (delta <= 0.0) {
            basePower = debuff.minPower() * minScale;
        } else if (debuff.border() > 0.0 && delta <= debuff.border()) {
            basePower = debuff.minPower() * minScale
                    + (delta / debuff.border())
                            * (debuff.maxPower() * maxScale - debuff.minPower() * minScale);
        } else {
            basePower = debuff.maxPower() * maxScale;
        }

        double orbSpan = debuff.border() + DEBUFF_ORB_OFFSET;
        double orbPower;
        if (delta <= 0.0) {
            orbPower = DEBUFF_ORB_RATE * debuff.orb() * debuff.minPower();
        } else if (delta <= orbSpan) {
            orbPower = DEBUFF_ORB_RATE * debuff.orb()
                    * (debuff.minPower()
                            + (delta / orbSpan) * (debuff.maxPower() - debuff.minPower()));
        } else {
            orbPower = DEBUFF_ORB_RATE * debuff.orb() * debuff.maxPower();
        }

        double overDiffPower = 0.0;
        if (delta > debuff.border()) {
            overDiffPower = (delta - debuff.border()) * maxScale * debuff.maxPower() * DEBUFF_OVER_DIFF_RATE;
        }

        return (basePower + orbPower + overDiffPower) * rowMultiplier;
    }

    /**
     * Sums the final power of every weakness row; weakness rows reuse the defence-down formula.
     *
     * @throws IllegalArgumentException if the list or any row is {@code null}
     */
    public static double calcWeaknessTotal(List<DebuffSkillInput> weaknesses, double enemyAttr) {
        return calcDebuffTotal(weaknesses, enemyAttr);
    }

    /**
     * Combines the weapon weakness, the element weakness and the weakness skill total.
     *
     * @throws IllegalArgumentException if any argument is not finite
     */
    public static double calcWeaknessFactor(double weaponWeak, double elementWeak, double weaknessTotal) {
        DamageValidation.requireFinite(weaponWeak, "weaponWeak");
        DamageValidation.requireFinite(elementWeak, "elementWeak");
        DamageValidation.requireFinite(weaknessTotal, "weaknessTotal");
        return (weaponWeak + 1.0) * (elementWeak + weaknessTotal / 100.0 + 1.0);
    }

    /**
     * Critical damage in percent for the structured critical damage zone.
     *
     * @throws IllegalArgumentException if {@code config} is {@code null}
     */
    public static double calcCritDamage(boolean isCrit, CritDamageConfig config) {
        DamageValidation.requireNonNull(config, "config");
        return config.critDmgBase() + (isCrit ? config.critDmgBonus() : 0.0) + config.extraCritDmg();
    }

    /**
     * Critical damage zone factor.
     *
     * @throws IllegalArgumentException if {@code config} is {@code null}
     */
    public static double calcCritFactor(boolean isCrit, CritDamageConfig config) {
        return calcCritDamage(isCrit, config) / 100.0;
    }

    /**
     * Runs the full damage pipeline, including multi-body aggregation and attenuation.
     *
     * @throws IllegalArgumentException if {@code input} is {@code null}
     */
    public static DamageResult calculateAll(DamageInput input) {
        DamageValidation.requireNonNull(input, "input");
        SkillInput skill = input.hideWhiteBonus()
                ? input.skill().withWhiteBonus(0.0)
                : input.skill();
        SkillPowerResult skillPower = calcSkillPower(skill);
        double critFactor = calcCritFactor(skill.isCrit(), input.critDamage());
        double equipAtk = calcEquipmentBonus(input.equipment());
        double shared = skillPower.multiplier() * critFactor * input.chainMul() * input.breakMul() * input.odMul()
                * input.floatVal();

        if (input.bodies().isEmpty()) {
            List<BuffSkillInput> buffs = hideBuffBonuses(input.buffs(), input.hideWhiteBonus());
            List<DebuffSkillInput> debuffs = hideDebuffBonuses(input.debuffs(), input.hideWhiteBonus());
            List<DebuffSkillInput> weaknesses = hideDebuffBonuses(input.weaknesses(), input.hideWhiteBonus());
            double atkFactor = (calcBuffTotal(buffs) + input.passiveAtk() + equipAtk) / 100.0 + 1.0;
            double defFactor =
                    (calcDebuffTotal(debuffs, input.skill().enemyAttr()) + input.passiveDef()) / 100.0 + 1.0;
            double weaknessFactor = calcWeaknessFactor(input.weaponWeak(), input.elementWeak(),
                    calcWeaknessTotal(weaknesses, input.skill().enemyAttr()));
            double preAttenuation = shared * atkFactor * defFactor * weaknessFactor;
            double postAttenuation = applyAttenuation(preAttenuation, input);
            return new DamageResult(skillPower, equipAtk, atkFactor, defFactor, weaknessFactor, critFactor,
                    preAttenuation, postAttenuation, (long) Math.floor(postAttenuation),
                    isAttenuationApplied(preAttenuation, input), List.of());
        }

        List<BodyDamageResult> bodyResults = new ArrayList<>(input.bodies().size());
        double atkSum = 0.0;
        double defSum = 0.0;
        double weaknessSum = 0.0;
        double preSum = 0.0;
        double postSum = 0.0;
        for (BodyInput body : input.bodies()) {
            List<BuffSkillInput> buffs = hideBuffBonuses(body.buffs(), input.hideWhiteBonus());
            List<DebuffSkillInput> debuffs = hideDebuffBonuses(body.debuffs(), input.hideWhiteBonus());
            List<DebuffSkillInput> weaknesses = hideDebuffBonuses(body.weaknesses(), input.hideWhiteBonus());
            double atkFactor = (calcBuffTotal(buffs) + input.passiveAtk() + equipAtk) / 100.0 + 1.0;
            double defFactor =
                    (calcDebuffTotal(debuffs, input.skill().enemyAttr()) + input.passiveDef()) / 100.0 + 1.0;
            double weaknessFactor = calcWeaknessFactor(input.weaponWeak(), input.elementWeak(),
                    calcWeaknessTotal(weaknesses, input.skill().enemyAttr()));
            double preAttenuation = shared * atkFactor * defFactor * weaknessFactor;
            double postAttenuation = applyAttenuation(preAttenuation, input);
            bodyResults.add(new BodyDamageResult(atkFactor, defFactor, weaknessFactor, preAttenuation,
                    postAttenuation, (long) Math.floor(postAttenuation)));
            atkSum += atkFactor;
            defSum += defFactor;
            weaknessSum += weaknessFactor;
            preSum += preAttenuation;
            postSum += postAttenuation;
        }

        int bodyCount = input.bodies().size();
        double averageAtk = atkSum / bodyCount;
        double averageDef = defSum / bodyCount;
        double averageWeakness = weaknessSum / bodyCount;
        double averagePre = preSum / bodyCount;
        double averagePost = postSum / bodyCount;
        return new DamageResult(skillPower, equipAtk, averageAtk, averageDef, averageWeakness, critFactor,
                averagePre, averagePost, (long) Math.floor(averagePost), isAttenuationApplied(averagePre, input),
                bodyResults);
    }

    /** 单目标攻击税前伤害与弱点倍率轻量结果，避免构造完整 DamageResult/DamageInput/SkillPowerResult。 */
    public record SinglePreAttenuation(double preAttenuation, double weaknessFactor) {
    }

    /**
     * 计算单体（bodies 为空、hideWhiteBonus 为 false）的税前伤害与弱点倍率。
     *
     * <p>运算表达式与顺序与 {@link #calculateAll(DamageInput)} 的单体分支完全一致；调用方若自行在总伤层面
     * 做衰减，无需在这里重复执行 BigDecimal 衰减舍入与分配完整中间记录。</p>
     */
    public static SinglePreAttenuation calculateSinglePreAttenuation(
            SkillInput skill,
            List<BuffSkillInput> buffs,
            double passiveAtk,
            EquipmentConfig equipment,
            List<DebuffSkillInput> debuffs,
            double passiveDef,
            List<DebuffSkillInput> weaknesses,
            double weaponWeak,
            double elementWeak,
            CritDamageConfig critDamage,
            double chainMul,
            double breakMul,
            double odMul,
            double floatVal) {
        DamageValidation.requireNonNull(skill, "skill");
        DamageValidation.requireNonNull(equipment, "equipment");
        DamageValidation.requireNonNull(critDamage, "critDamage");
        DamageValidation.requireFinite(passiveAtk, "passiveAtk");
        DamageValidation.requireFinite(passiveDef, "passiveDef");
        DamageValidation.requireFinite(weaponWeak, "weaponWeak");
        DamageValidation.requireFinite(elementWeak, "elementWeak");
        DamageValidation.requireFinite(chainMul, "chainMul");
        DamageValidation.requireFinite(breakMul, "breakMul");
        DamageValidation.requireFinite(odMul, "odMul");
        DamageValidation.requireFinite(floatVal, "floatVal");
        double multiplier = calcSkillMultiplier(skill);
        double critFactor = calcCritFactor(skill.isCrit(), critDamage);
        double equipAtk = calcEquipmentBonus(equipment);
        double shared = multiplier * critFactor * chainMul * breakMul * odMul * floatVal;
        double atkFactor = (calcBuffTotal(buffs) + passiveAtk + equipAtk) / 100.0 + 1.0;
        double defFactor = (calcDebuffTotal(debuffs, skill.enemyAttr()) + passiveDef) / 100.0 + 1.0;
        double weaknessFactor = calcWeaknessFactor(weaponWeak, elementWeak,
                calcWeaknessTotal(weaknesses, skill.enemyAttr()));
        double preAttenuation = shared * atkFactor * defFactor * weaknessFactor;
        DamageValidation.requireNonNegative(preAttenuation, "damage");
        return new SinglePreAttenuation(preAttenuation, weaknessFactor);
    }

    /** 仅计算技能威力倍率，公式与 calcSkillPower 中 multiplier 的运算顺序完全一致且不分配 SkillPowerResult。 */
    private static double calcSkillMultiplier(SkillInput skill) {
        DamageValidation.requireNonNull(skill, "skill");
        double maxPower = skill.maxPower();
        double minPower = maxPower / 2.0;
        double levelOffset = skill.skillLevel() - 1;
        double minPowerLv = minPower * (1.0 + 0.05 * levelOffset);
        double maxPowerLv = maxPower * (1.0 + 0.02 * levelOffset);

        double delta0 = skill.currentWeighted() + skill.whiteBonus() + (skill.isCrit() ? 50.0 : 0.0)
                - skill.enemyAttr();
        if (delta0 < FORCE_MISS_DELTA_THRESHOLD) {
            // 属性差严格小于 -1000 时强制 Miss，伤害倍率归零。
            return 0.0;
        }
        double deltaEff = delta0 - skill.baseDiff();

        double currentPower;
        if (deltaEff >= 0.0) {
            currentPower = maxPowerLv;
        } else if (delta0 >= 0.0 && delta0 < skill.baseDiff()) {
            currentPower = minPowerLv + (maxPowerLv - minPowerLv) * (delta0 / skill.baseDiff());
        } else if (delta0 >= -skill.baseDiff() && delta0 < 0.0) {
            currentPower = ((delta0 + skill.baseDiff()) / skill.baseDiff()) * minPowerLv;
        } else {
            currentPower = 0.0;
        }

        double orbThreshold = SKILL_ORB_THRESHOLD_PER_LEVEL * skill.orb();
        double orbSpan = skill.baseDiff() + orbThreshold;
        double orbPower;
        if (skill.orb() == 0) {
            orbPower = 0.0;
        } else if (deltaEff >= orbThreshold) {
            orbPower = SKILL_ORB_RATE * skill.orb() * maxPower;
        } else if (delta0 >= 0.0 && delta0 < orbSpan) {
            orbPower = SKILL_ORB_RATE * skill.orb()
                    * (minPower + (maxPower - minPower) * (delta0 / orbSpan));
        } else if (delta0 >= -orbSpan && delta0 < 0.0) {
            orbPower = SKILL_ORB_RATE * skill.orb() * minPower * ((delta0 + orbSpan) / orbSpan);
        } else {
            orbPower = 0.0;
        }

        double overDiffPower = deltaEff > 0.0 ? currentPower * SKILL_OVER_DIFF_RATE * deltaEff : 0.0;
        double skillPower = currentPower + orbPower + overDiffPower;
        return Math.max(1.0, skillPower * skill.deviation() * skill.token() * skill.special());
    }

    private static double applyAttenuation(double preAttenuation, DamageInput input) {
        if (input.battleMode() == BattleMode.EX) {
            return DamageAttenuation.applyEx(preAttenuation, 1.0, input.attenuationConfig());
        }
        return DamageAttenuation.applyNormal(preAttenuation, 1.0, input.attenuationConfig());
    }

    private static boolean isAttenuationApplied(double preAttenuation, DamageInput input) {
        double threshold = input.battleMode() == BattleMode.EX
                ? input.attenuationConfig().exThreshold()
                : input.attenuationConfig().normalThreshold();
        return preAttenuation > threshold;
    }

    private static List<BuffSkillInput> hideBuffBonuses(List<BuffSkillInput> buffs, boolean hide) {
        if (!hide) {
            return buffs;
        }
        List<BuffSkillInput> hidden = new ArrayList<>(buffs.size());
        for (BuffSkillInput buff : buffs) {
            hidden.add(buff.withMoraleFighting(0.0));
        }
        return hidden;
    }

    private static List<DebuffSkillInput> hideDebuffBonuses(List<DebuffSkillInput> rows, boolean hide) {
        if (!hide) {
            return rows;
        }
        List<DebuffSkillInput> hidden = new ArrayList<>(rows.size());
        for (DebuffSkillInput row : rows) {
            hidden.add(row.withMoraleDebuffs(0.0));
        }
        return hidden;
    }

    private static void requireSp(double sp) {
        if (!Double.isFinite(sp) || sp < 0.0) {
            throw new IllegalArgumentException("sp must be a finite non-negative value: " + sp);
        }
    }
}
