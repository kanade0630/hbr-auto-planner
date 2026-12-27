package com.hbr.planner.solver;

import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectLimitType;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.SkillLoadout;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 第一阶段配队分析器，以纯静态方式提取搜索所需特征。
 */
public final class Stage1RecipeAnalyzer {

    private Stage1RecipeAnalyzer() {
    }

    /**
     * 配队静态特征。
     */
    public record RecipeProfile(
            int mainDpsMemberIndex,
            List<MemberProfile> members,
            double estimatedBurstSpCost
    ) {

        public RecipeProfile {
            members = members == null ? List.of() : List.copyOf(members);
        }

        public MemberProfile member(int memberIndex) {
            return members.get(memberIndex);
        }
    }

    /**
     * 单个角色的技能分类特征。
     */
    public record MemberProfile(
            int memberIndex,
            String role,
            List<SkillProfile> skills,
            double attackScore,
            double burstScore,
            double supportScore,
            boolean hasBurst
    ) {

        public MemberProfile {
            skills = skills == null ? List.of() : List.copyOf(skills);
        }

        public SkillProfile findSkill(int skillId) {
            if (skillId == -1) {
                return SkillProfile.normalAttack();
            }
            for (SkillProfile profile : skills) {
                if (profile.skillId() == skillId) {
                    return profile;
                }
            }
            return SkillProfile.empty(skillId, -1);
        }
    }

    /**
     * 单个技能的用途标记与里程碑权重。
     */
    public record SkillProfile(
            int skillId,
            int skillIndex,
            boolean attack,
            boolean burst,
            boolean buff,
            boolean debuff,
            boolean zone,
            boolean destruction,
            boolean od,
            boolean sp,
            boolean extraTurn,
            boolean eternalDebuff,
            boolean oneCountBuff,
            double damageScore,
            double supportScore,
            double milestoneWeight,
            int spCost,
            String zoneKey
    ) {

        private static SkillProfile normalAttack() {
            return new SkillProfile(-1, -1, true, false, false, false, false, false,
                    false, false, false, false, false, 1.0, 0.0, 1.0, 0, "");
        }

        private static SkillProfile empty(int skillId, int skillIndex) {
            return new SkillProfile(skillId, skillIndex, false, false, false, false, false, false,
                    false, false, false, false, false, 0.0, 0.0, 0.0, 0, "");
        }
    }

    /**
     * 分析战斗上下文并返回不可变配队画像。
     */
    public static RecipeProfile analyze(BattleContext context, SolveOptions options) {
        List<MemberProfile> members = new ArrayList<>(context.partySize());
        for (PartyMember member : context.party()) {
            members.add(analyzeMember(member));
        }
        int mainDps;
        if (options.mainDpsMemberIndex() != null) {
            mainDps = options.mainDpsMemberIndex();
            if (mainDps < 0 || mainDps >= context.partySize()) {
                throw new IllegalArgumentException("主输出角色索引越界: " + mainDps);
            }
        } else {
            mainDps = chooseMainDps(context, members);
        }
        double burstSpCost = members.get(mainDps).skills().stream()
                .filter(SkillProfile::burst)
                .mapToInt(SkillProfile::spCost)
                .max()
                .orElse(0);
        return new RecipeProfile(mainDps, members, burstSpCost);
    }

    private static int chooseMainDps(BattleContext context, List<MemberProfile> members) {
        int bestIndex = 0;
        double bestScore = Double.NEGATIVE_INFINITY;
        for (int memberIndex = 0; memberIndex < members.size(); memberIndex++) {
            PartyMember member = context.party().get(memberIndex);
            MemberProfile profile = members.get(memberIndex);
            double roleBonus = roleBonus(member.role());
            double statScore = member.stats().str() + member.stats().dex()
                    + member.stats().wis() + member.stats().luk();
            double weaknessBonus = weaknessBonus(context, member);
            double score = profile.attackScore() * 4.0 + profile.burstScore() * 3.0
                    + roleBonus * 200.0 + statScore * 0.05 + weaknessBonus * 80.0;
            if (score > bestScore) {
                bestScore = score;
                bestIndex = memberIndex;
            }
        }
        return bestIndex;
    }

    private static MemberProfile analyzeMember(PartyMember member) {
        List<SkillProfile> skills = new ArrayList<>(member.skills().size());
        double attackScore = 0.0;
        double burstScore = 0.0;
        double supportScore = 0.0;
        boolean hasBurst = false;
        for (int skillIndex = 0; skillIndex < member.skills().size(); skillIndex++) {
            SkillLoadout loadout = member.skills().get(skillIndex);
            SkillProfile profile = analyzeSkill(loadout.skill(), skillIndex);
            skills.add(profile);
            attackScore = Math.max(attackScore, profile.damageScore());
            supportScore = Math.max(supportScore, profile.supportScore());
            if (profile.burst()) {
                hasBurst = true;
                burstScore = Math.max(burstScore, profile.damageScore());
            } else {
                burstScore = Math.max(burstScore, profile.damageScore() * 0.6);
            }
        }
        return new MemberProfile(member.index(), member.role(), skills, attackScore, burstScore,
                supportScore, hasBurst);
    }

