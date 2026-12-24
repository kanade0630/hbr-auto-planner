package com.hbr.planner.pipeline.mapping;

import com.hbr.planner.model.ir.AmplifierMode;
import com.hbr.planner.model.ir.AttackModMode;
import com.hbr.planner.model.ir.AttackVariant;
import com.hbr.planner.model.ir.ChargeModMode;
import com.hbr.planner.model.ir.CritModMode;
import com.hbr.planner.model.ir.DefenseModMode;
import com.hbr.planner.model.ir.DefenseUtilityMode;
import com.hbr.planner.model.ir.DestructionModMode;
import com.hbr.planner.model.ir.DispelMode;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.EpModifyMode;
import com.hbr.planner.model.ir.ExtraTurnMode;
import com.hbr.planner.model.ir.HealDpMode;
import com.hbr.planner.model.ir.NoOpReason;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.ResistModMode;
import com.hbr.planner.model.ir.SkillCountMode;
import com.hbr.planner.model.ir.SkillFormMode;
import com.hbr.planner.model.ir.SpModifyMode;
import com.hbr.planner.model.ir.StatTarget;
import com.hbr.planner.model.ir.StatefulMechanicEntry;
import com.hbr.planner.model.ir.TokenModMode;
import com.hbr.planner.model.ir.ZoneModMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** 将主数据中的 skill_type 精确映射到精简 IR 效果原子。 */
public final class SkillTypeMapper {

    private final Map<String, EffectPrimitive> mappings;

