package com.hbr.planner.simulator;

import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.EffectPrimitive;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 元素超越量表（Element Transcendence Gauge）机制配置。
 *
 * <p>规则摘要（对应游戏内五属性超越量表与「爆裂」机制）：
 * <ul>
 *   <li>初期值：部队内对应属性成员数 × 15%（上限 100%）。</li>
 *   <li>充能：对应属性战术型态每次行动 +4%（并支持 {@code ElementGaugeUp} 技能/被动直接增量）。</li>
 *   <li>首次累积至 100%：OD 量表立即 +100%（整场仅触发一次），并使对应属性成员与对应属性攻击整场进入强化/爆裂状态：
 *       被动加攻 +300%、破坏率上升量 +10%、攻击力上升技能效果量 +20%、减益型技能效果量 +20%；
 *       对应属性攻击进入「爆裂」：必定暴击、普通暴击伤害 +100%、破坏率上限最高 +300%（与强击破/超倒下上限提升互斥不叠加）。</li>
 * </ul>
 *
 * @param element      生效的超越量表元素属性（Fire/Ice/Thunder/Light/Dark）；为空白表示未启用
 * @param initialGauge 初始超越量表进度（0 ~ 100）
 */
public record ElementTranscendenceConfig(String element, double initialGauge) {

    /** 未启用元素超越量表的默认空配置。 */
    public static final ElementTranscendenceConfig NONE = new ElementTranscendenceConfig("", 0.0);

    /** 超越量表上限（100%）。 */
    public static final double MAX_GAUGE = 100.0;

    /** 每名对应属性成员提供的初始超越量表进度（15%）。 */
    public static final double INITIAL_GAIN_PER_MEMBER = 15.0;

    /** 对应属性战术型态每次行动的超越量表增量（4%）。 */
    public static final double ACTION_GAIN = 4.0;

    /** 首次满 100% 时回复的 OD 槽量（+100%）。 */
    public static final double FULL_OD_BONUS = 100.0;

    /** 满 100% 后对应属性成员的被动攻击力加成（+300%）。 */
    public static final double PASSIVE_ATK_BONUS = 300.0;

    /** 满 100% 后对应属性成员的破坏率上升量加成（+10%，小数口径 0.10）。 */
    public static final double BREAK_RATE_GAIN_BONUS = 0.10;

    /** 满 100% 后对应属性成员施放攻击力上升技能的效果量加成（+20%，小数口径 0.20）。 */
    public static final double ATTACK_BUFF_POTENCY_BONUS = 0.20;

    /** 满 100% 后对应属性成员施放减益型技能的效果量加成（+20%，小数口径 0.20）。 */
    public static final double DEBUFF_POTENCY_BONUS = 0.20;

    /** 爆裂状态对对应属性攻击提供的普通暴击伤害加成（+100 百分点）。 */
    public static final double BURST_CRIT_DAMAGE_BONUS = 100.0;

    /** 爆裂状态对对应属性攻击提供的破坏率上限加成（+300%，小数口径 3.0，不与强击破/超倒下叠加）。 */
    public static final double BURST_BREAK_RATE_CAP_BONUS = 3.0;

    private static final Pattern ELEMENT_COND_PATTERN =
            Pattern.compile("Is(?:Weak|Nature)Element\\((Fire|Ice|Thunder|Light|Dark)\\)", Pattern.CASE_INSENSITIVE);

    public ElementTranscendenceConfig {
        element = element == null ? "" : element.trim();
        if (!Double.isFinite(initialGauge) || initialGauge < 0.0) {
            throw new IllegalArgumentException("initialGauge 必须为非负有限数值: " + initialGauge);
        }
        initialGauge = Math.min(MAX_GAUGE, initialGauge);
    }

    /** 判断元素超越量表机制是否已启用。 */
    public boolean isActive() {
        return !element.isBlank();
    }

    /** 判断指定元素名是否匹配当前超越量表属性。 */
    public boolean matchesElement(String candidate) {
        return isActive() && candidate != null && element.equalsIgnoreCase(candidate.trim());
    }

    /** 返回当前超越量表属性对应的状态位掩码。 */
    public int elementMask() {
        return isActive() ? StatusCatalog.elementMaskFromName(element) : 0;
    }

    /**
     * 按队伍当前生效被动自动识别是否启用元素超越量表，并按同属性人数 × 15% 计算初期值。
     *
     * <p>识别来源：
     * <ol>
     *   <li>携带 {@code ElementGaugeUp} 部位的被动；</li>
     *   <li>统帅（Admiral）元素守护/超越开启被动（{@code BorderRefPDownByAdmiral}，如 {@code Passive.Turn_ElementGuard04}）。</li>
     * </ol>
     */
    public static ElementTranscendenceConfig detectFromParty(List<PartyMember> party) {
        if (party == null || party.isEmpty()) {
            return NONE;
        }
        String detectedElement = "";
        for (int i = 0; i < party.size() && detectedElement.isBlank(); i++) {
            PartyMember member = party.get(i);
            List<CompiledPassive> passives = PassiveTriggerSupport.activePassives(member);
            for (int pIdx = 0; pIdx < passives.size() && detectedElement.isBlank(); pIdx++) {
                CompiledPassive passive = passives.get(pIdx);
                for (int partIdx = 0; partIdx < passive.parts().size(); partIdx++) {
                    CompiledSkillPart part = passive.parts().get(partIdx);
                    boolean isElementGaugeTrigger =
                            (part.primitive() instanceof EffectPrimitive.ResourceGaugeBuff gauge
                                    && "ElementGaugeUp".equalsIgnoreCase(gauge.gaugeKey()))
                            || (part.primitive() instanceof EffectPrimitive.DefenseModifier def
                                    && "BorderRefPDownByAdmiral".equalsIgnoreCase(def.sourceSkillType()));
                    if (isElementGaugeTrigger) {
                        detectedElement = resolveElementFromPartOrMember(part, member);
                        if (!detectedElement.isBlank()) {
                            break;
                        }
                    }
                }
            }
        }
        if (detectedElement.isBlank()) {
            return NONE;
        }
        int matchingCount = 0;
        for (int i = 0; i < party.size(); i++) {
            if (detectedElement.equalsIgnoreCase(party.get(i).element())) {
                matchingCount++;
            }
        }
        double initial = Math.min(MAX_GAUGE, matchingCount * INITIAL_GAIN_PER_MEMBER);
        return new ElementTranscendenceConfig(detectedElement, initial);
    }

    private static String resolveElementFromPartOrMember(CompiledSkillPart part, PartyMember member) {
        if (part.elements() != null) {
            for (int i = 0; i < part.elements().size(); i++) {
                String candidate = part.elements().get(i);
                if (candidate != null && !candidate.isBlank() && StatusCatalog.elementMaskFromName(candidate) != 0) {
                    return candidate.trim();
                }
            }
        }
        if (part.targetCondition() != null && !part.targetCondition().isBlank()) {
            Matcher matcher = ELEMENT_COND_PATTERN.matcher(part.targetCondition());
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        if (member != null && member.element() != null && StatusCatalog.elementMaskFromName(member.element()) != 0) {
            return member.element().trim();
        }
        return "";
    }
}