    private static SkillProfile analyzeSkill(CompiledSkill skill, int skillIndex) {
        return analyzeSkill(skill, skillIndex, 0);
    }

    private static SkillProfile analyzeSkill(CompiledSkill skill, int skillIndex, int depth) {
        boolean attack = !skill.attackParts().isEmpty();
        boolean burst = attack && skill.consumeType() == com.hbr.planner.model.ir.ConsumeType.SP
                && (skill.spCost() >= 5 || skill.advSkill()
                || skill.attackParts().stream().mapToDouble(Stage1RecipeAnalyzer::partPower).sum() >= 3.0);
        boolean buff = false;
        boolean debuff = false;
        boolean zone = false;
        boolean destruction = false;
        boolean od = false;
        boolean sp = false;
        boolean extraTurn = false;
        boolean eternalDebuff = false;
        boolean oneCountBuff = false;
        double supportScore = 0.0;
        String zoneKey = "";

        double damageScore = attack ? skill.attackParts().stream()
                .mapToDouble(part -> partPower(part) * Math.max(1, part.hits().isEmpty()
                        ? 1 : part.hits().size()))
                .sum() : 0.0;

        List<CompiledSkillPart> allParts = new ArrayList<>();
        allParts.addAll(skill.preEffects());
        allParts.addAll(skill.attackParts());
        allParts.addAll(skill.postEffects());
        double maxBranchSupportScore = 0.0;
        for (CompiledSkillPart part : allParts) {
            EffectPrimitive primitive = part.primitive();
            if (depth < 2 && primitive instanceof EffectPrimitive.SkillFormControl
                    && part.branches() != null && !part.branches().isEmpty()) {
                for (CompiledSkill branch : part.branches()) {
                    if (branch == null) {
                        continue;
                    }
                    SkillProfile branchProfile = analyzeSkill(branch, skillIndex, depth + 1);
                    attack |= branchProfile.attack();
                    burst |= branchProfile.burst()
                            || (branchProfile.attack()
                            && skill.consumeType() == com.hbr.planner.model.ir.ConsumeType.SP
                            && (skill.spCost() >= 5 || skill.advSkill()));
                    buff |= branchProfile.buff();
                    debuff |= branchProfile.debuff();
                    zone |= branchProfile.zone();
                    destruction |= branchProfile.destruction();
                    od |= branchProfile.od();
                    sp |= branchProfile.sp();
                    extraTurn |= branchProfile.extraTurn();
                    eternalDebuff |= branchProfile.eternalDebuff();
                    oneCountBuff |= branchProfile.oneCountBuff();
                    damageScore = Math.max(damageScore, branchProfile.damageScore());
                    maxBranchSupportScore = Math.max(maxBranchSupportScore, branchProfile.supportScore());
                    if (zoneKey.isEmpty() && !branchProfile.zoneKey().isEmpty()) {
                        zoneKey = branchProfile.zoneKey();
                    }
                }
                continue;
            }
            boolean countBuff = isOneCountBuff(part);
            if (isBuffPrimitive(primitive)) {
                buff = true;
                supportScore += partValue(part) * (countBuff ? 0.4 : 1.0);
                oneCountBuff |= countBuff && !attack;
            }
            if (isDebuffPrimitive(primitive)) {
                debuff = true;
                supportScore += partValue(part);
                eternalDebuff |= isEternalPart(part);
            }
            if (primitive instanceof EffectPrimitive.ZoneEffect) {
                zone = true;
                zoneKey = part.label() == null ? "" : part.label();
                supportScore += partValue(part);
            }
            if (primitive instanceof EffectPrimitive.DestructionRateModifier
                    || primitive instanceof EffectPrimitive.EnemyShieldAndSummon) {
                destruction = true;
                supportScore += 0.5;
            }
            if (primitive instanceof EffectPrimitive.ModifyOverDrive) {
                od = true;
                supportScore += 0.8;
            }
            if (primitive instanceof EffectPrimitive.ModifySp) {
                sp = true;
                supportScore += 0.6;
            }
            if (primitive instanceof EffectPrimitive.AdditionalTurnEffect) {
                extraTurn = true;
                supportScore += 1.5;
            }
        }
        // Only count one-count buff flag if the resolved skill (including form branches) has no attack.
        if (attack) {
            oneCountBuff = false;
        }
        supportScore += maxBranchSupportScore;
        double milestoneWeight = damageScore + supportScore * 0.8
                + (extraTurn ? 2.0 : 0.0) + (zone ? 0.7 : 0.0);
        return new SkillProfile(skill.id(), skillIndex, attack, burst, buff, debuff, zone,
                destruction, od, sp, extraTurn, eternalDebuff, oneCountBuff,
                damageScore, supportScore, milestoneWeight, skill.spCost(), zoneKey);
    }