    public SkillTypeMapper() {
        Map<String, EffectPrimitive> map = new LinkedHashMap<>();
        map.put("None", noOp("None", NoOpReason.EMPTY_MARKER));
        map.put("Nothing", noOp("Nothing", NoOpReason.EMPTY_MARKER));
        map.put("ReplaceMotion", noOp("ReplaceMotion", NoOpReason.VISUAL_ONLY));
        map.put("ChangeCutInCategory", noOp("ChangeCutInCategory", NoOpReason.VISUAL_ONLY));
        map.put("HideObject", noOp("HideObject", NoOpReason.VISUAL_ONLY));
        map.put("ShowObject", noOp("ShowObject", NoOpReason.VISUAL_ONLY));
        map.put("AttackToEAoi", noOp("AttackToEAoi", NoOpReason.STORY_OR_SCRIPTED_ONLY));
        map.put("Escape", noOp("Escape", NoOpReason.DUNGEON_OR_ESCAPE_ONLY));

        map.put("AttackNormal", new EffectPrimitive.NormalAttack("AttackNormal"));
        attack(map, "AttackSkill", AttackVariant.STANDARD);
        attack(map, "AttackBySp", AttackVariant.BY_SP);
        attack(map, "AttackByOwnDpRate", AttackVariant.BY_OWN_DP_RATE);
        attack(map, "TokenAttack", AttackVariant.BY_TOKEN);
        attack(map, "TokenUseAttack", AttackVariant.CONSUME_TOKEN);
        attack(map, "StormTokenUseAttack", AttackVariant.CONSUME_STORM_TOKEN);
        attack(map, "ChargeAttack", AttackVariant.CHARGE_ATTACK);
        attack(map, "DamageRateChangeAttackSkill", AttackVariant.DAMAGE_RATE_CHANGE);
        attack(map, "PenetrationCriticalAttack", AttackVariant.PENETRATION_CRITICAL);
        attack(map, "FixedHpDamageRateAttack", AttackVariant.FIXED_HP_RATE_ATTACK);
        attack(map, "AttackFixedDamageDefinitely", AttackVariant.FIXED_DAMAGE);
        attack(map, "ByakkoDoubleActionAttackSkill", AttackVariant.DOUBLE_ACTION_ATTACK);
        attack(map, "InscriptionAttack", AttackVariant.INSCRIPTION_ATTACK);
        attack(map, "IgnoreResistAttack", AttackVariant.IGNORE_RESIST);
        attack(map, "AttackRateOfDpHp", AttackVariant.RATE_OF_DP_HP);
        attack(map, "AttackRateOfMaxDpHp", AttackVariant.RATE_OF_MAX_DP_HP);
        attack(map, "AttackRateOfDp", AttackVariant.RATE_OF_DP);
        attack(map, "AttackRateOfMaxDp", AttackVariant.RATE_OF_MAX_DP);
        attack(map, "VsDpRateChangeAttackSkill", AttackVariant.VS_DP_RATE_CHANGE);
        attack(map, "VsHpRateChangeAttackSkill", AttackVariant.VS_HP_RATE_CHANGE);
        attack(map, "SelfDamage", AttackVariant.SELF_DAMAGE);
        attack(map, "ConfusionDamage", AttackVariant.CONFUSION_DAMAGE);
        attack(map, "VenomDamage", AttackVariant.VENOM_DAMAGE);

        heal(map, "HealDp", HealDpMode.FLAT, false);
        heal(map, "HealDpRandom", HealDpMode.FLAT, true);
        heal(map, "HealDpRate", HealDpMode.RATE, false);
        heal(map, "HealDpRateRandom", HealDpMode.RATE, true);
        heal(map, "ReviveDp", HealDpMode.REVIVE_FLAT, false);
        heal(map, "ReviveDpRandom", HealDpMode.REVIVE_FLAT, true);
        heal(map, "ReviveDpRate", HealDpMode.REVIVE_RATE, false);
        heal(map, "ReviveDpRateRandom", HealDpMode.REVIVE_RATE, true);
        heal(map, "HealDpByDamage", HealDpMode.BY_DAMAGE, false);
        heal(map, "RegenerationDp", HealDpMode.REGENERATION, false);
        heal(map, "HealUp", HealDpMode.HEAL_AMOUNT_UP, false);
        heal(map, "HealDown", HealDpMode.HEAL_AMOUNT_DOWN, false);
        heal(map, "CorrosionDp", HealDpMode.CORROSION, false);
        heal(map, "CorrosionDpRandom", HealDpMode.CORROSION, true);
        heal(map, "HydeFeelerHeal", HealDpMode.HYDE_FEELER_HEAL, false);

        sp(map, "HealSp", SpModifyMode.HEAL, false);
        sp(map, "HealSpRandom", SpModifyMode.HEAL, true);
        sp(map, "HealSpOnPreTurn", SpModifyMode.HEAL_ON_PRE_TURN, false);
        sp(map, "HealSpByToken", SpModifyMode.HEAL_BY_TOKEN, false);
        sp(map, "DamageSp", SpModifyMode.DAMAGE, false);
        sp(map, "DamageSpRandom", SpModifyMode.DAMAGE, true);
        sp(map, "ContinuousSpDamage", SpModifyMode.CONTINUOUS_DAMAGE, false);
        sp(map, "SpecifySp", SpModifyMode.SPECIFY, false);
        sp(map, "SpecifySpDamage", SpModifyMode.SPECIFY_DAMAGE, false);
        sp(map, "OverwriteSp", SpModifyMode.OVERWRITE, false);
        sp(map, "ReduceSp", SpModifyMode.REDUCE_COST, false);
        sp(map, "SpLimitOverwrite", SpModifyMode.LIMIT_OVERWRITE, false);
        sp(map, "SuppressSp", SpModifyMode.SUPPRESS, false);
        map.put("HealEp", new EffectPrimitive.ModifyEp("HealEp", EpModifyMode.HEAL));
        map.put("EpLimitOverwrite", new EffectPrimitive.ModifyEp("EpLimitOverwrite", EpModifyMode.LIMIT_OVERWRITE));

        od(map, "OverDrivePointUp", OdModifyMode.POINT_UP, false);
        od(map, "OverDrivePointUpRandom", OdModifyMode.POINT_UP, true);
        od(map, "OverDrivePointDown", OdModifyMode.POINT_DOWN, false);
        od(map, "OverDrivePointDownRandom", OdModifyMode.POINT_DOWN, true);
        od(map, "OverDrivePointUpByHit", OdModifyMode.POINT_UP_BY_HIT, false);
        od(map, "OverDrivePointUpByToken", OdModifyMode.POINT_UP_BY_TOKEN, false);
        od(map, "OverDriveRateUp", OdModifyMode.RATE_UP, false);
        od(map, "OverDriveRateDown", OdModifyMode.RATE_DOWN, false);
        od(map, "ReduceConsumeOverDrive", OdModifyMode.REDUCE_CONSUME, false);

        attackMod(map, "AttackUp", AttackModMode.ATTACK_UP, false);
        attackMod(map, "AttackUpRandom", AttackModMode.ATTACK_UP, true);
        attackMod(map, "AttackDown", AttackModMode.ATTACK_DOWN, false);
        attackMod(map, "AttackDownRandom", AttackModMode.ATTACK_DOWN, true);
        attackMod(map, "AttackUpIncludeNormal", AttackModMode.ATTACK_UP_INCLUDE_NORMAL, false);
        attackMod(map, "AttackUpOnlyNormal", AttackModMode.ATTACK_UP_ONLY_NORMAL, false);
        attackMod(map, "AttackUpPerToken", AttackModMode.ATTACK_UP_PER_TOKEN, false);
        attackMod(map, "AttackUpByToken", AttackModMode.ATTACK_UP_BY_TOKEN, false);
        attackMod(map, "AttackUpRangeByHit", AttackModMode.ATTACK_UP_RANGE_BY_HIT, false);
        attackMod(map, "AttackUpRangeByOverDrive", AttackModMode.ATTACK_UP_RANGE_BY_OVERDRIVE, false);
        attackMod(map, "AttackUpRangeByAllDamageRate", AttackModMode.ATTACK_UP_RANGE_BY_ALL_DAMAGE_RATE, false);
        attackMod(map, "DamageUpByOverDrive", AttackModMode.DAMAGE_UP_BY_OVERDRIVE, false);
        attackMod(map, "AdditionalElement", AttackModMode.ADDITIONAL_ELEMENT, false);
        attackMod(map, "AdditionalElementIncludeNormal", AttackModMode.ADDITIONAL_ELEMENT_INCLUDE_NORMAL, false);
        attackMod(map, "AdditionalElementOnlyNormal", AttackModMode.ADDITIONAL_ELEMENT_ONLY_NORMAL, false);
        attackMod(map, "AegisChainAttackDown", AttackModMode.AEGIS_CHAIN_ATTACK_DOWN, false);
        attackMod(map, "VsDpRateOverwrite", AttackModMode.VS_DP_RATE_OVERWRITE, false);
        attackMod(map, "VsHpRateOverwrite", AttackModMode.VS_HP_RATE_OVERWRITE, false);
        attackMod(map, "DamageLimit", AttackModMode.DAMAGE_LIMIT, false);
        attackMod(map, "DamageDecay", AttackModMode.DAMAGE_DECAY, false);

        defenseMod(map, "DefenseUp", DefenseModMode.DEFENSE_UP, false);
        defenseMod(map, "DefenseUpRandom", DefenseModMode.DEFENSE_UP, true);
        defenseMod(map, "DefenseDown", DefenseModMode.DEFENSE_DOWN, false);
        defenseMod(map, "DefenseDownRandom", DefenseModMode.DEFENSE_DOWN, true);
        defenseMod(map, "DefenseUpPerToken", DefenseModMode.DEFENSE_UP_PER_TOKEN, false);
        defenseMod(map, "DefenseUpFromEnemyGroup", DefenseModMode.DEFENSE_UP_FROM_ENEMY_GROUP, false);
        defenseMod(map, "DefenseUpFromProvoke", DefenseModMode.DEFENSE_UP_FROM_PROVOKE, false);
        defenseMod(map, "BorderRefPDownByAdmiral", DefenseModMode.BORDER_REF_PARAM_DOWN, false);
        defenseMod(map, "RefParamUpByResonance", DefenseModMode.REF_PARAM_UP_BY_RESONANCE, false);

        critical(map, "CriticalRateUp", CritModMode.RATE_UP, false);
        critical(map, "CriticalRateUpRandom", CritModMode.RATE_UP, true);
        critical(map, "CriticalRateDown", CritModMode.RATE_DOWN, false);
        critical(map, "CriticalRateDownRandom", CritModMode.RATE_DOWN, true);
        critical(map, "CriticalDamageUp", CritModMode.DAMAGE_UP, false);
        critical(map, "CriticalDamageUpRandom", CritModMode.DAMAGE_UP, true);
        critical(map, "CriticalDamageDown", CritModMode.DAMAGE_DOWN, false);
        critical(map, "CriticalDamageDownRandom", CritModMode.DAMAGE_DOWN, true);
        map.put("MindEye", new EffectPrimitive.MindEyeModifier("MindEye"));
        map.put("Charge", new EffectPrimitive.ChargeModifier("Charge", ChargeModMode.CHARGE));
        map.put("BuffCharge", new EffectPrimitive.ChargeModifier("BuffCharge", ChargeModMode.BUFF_CHARGE));
        map.put("ChargeStep", new EffectPrimitive.ChargeModifier("ChargeStep", ChargeModMode.CHARGE_STEP));
        map.put("Funnel", new EffectPrimitive.FunnelEffect("Funnel", false));
        map.put("FunnelRandom", new EffectPrimitive.FunnelEffect("FunnelRandom", true));

        zone(map, "Zone", ZoneModMode.SET_ZONE, false);
        zone(map, "ZoneRandom", ZoneModMode.SET_ZONE, true);
        zone(map, "ZoneUp", ZoneModMode.ZONE_UP, false);
        zone(map, "ZoneUpEternal", ZoneModMode.ZONE_UP_ETERNAL, false);
        zone(map, "SandStormZone", ZoneModMode.SAND_STORM_ZONE, false);
        zone(map, "RiceFieldZone", ZoneModMode.RICE_FIELD_ZONE, false);
        zone(map, "ReviveTerritory", ZoneModMode.REVIVE_TERRITORY, false);
        zone(map, "SummersEndTerritory", ZoneModMode.SUMMERS_END_TERRITORY, false);

        resist(map, "ResistUp", ResistModMode.RESIST_UP, false);
        resist(map, "ResistUpRandom", ResistModMode.RESIST_UP, true);
        resist(map, "ResistDown", ResistModMode.RESIST_DOWN, false);
        resist(map, "ResistDownRandom", ResistModMode.RESIST_DOWN, true);
        resist(map, "ResistDownOverwrite", ResistModMode.RESIST_DOWN_OVERWRITE, false);
        resist(map, "ResistDownGimmick", ResistModMode.RESIST_DOWN_GIMMICK, false);
        resist(map, "Fragile", ResistModMode.FRAGILE, false);
        resist(map, "FragileRandom", ResistModMode.FRAGILE, true);
        resist(map, "BadStatusResist", ResistModMode.BAD_STATUS_RESIST, false);
        resist(map, "BadStatusResistUp", ResistModMode.BAD_STATUS_RESIST_UP, false);
        resist(map, "BadStatusResistDown", ResistModMode.BAD_STATUS_RESIST_DOWN, false);
        resist(map, "DebuffResistOverwriteGimmick", ResistModMode.DEBUFF_RESIST_OVERWRITE_GIMMICK, false);
        resist(map, "EnableLearningNatureElement", ResistModMode.LEARNING_NATURE_ELEMENT_ENABLE, false);
        resist(map, "DisableLearningNatureElement", ResistModMode.LEARNING_NATURE_ELEMENT_DISABLE, false);
        resist(map, "ApplyLearningNatureElementUp", ResistModMode.LEARNING_NATURE_ELEMENT_UP, false);
        resist(map, "ApplyLearningNatureElementDown", ResistModMode.LEARNING_NATURE_ELEMENT_DOWN, false);

        destruction(map, "DamageRateUp", DestructionModMode.RATE_UP, false);
        destruction(map, "DamageRateUpPerToken", DestructionModMode.RATE_UP_PER_TOKEN, false);
        destruction(map, "DamageRateUpByHit", DestructionModMode.RATE_UP_BY_HIT, false);
        destruction(map, "DamageRateResistUp", DestructionModMode.RESIST_UP, false);
        destruction(map, "DamageRateResistDown", DestructionModMode.RESIST_DOWN, false);
        destruction(map, "DamageRateValueUp", DestructionModMode.VALUE_UP, false);
        destruction(map, "DamageRateValueDown", DestructionModMode.VALUE_DOWN, false);
        destruction(map, "DamageRateLimitUp", DestructionModMode.LIMIT_UP, false);
        destruction(map, "SuperBreak", DestructionModMode.SUPER_BREAK, false);
        destruction(map, "SuperBreakDown", DestructionModMode.SUPER_BREAK_DOWN, false);
        destruction(map, "BreakDownTurnUp", DestructionModMode.BREAK_DOWN_TURN_UP, false);
        destruction(map, "DpBreakRandom", DestructionModMode.DP_BREAK, true);
        destruction(map, "FixedHpDamageRate", DestructionModMode.FIXED_HP_DAMAGE_RATE, false);

        extraTurn(map, "AdditionalTurn", ExtraTurnMode.ADDITIONAL_TURN, false);
        extraTurn(map, "AdditionalTurnRandom", ExtraTurnMode.ADDITIONAL_TURN, true);
        extraTurn(map, "DoubleActionExtraSkill", ExtraTurnMode.DOUBLE_ACTION_EXTRA_SKILL, false);
        extraTurn(map, "ExecuteSkillOnPreTurn", ExtraTurnMode.EXECUTE_SKILL_ON_PRE_TURN, false);
        token(map, "TokenSet", TokenModMode.SET);
        token(map, "TokenSetByAttacked", TokenModMode.SET_BY_ATTACKED);
        token(map, "TokenSetByAttacking", TokenModMode.SET_BY_ATTACKING);
        token(map, "TokenSetByHealedDp", TokenModMode.SET_BY_HEALED_DP);
        token(map, "TokenDown", TokenModMode.DOWN);
        token(map, "TokenChangeTimeline", TokenModMode.CHANGE_TIMELINE);

        Set<String> gauges = Set.of(
                "FightingSpirit", "Morale", "Motivation", "EternalOath", "ShadowClone", "Diva",
                "HighBoost", "Makeup", "FireMark", "IceMark", "ThunderMark", "DarkMark", "LightMark",
                "Curry", "Shchi", "Steak", "Gelato", "DimSum", "Tea", "Mocktail", "Talisman",
                "ArrowCherryBlossoms", "PhantasmBuff", "StormArmor", "MemorySpirit", "Shredding",
                "NegativeMind", "PrayingEelFormHornBuff", "GloomyBuff", "Wilding", "BIYamawakiServant",
                "RECreatureWhiteBuff", "SignalBuff", "ElementGaugeUp", "Sprightly", "ReinforcedMode",
                "Revenge", "Inscription", "Auspicious", "AuspiciousUp", "HymnBlessing", "SantaDress",
                "SynchroGaugeUp", "ThunderAccel", "Optimization", "Babied", "Hacking", "Turbidity");
        for (String gauge : gauges) {
            map.put(gauge, new EffectPrimitive.ResourceGaugeBuff(gauge, gauge));
        }

        stat(map, "Power", StatTarget.POWER);
        stat(map, "Dexterity", StatTarget.DEXTERITY);
        stat(map, "Wisdom", StatTarget.WISDOM);
        stat(map, "Toughness", StatTarget.TOUGHNESS);
        stat(map, "Spirit", StatTarget.SPIRIT);
        stat(map, "Luck", StatTarget.LUCK);
        map.put("AllStatusUpValue", new EffectPrimitive.StatParamModifier(
                "AllStatusUpValue", StatTarget.ALL, true, false, ""));
        map.put("AllStatusUpRate", new EffectPrimitive.StatParamModifier(
                "AllStatusUpRate", StatTarget.ALL, true, true, ""));
        map.put("AllStatusDownValue", new EffectPrimitive.StatParamModifier(
                "AllStatusDownValue", StatTarget.ALL, false, false, ""));
        map.put("AllStatusDownRate", new EffectPrimitive.StatParamModifier(
                "AllStatusDownRate", StatTarget.ALL, false, true, ""));
        map.put("ToughnessUpValuePerRevengeLevel", new EffectPrimitive.StatParamModifier(
                "ToughnessUpValuePerRevengeLevel", StatTarget.TOUGHNESS, true, false, "PerRevengeLevel"));

        amplifier(map, "GiveHealUp", AmplifierMode.GIVE_HEAL_UP);
        amplifier(map, "GiveHealUpFront", AmplifierMode.GIVE_HEAL_UP_FRONT);
        amplifier(map, "GiveAttackBuffUp", AmplifierMode.GIVE_ATTACK_BUFF_UP);
        amplifier(map, "GiveAttackBuffUpFront", AmplifierMode.GIVE_ATTACK_BUFF_UP_FRONT);
        amplifier(map, "GiveDefenseDebuffUp", AmplifierMode.GIVE_DEFENSE_DEBUFF_UP);
        amplifier(map, "GiveCriticalDamageBuffUp", AmplifierMode.GIVE_CRITICAL_DAMAGE_BUFF_UP);
        amplifier(map, "GiveDebuffUp", AmplifierMode.GIVE_DEBUFF_UP);
        amplifier(map, "GiveDebuffTurnUp", AmplifierMode.GIVE_DEBUFF_TURN_UP);
        amplifier(map, "GiveBuffTurnUp", AmplifierMode.GIVE_BUFF_TURN_UP);

        defenseUtility(map, "Provoke", DefenseUtilityMode.PROVOKE, false);
        defenseUtility(map, "ProvokeRandom", DefenseUtilityMode.PROVOKE, true);
        defenseUtility(map, "Invincible", DefenseUtilityMode.INVINCIBLE, false);
        defenseUtility(map, "InvincibleRandom", DefenseUtilityMode.INVINCIBLE, true);
        defenseUtility(map, "SuperIllusion", DefenseUtilityMode.SUPER_ILLUSION, false);
        defenseUtility(map, "SuperAvoidance", DefenseUtilityMode.SUPER_AVOIDANCE, false);
        defenseUtility(map, "Immortality", DefenseUtilityMode.IMMORTALITY, false);
        defenseUtility(map, "ImmortalityDp", DefenseUtilityMode.IMMORTALITY_DP, false);
        defenseUtility(map, "Cover", DefenseUtilityMode.COVER, false);
        defenseUtility(map, "SuperCover", DefenseUtilityMode.SUPER_COVER, false);
        defenseUtility(map, "DebuffGuard", DefenseUtilityMode.DEBUFF_GUARD, false);
        defenseUtility(map, "TakenDamageLimit", DefenseUtilityMode.TAKEN_DAMAGE_LIMIT, false);
        defenseUtility(map, "BreakGuard", DefenseUtilityMode.BREAK_GUARD, false);
        defenseUtility(map, "Dodge", DefenseUtilityMode.DODGE, false);
        defenseUtility(map, "Barrier", DefenseUtilityMode.BARRIER, false);
        defenseUtility(map, "ForceOneDamageByHit", DefenseUtilityMode.FORCE_ONE_DAMAGE_BY_HIT, false);
        defenseUtility(map, "EAGuard", DefenseUtilityMode.EA_GUARD, false);

        Set<String> ailments = Set.of(
                "StunRandom", "SuperStun", "BindRandom", "Confusion", "ConfusionRandom", "Imprison",
                "ImprisonRandom", "Virus", "VirusRandom", "Illusion", "IllusionRandom", "Recoil",
                "RecoilRandom", "Misfortune", "Restraint", "RestraintRandom", "ContinuousHpDamageValue",
                "ContinuousHpDamageRate", "ContinuousDpDamageValue", "ContinuousDpDamageRate",
                "ContinuousDamageValue", "ContinuousDamageRate", "GrowlDebuff", "MTennePotionDebuff",
                "Fatigue", "CrazyKnockerDebuff", "FearOfDevil", "BIYamawakiEnemyServant", "Disaster",
                "Undermine", "Infantilized", "Venom", "Pressure", "Hold", "Collapse", "FaintRandom");
        for (String ailment : ailments) {
            boolean random = ailment.endsWith("Random");
            String key = random ? ailment.substring(0, ailment.length() - 6) : ailment;
            map.put(ailment, new EffectPrimitive.StatusAilment(ailment, key, random));
        }
        map.put("RemoveSpecialStatus", new EffectPrimitive.DispelEffect(
                "RemoveSpecialStatus", DispelMode.REMOVE_SPECIAL_STATUS));
        map.put("RemoveBuff", new EffectPrimitive.DispelEffect("RemoveBuff", DispelMode.REMOVE_BUFF));
        map.put("RemoveDebuff", new EffectPrimitive.DispelEffect("RemoveDebuff", DispelMode.REMOVE_DEBUFF));
        skillCount(map, "SkillLimitCountUp", SkillCountMode.LIMIT_COUNT_UP);
        skillCount(map, "HealSkillUsedCount", SkillCountMode.HEAL_USED_COUNT);
        skillCount(map, "ConsumeSkillUsedCount", SkillCountMode.CONSUME_USED_COUNT);
        skillCount(map, "SpecialCommandCountUp", SkillCountMode.SPECIAL_COMMAND_COUNT_UP);
        skillCount(map, "ExtraSkillUsedCountUp", SkillCountMode.EXTRA_SKILL_USED_COUNT_UP);

        for (String trigger : Set.of(
                "AdditionalHitOnBreaking", "AdditionalHitOnRemovingBuff", "AdditionalHitOnExtraSkill",
                "AdditionalHitOnAttacked", "AdditionalHitOnKill", "AdditionalHitOnKillCount",
                "AdditionalHitOnHealedSpWithoutSelfHeal", "AdditionalHitOnPursuit", "AdditionalHitOnZone",
                "AdditionalHitOnSpecifiedSkill", "AdditionalHitOnOverDrivePointDownSkill",
                "AdditionalHitOnWeak", "AdditionalHitOnHealedDpEnemy", "AdditionalHitOnRemovingDebuff",
                "AdditionalHitOnAttacking", "AdditionalHitOnExtraSkillAll", "AdditionalHitOnConsumeTokenAll",
                "AdditionalHitOnTokenSetAll", "AdditionalHitOnDebuff")) {
            map.put(trigger, new EffectPrimitive.AdditionalHitTrigger(
                    trigger, trigger.substring("AdditionalHitOn".length())));
        }
        form(map, "SkillRandom", SkillFormMode.SKILL_RANDOM);
        form(map, "SkillCondition", SkillFormMode.SKILL_CONDITION);
        form(map, "SkillSwitch", SkillFormMode.SKILL_SWITCH);
        form(map, "ReplaceNormalSkill", SkillFormMode.REPLACE_NORMAL_SKILL);
        form(map, "ReplacePursuit", SkillFormMode.REPLACE_PURSUIT);
        enemy(map, "Summon", EnemyGimmickMode.SUMMON);
        enemy(map, "ReviveEShield", EnemyGimmickMode.REVIVE_ESHIELD);
        enemy(map, "IgnoreEShieldElement", EnemyGimmickMode.IGNORE_ESHIELD_ELEMENT);
        enemy(map, "HealEShield", EnemyGimmickMode.HEAL_ESHIELD);
        enemy(map, "CountDownStart", EnemyGimmickMode.COUNTDOWN_START);

        this.mappings = Map.copyOf(map);
    }

