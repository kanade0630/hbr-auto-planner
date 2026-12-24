package com.hbr.planner.model.ir;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;

/**
 * 技能效果原子（Effect Primitive）密封接口。
 *
 * <p>该接口覆盖全量 337 种 {@code skill_type} 的编译结果，共 28 个变体。
 * 每个变体都是一个不可变 Record，并在紧凑构造器中校验关键参数非空。
 *
 * <p>JSON 序列化通过 {@code kind} 鉴别器字段区分变体，名称与嵌套 Record 的简单类名一致。
 */
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.PROPERTY, property = "kind")
@JsonSubTypes({
        @JsonSubTypes.Type(value = EffectPrimitive.NormalAttack.class, name = "NormalAttack"),
        @JsonSubTypes.Type(value = EffectPrimitive.SkillAttack.class, name = "SkillAttack"),
        @JsonSubTypes.Type(value = EffectPrimitive.HealDp.class, name = "HealDp"),
        @JsonSubTypes.Type(value = EffectPrimitive.ModifySp.class, name = "ModifySp"),
        @JsonSubTypes.Type(value = EffectPrimitive.ModifyEp.class, name = "ModifyEp"),
        @JsonSubTypes.Type(value = EffectPrimitive.ModifyOverDrive.class, name = "ModifyOverDrive"),
        @JsonSubTypes.Type(value = EffectPrimitive.AttackModifier.class, name = "AttackModifier"),
        @JsonSubTypes.Type(value = EffectPrimitive.DefenseModifier.class, name = "DefenseModifier"),
        @JsonSubTypes.Type(value = EffectPrimitive.CriticalModifier.class, name = "CriticalModifier"),
        @JsonSubTypes.Type(value = EffectPrimitive.MindEyeModifier.class, name = "MindEyeModifier"),
        @JsonSubTypes.Type(value = EffectPrimitive.ChargeModifier.class, name = "ChargeModifier"),
        @JsonSubTypes.Type(value = EffectPrimitive.FunnelEffect.class, name = "FunnelEffect"),
        @JsonSubTypes.Type(value = EffectPrimitive.ZoneEffect.class, name = "ZoneEffect"),
        @JsonSubTypes.Type(value = EffectPrimitive.WeaknessAndResistModifier.class,
                name = "WeaknessAndResistModifier"),
        @JsonSubTypes.Type(value = EffectPrimitive.DestructionRateModifier.class,
                name = "DestructionRateModifier"),
        @JsonSubTypes.Type(value = EffectPrimitive.AdditionalTurnEffect.class, name = "AdditionalTurnEffect"),
        @JsonSubTypes.Type(value = EffectPrimitive.TokenEffect.class, name = "TokenEffect"),
        @JsonSubTypes.Type(value = EffectPrimitive.ResourceGaugeBuff.class, name = "ResourceGaugeBuff"),
        @JsonSubTypes.Type(value = EffectPrimitive.StatParamModifier.class, name = "StatParamModifier"),
        @JsonSubTypes.Type(value = EffectPrimitive.BuffDebuffAmplifier.class, name = "BuffDebuffAmplifier"),
        @JsonSubTypes.Type(value = EffectPrimitive.DefenseUtility.class, name = "DefenseUtility"),
        @JsonSubTypes.Type(value = EffectPrimitive.StatusAilment.class, name = "StatusAilment"),
        @JsonSubTypes.Type(value = EffectPrimitive.DispelEffect.class, name = "DispelEffect"),
        @JsonSubTypes.Type(value = EffectPrimitive.SkillCountModifier.class, name = "SkillCountModifier"),
        @JsonSubTypes.Type(value = EffectPrimitive.AdditionalHitTrigger.class, name = "AdditionalHitTrigger"),
        @JsonSubTypes.Type(value = EffectPrimitive.SkillFormControl.class, name = "SkillFormControl"),
        @JsonSubTypes.Type(value = EffectPrimitive.EnemyShieldAndSummon.class, name = "EnemyShieldAndSummon"),
        @JsonSubTypes.Type(value = EffectPrimitive.ExplicitNoOp.class, name = "ExplicitNoOp")
})
public sealed interface EffectPrimitive
        permits EffectPrimitive.NormalAttack,
                EffectPrimitive.SkillAttack,
                EffectPrimitive.HealDp,
                EffectPrimitive.ModifySp,
                EffectPrimitive.ModifyEp,
                EffectPrimitive.ModifyOverDrive,
                EffectPrimitive.AttackModifier,
                EffectPrimitive.DefenseModifier,
                EffectPrimitive.CriticalModifier,
                EffectPrimitive.MindEyeModifier,
                EffectPrimitive.ChargeModifier,
                EffectPrimitive.FunnelEffect,
                EffectPrimitive.ZoneEffect,
                EffectPrimitive.WeaknessAndResistModifier,
                EffectPrimitive.DestructionRateModifier,
                EffectPrimitive.AdditionalTurnEffect,
                EffectPrimitive.TokenEffect,
                EffectPrimitive.ResourceGaugeBuff,
                EffectPrimitive.StatParamModifier,
                EffectPrimitive.BuffDebuffAmplifier,
                EffectPrimitive.DefenseUtility,
                EffectPrimitive.StatusAilment,
                EffectPrimitive.DispelEffect,
                EffectPrimitive.SkillCountModifier,
                EffectPrimitive.AdditionalHitTrigger,
                EffectPrimitive.SkillFormControl,
                EffectPrimitive.EnemyShieldAndSummon,
                EffectPrimitive.ExplicitNoOp {

    /**
     * 返回该原子效果来源的原始 {@code skill_type}。
     *
     * @return 原始 {@code skill_type}，永不为 {@code null}
     */
    String sourceSkillType();

    /**
     * 普通攻击。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     */
    record NormalAttack(String sourceSkillType) implements EffectPrimitive {

        public NormalAttack {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
        }
    }

    /**
     * 技能攻击。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param variant         攻击变体
     */
    record SkillAttack(String sourceSkillType, AttackVariant variant) implements EffectPrimitive {

        public SkillAttack {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            variant = IrCollections.requireNonNull(variant, "variant 不能为空");
        }
    }

    /**
     * DP 回复。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            回复模式
     * @param random          是否随机
     */
    record HealDp(String sourceSkillType, HealDpMode mode, boolean random) implements EffectPrimitive {

        public HealDp {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * SP 增减。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            增减模式
     * @param random          是否随机
     */
    record ModifySp(String sourceSkillType, SpModifyMode mode, boolean random) implements EffectPrimitive {

        public ModifySp {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * EP 增减。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            增减模式
     */
    record ModifyEp(String sourceSkillType, EpModifyMode mode) implements EffectPrimitive {

        public ModifyEp {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 超越（OverDrive）槽增减。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            增减模式
     * @param random          是否随机
     */
    record ModifyOverDrive(String sourceSkillType, OdModifyMode mode, boolean random) implements EffectPrimitive {

        public ModifyOverDrive {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 攻击修正。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            修正模式
     * @param random          是否随机
     */
    record AttackModifier(String sourceSkillType, AttackModMode mode, boolean random) implements EffectPrimitive {

        public AttackModifier {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 防御修正。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            修正模式
     * @param random          是否随机
     */
    record DefenseModifier(String sourceSkillType, DefenseModMode mode, boolean random) implements EffectPrimitive {

        public DefenseModifier {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 暴击修正。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            修正模式
     * @param random          是否随机
     */
    record CriticalModifier(String sourceSkillType, CritModMode mode, boolean random) implements EffectPrimitive {

        public CriticalModifier {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 心眼修正。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     */
    record MindEyeModifier(String sourceSkillType) implements EffectPrimitive {

        public MindEyeModifier {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
        }
    }

    /**
     * 蓄力修正。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            蓄力模式
     */
    record ChargeModifier(String sourceSkillType, ChargeModMode mode) implements EffectPrimitive {

        public ChargeModifier {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 浮游炮（Funnel）效果。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param random          是否随机
     */
    record FunnelEffect(String sourceSkillType, boolean random) implements EffectPrimitive {

        public FunnelEffect {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
        }
    }

    /**
     * 领域（Zone）效果。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            领域模式
     * @param random          是否随机
     */
    record ZoneEffect(String sourceSkillType, ZoneModMode mode, boolean random) implements EffectPrimitive {

        public ZoneEffect {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 弱点与耐性修正。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            修正模式
     * @param random          是否随机
     */
    record WeaknessAndResistModifier(String sourceSkillType, ResistModMode mode, boolean random)
            implements EffectPrimitive {

        public WeaknessAndResistModifier {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 破坏率修正。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            修正模式
     * @param random          是否随机
     */
    record DestructionRateModifier(String sourceSkillType, DestructionModMode mode, boolean random)
            implements EffectPrimitive {

        public DestructionRateModifier {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 追加回合效果。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            追加回合模式
     * @param random          是否随机
     */
    record AdditionalTurnEffect(String sourceSkillType, ExtraTurnMode mode, boolean random)
            implements EffectPrimitive {

        public AdditionalTurnEffect {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * Token 效果。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            Token 模式
     */
    record TokenEffect(String sourceSkillType, TokenModMode mode) implements EffectPrimitive {

        public TokenEffect {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 资源槽增益。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param gaugeKey        资源槽键
     */
    record ResourceGaugeBuff(String sourceSkillType, String gaugeKey) implements EffectPrimitive {

        public ResourceGaugeBuff {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            gaugeKey = IrCollections.requireNonNull(gaugeKey, "gaugeKey 不能为空");
        }
    }

    /**
     * 能力参数修正。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param stat            目标属性
     * @param increase        是否为提升
     * @param percentage      是否按百分比结算
     * @param scalingHint     缩放提示，允许为 {@code null}（规范化为空串）
     */
    record StatParamModifier(
            String sourceSkillType,
            StatTarget stat,
            boolean increase,
            boolean percentage,
            String scalingHint) implements EffectPrimitive {

        public StatParamModifier {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            stat = IrCollections.requireNonNull(stat, "stat 不能为空");
            scalingHint = IrCollections.emptyIfNull(scalingHint);
        }
    }

    /**
     * 增益/减益放大器。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            放大模式
     */
    record BuffDebuffAmplifier(String sourceSkillType, AmplifierMode mode) implements EffectPrimitive {

        public BuffDebuffAmplifier {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 防御辅助效果。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            防御辅助模式
     * @param random          是否随机
     */
    record DefenseUtility(String sourceSkillType, DefenseUtilityMode mode, boolean random)
            implements EffectPrimitive {

        public DefenseUtility {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 异常状态。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param ailmentKey      异常状态键
     * @param random          是否随机
     */
    record StatusAilment(String sourceSkillType, String ailmentKey, boolean random) implements EffectPrimitive {

        public StatusAilment {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            ailmentKey = IrCollections.requireNonNull(ailmentKey, "ailmentKey 不能为空");
        }
    }

    /**
     * 驱散效果。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            驱散模式
     */
    record DispelEffect(String sourceSkillType, DispelMode mode) implements EffectPrimitive {

        public DispelEffect {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 技能次数修正。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            次数修正模式
     */
    record SkillCountModifier(String sourceSkillType, SkillCountMode mode) implements EffectPrimitive {

        public SkillCountModifier {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 追加命中触发器。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param triggerEvent    触发事件键
     */
    record AdditionalHitTrigger(String sourceSkillType, String triggerEvent) implements EffectPrimitive {

        public AdditionalHitTrigger {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            triggerEvent = IrCollections.requireNonNull(triggerEvent, "triggerEvent 不能为空");
        }
    }

    /**
     * 技能形态控制。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            形态控制模式
     */
    record SkillFormControl(String sourceSkillType, SkillFormMode mode) implements EffectPrimitive {

        public SkillFormControl {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 敌方护盾与召唤。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param mode            敌方机关模式
     */
    record EnemyShieldAndSummon(String sourceSkillType, EnemyGimmickMode mode) implements EffectPrimitive {

        public EnemyShieldAndSummon {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            mode = IrCollections.requireNonNull(mode, "mode 不能为空");
        }
    }

    /**
     * 显式空操作。
     *
     * @param sourceSkillType 来源 {@code skill_type}
     * @param reason          空操作原因
     */
    record ExplicitNoOp(String sourceSkillType, NoOpReason reason) implements EffectPrimitive {

        public ExplicitNoOp {
            sourceSkillType = IrCollections.requireNonNull(sourceSkillType, "sourceSkillType 不能为空");
            reason = IrCollections.requireNonNull(reason, "reason 不能为空");
        }
    }
}