    private static double partPower(CompiledSkillPart part) {
        double max = 0.0;
        for (Double value : part.power()) {
            if (value != null && Double.isFinite(value)) {
                max = Math.max(max, value);
            }
        }
        return max;
    }

    private static double partValue(CompiledSkillPart part) {
        double max = 0.0;
        for (Double value : part.value()) {
            if (value != null && Double.isFinite(value)) {
                max = Math.max(max, Math.abs(value));
            }
        }
        return max > 0 ? Math.min(2.0, max) : 0.5;
    }

    private static boolean isBuffPrimitive(EffectPrimitive primitive) {
        return primitive instanceof EffectPrimitive.AttackModifier
                || primitive instanceof EffectPrimitive.DefenseModifier
                || primitive instanceof EffectPrimitive.CriticalModifier
                || primitive instanceof EffectPrimitive.MindEyeModifier
                || primitive instanceof EffectPrimitive.ChargeModifier
                || primitive instanceof EffectPrimitive.FunnelEffect
                || primitive instanceof EffectPrimitive.WeaknessAndResistModifier
                || primitive instanceof EffectPrimitive.TokenEffect
                || primitive instanceof EffectPrimitive.ResourceGaugeBuff
                || primitive instanceof EffectPrimitive.StatParamModifier
                || primitive instanceof EffectPrimitive.BuffDebuffAmplifier
                || primitive instanceof EffectPrimitive.HealDp
                || primitive instanceof EffectPrimitive.DefenseUtility;
    }

    private static boolean isDebuffPrimitive(EffectPrimitive primitive) {
        if (primitive instanceof EffectPrimitive.StatusAilment
                || primitive instanceof EffectPrimitive.DispelEffect
                || primitive instanceof EffectPrimitive.WeaknessAndResistModifier) {
            return true;
        }
        if (primitive instanceof EffectPrimitive.DefenseModifier defenseModifier) {
            return defenseModifier.mode() == com.hbr.planner.model.ir.DefenseModMode.DEFENSE_DOWN;
        }
        if (primitive instanceof EffectPrimitive.AttackModifier attackModifier) {
            return attackModifier.mode() == com.hbr.planner.model.ir.AttackModMode.ATTACK_DOWN
                    || attackModifier.mode() == com.hbr.planner.model.ir.AttackModMode.AEGIS_CHAIN_ATTACK_DOWN;
        }
        return false;
    }

    private static boolean isEternalPart(CompiledSkillPart part) {
        return part.lifecycle() != null
                && (part.lifecycle().exitCond() == com.hbr.planner.model.ir.EffectExitCond.ETERNAL
                || part.lifecycle().exitCond() == com.hbr.planner.model.ir.EffectExitCond.NONE
                && part.lifecycle().limitType() == EffectLimitType.INF);
    }

    private static boolean isOneCountBuff(CompiledSkillPart part) {
        if (part.lifecycle() == null) {
            return false;
        }
        if (part.lifecycle().exitCond() == com.hbr.planner.model.ir.EffectExitCond.ONE_SHOT) {
            return true;
        }
        if (part.lifecycle().exitCond() != com.hbr.planner.model.ir.EffectExitCond.COUNT) {
            return false;
        }
        List<Integer> exitVal = part.lifecycle().exitVal();
        return !exitVal.isEmpty() && exitVal.getFirst() != null && exitVal.getFirst() <= 1;
    }

    private static double roleBonus(String role) {
        String normalized = role == null ? "" : role.toLowerCase(Locale.ROOT);
        if (normalized.contains("dps") || normalized.contains("attacker") || normalized.contains("输出")) {
            return 2.0;
        }
        if (normalized.contains("breaker") || normalized.contains("破坏")) {
            return 1.2;
        }
        if (normalized.contains("support") || normalized.contains("buffer") || normalized.contains("辅助")) {
            return 0.2;
        }
        return 0.8;
    }

    private static double weaknessBonus(BattleContext context, PartyMember member) {
        double bonus = 0.0;
        String element = member.element() == null ? "" : member.element().toLowerCase(Locale.ROOT);
        String weapon = member.weaponType() == null ? "" : member.weaponType().toLowerCase(Locale.ROOT);
        if (context.enemy().resistances() != null) {
            bonus += context.enemy().resistances().elementWeaknessBonus().getOrDefault(element, 0.0);
            bonus += context.enemy().resistances().elementWeaknessBonus().getOrDefault(weapon, 0.0);
        }
        return bonus;
    }
}