    public Optional<EffectPrimitive> map(String skillType) {
        if (skillType == null || skillType.isBlank()) {
            return Optional.empty();
        }
        return Optional.ofNullable(mappings.get(skillType));
    }

    public Set<String> mappedSkillTypes() {
        return mappings.keySet();
    }

    public List<StatefulMechanicEntry> collectStatefulMechanics(Map<String, List<String>> samples) {
        return mappings.entrySet().stream()
                .filter(entry -> isStateful(entry.getValue()))
                .map(entry -> new StatefulMechanicEntry(
                        entry.getKey(),
                        entry.getValue().getClass().getSimpleName(),
                        "需在战斗状态机中维护状态、触发条件与生命周期",
                        samples == null ? List.of() : samples.getOrDefault(entry.getKey(), List.of())))
                .toList();
    }

    private static boolean isStateful(EffectPrimitive primitive) {
        return primitive instanceof EffectPrimitive.TokenEffect
                || primitive instanceof EffectPrimitive.ChargeModifier
                || primitive instanceof EffectPrimitive.ZoneEffect
                || primitive instanceof EffectPrimitive.ResourceGaugeBuff
                || primitive instanceof EffectPrimitive.AdditionalHitTrigger
                || primitive instanceof EffectPrimitive.SkillFormControl
                || primitive instanceof EffectPrimitive.EnemyShieldAndSummon;
    }

    private static EffectPrimitive noOp(String type, NoOpReason reason) {
        return new EffectPrimitive.ExplicitNoOp(type, reason);
    }

    private static void attack(Map<String, EffectPrimitive> map, String type, AttackVariant variant) {
        map.put(type, new EffectPrimitive.SkillAttack(type, variant));
    }

    private static void heal(Map<String, EffectPrimitive> map, String type, HealDpMode mode, boolean random) {
        map.put(type, new EffectPrimitive.HealDp(type, mode, random));
    }

    private static void sp(Map<String, EffectPrimitive> map, String type, SpModifyMode mode, boolean random) {
        map.put(type, new EffectPrimitive.ModifySp(type, mode, random));
    }

    private static void od(Map<String, EffectPrimitive> map, String type, OdModifyMode mode, boolean random) {
        map.put(type, new EffectPrimitive.ModifyOverDrive(type, mode, random));
    }

    private static void attackMod(Map<String, EffectPrimitive> map, String type, AttackModMode mode, boolean random) {
        map.put(type, new EffectPrimitive.AttackModifier(type, mode, random));
    }

    private static void defenseMod(Map<String, EffectPrimitive> map, String type, DefenseModMode mode,
            boolean random) {
        map.put(type, new EffectPrimitive.DefenseModifier(type, mode, random));
    }

    private static void critical(Map<String, EffectPrimitive> map, String type, CritModMode mode, boolean random) {
        map.put(type, new EffectPrimitive.CriticalModifier(type, mode, random));
    }

    private static void zone(Map<String, EffectPrimitive> map, String type, ZoneModMode mode, boolean random) {
        map.put(type, new EffectPrimitive.ZoneEffect(type, mode, random));
    }

    private static void resist(Map<String, EffectPrimitive> map, String type, ResistModMode mode, boolean random) {
        map.put(type, new EffectPrimitive.WeaknessAndResistModifier(type, mode, random));
    }

    private static void destruction(Map<String, EffectPrimitive> map, String type, DestructionModMode mode,
            boolean random) {
        map.put(type, new EffectPrimitive.DestructionRateModifier(type, mode, random));
    }

    private static void extraTurn(Map<String, EffectPrimitive> map, String type, ExtraTurnMode mode,
            boolean random) {
        map.put(type, new EffectPrimitive.AdditionalTurnEffect(type, mode, random));
    }

    private static void token(Map<String, EffectPrimitive> map, String type, TokenModMode mode) {
        map.put(type, new EffectPrimitive.TokenEffect(type, mode));
    }

    private static void stat(Map<String, EffectPrimitive> map, String prefix, StatTarget target) {
        for (boolean up : new boolean[] {true, false}) {
            for (boolean rate : new boolean[] {false, true}) {
                String type = prefix + (up ? "Up" : "Down") + (rate ? "Rate" : "Value");
                map.put(type, new EffectPrimitive.StatParamModifier(type, target, up, rate, ""));
            }
        }
    }

    private static void amplifier(Map<String, EffectPrimitive> map, String type, AmplifierMode mode) {
        map.put(type, new EffectPrimitive.BuffDebuffAmplifier(type, mode));
    }

    private static void defenseUtility(Map<String, EffectPrimitive> map, String type, DefenseUtilityMode mode,
            boolean random) {
        map.put(type, new EffectPrimitive.DefenseUtility(type, mode, random));
    }

    private static void skillCount(Map<String, EffectPrimitive> map, String type, SkillCountMode mode) {
        map.put(type, new EffectPrimitive.SkillCountModifier(type, mode));
    }

    private static void form(Map<String, EffectPrimitive> map, String type, SkillFormMode mode) {
        map.put(type, new EffectPrimitive.SkillFormControl(type, mode));
    }

    private static void enemy(Map<String, EffectPrimitive> map, String type, EnemyGimmickMode mode) {
        map.put(type, new EffectPrimitive.EnemyShieldAndSummon(type, mode));
    }
}
