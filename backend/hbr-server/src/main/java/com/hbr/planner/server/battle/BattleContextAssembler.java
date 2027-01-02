package com.hbr.planner.server.battle;

import com.hbr.planner.core.damage.EquipmentConfig;
import com.hbr.planner.core.stat.BaseStatCalculator;
import com.hbr.planner.core.stat.BiasStats;
import com.hbr.planner.core.stat.SixStats;
import com.hbr.planner.dsl.BattleDslEvaluator;
import com.hbr.planner.dsl.BattleDslState;
import com.hbr.planner.dsl.BattleUnitView;
import com.hbr.planner.model.BattleMode;
import com.hbr.planner.model.ir.CompiledAccessory;
import com.hbr.planner.model.ir.CompiledCharacter;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledLatentAbility;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledScoreAttack;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledSkillPart;
import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.model.ir.CompiledSupportSkill;
import com.hbr.planner.model.ir.ConditionalStatBonus;
import com.hbr.planner.model.ir.DefenseUtilityMode;
import com.hbr.planner.model.ir.EffectPrimitive;
import com.hbr.planner.model.ir.EffectTiming;
import com.hbr.planner.model.ir.EnemyGimmickMode;
import com.hbr.planner.model.ir.OdModifyMode;
import com.hbr.planner.model.ir.RoleAbilityIr;
import com.hbr.planner.model.ir.ScoreAttackBattleIr;
import com.hbr.planner.model.ir.ScoreAttackOdOverrideIr;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.server.data.MasterDataRegistry;
import com.hbr.planner.server.web.CatalogController;
import com.hbr.planner.server.web.CatalogLatentAbilityDto;
import com.hbr.planner.server.web.CatalogPassiveOptionDto;
import com.hbr.planner.server.web.CatalogRoleAbilityDto;
import com.hbr.planner.simulator.BattleContext;
import com.hbr.planner.simulator.ElementTranscendenceConfig;
import com.hbr.planner.simulator.EnemySetup;
import com.hbr.planner.simulator.IncomingDamageMode;
import com.hbr.planner.simulator.MemberStats;
import com.hbr.planner.simulator.OrbEnhancementConfig;
import com.hbr.planner.simulator.PartyMember;
import com.hbr.planner.simulator.ProbabilisticMode;
import com.hbr.planner.simulator.SkillLoadout;
import com.hbr.planner.simulator.SynchroConfig;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 将接口请求装配为战斗模拟上下文。 */
@Component
public class BattleContextAssembler {

    private static final String STYLE = "STYLE";
    private static final String GENERALIZED = "GENERALIZED";
    private static final String MASTER = "MASTER";
    private static final String ORB = "ORB";
    private static final BattleDslEvaluator DSL_EVALUATOR = new BattleDslEvaluator();
    private static final Set<String> VOID_ELEMENTS =
            Set.of("Void", "Fire", "Ice", "Thunder", "Light", "Dark");

    private final MasterDataRegistry registry;

    public BattleContextAssembler(MasterDataRegistry registry) {
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /** 严格模式装配完整战斗上下文，要求至少 1 名已配置成员且其六维与 DP/HP 齐全。 */
    public BattleContext assemble(BattleSetupRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("setup 不能为空");
        }
        BattleMode mode = request.mode() == null ? BattleMode.NORMAL : request.mode();
        int maxTurns = request.maxTurns() == null ? 10 : request.maxTurns();
        if (maxTurns <= 0) {
            throw new IllegalArgumentException("maxTurns 必须大于 0");
        }
        List<PartyMemberRequest> requests = request.party();
        List<PartyMember> members = assembleMembers(requests, true).stream()
                .map(AssembledMember::member)
                .toList();
        EnemySetup enemy = assembleEnemy(request.enemy(), request.scoreAttackId());
        List<EnemySetup> initialExtraEnemies = assembleInitialExtraEnemies(request.enemy(), request.scoreAttackId());
        Map<String, EnemySetup> summonCatalog = assembleSummonCatalog(enemy, initialExtraEnemies);
        List<ScoreAttackRuleIr> rules = resolveRules(request.scoreAttackId(), request.ruleIds(),
                request.ruleLabels());
        SynchroConfig synchro = resolveSynchro(request.synchro());
        IncomingDamageMode incomingDamageMode = request.incomingDamageMode() == null
                ? IncomingDamageMode.AVERAGE
                : request.incomingDamageMode();
        ProbabilisticMode probabilisticMode = request.probabilisticMode() == null
                ? ProbabilisticMode.PESSIMISTIC
                : request.probabilisticMode();
        ScoreAttackOdOverrideIr exOdOverride = resolveExOdOverride(mode, request.scoreAttackId(), request.enemy());
        return new BattleContext(mode, registry.battleConfig(), members, enemy, rules,
                registry.statusCatalog(), maxTurns, summonCatalog, synchro, incomingDamageMode,
                probabilisticMode, initialExtraEnemies,
                resolveElementTranscendence(request.elementTranscendence(), members),
                exOdOverride);
    }

    /** 在 EX 模式下按 scoreAttackId 或场次标签反查对应的 OD 覆写配置。 */
    private ScoreAttackOdOverrideIr resolveExOdOverride(
            BattleMode mode, Integer scoreAttackId, EnemySetupRequest enemyRequest) {
        if (mode != BattleMode.EX) {
            return null;
        }
        if (scoreAttackId != null) {
            return registry.findScoreAttackById(scoreAttackId)
                    .map(CompiledScoreAttack::exOdOverride)
                    .orElse(null);
        }
        if (enemyRequest != null && enemyRequest.scoreAttackBattleLabel() != null
                && !enemyRequest.scoreAttackBattleLabel().isBlank()) {
            String battleLabel = enemyRequest.scoreAttackBattleLabel().trim();
            for (CompiledScoreAttack scoreAttack : registry.currentData().scoreAttacks()) {
                for (ScoreAttackBattleIr battle : scoreAttack.battles()) {
                    if (battleLabel.equals(battle.label())) {
                        return scoreAttack.exOdOverride();
                    }
                }
            }
        }
        return null;
    }

    /** 解析请求中的元素超越量表配置；未指定元素时回退为按队伍被动自动探测。 */
    private static ElementTranscendenceConfig resolveElementTranscendence(
            ElementTranscendenceSetupRequest request, List<PartyMember> members) {
        if (request == null || request.element() == null || request.element().isBlank()) {
            return ElementTranscendenceConfig.detectFromParty(members);
        }
        double initialGauge = request.initialGauge() == null ? 0.0 : request.initialGauge();
        return new ElementTranscendenceConfig(request.element(), initialGauge);
    }

    /** 解析请求中的协战（Synchro）配置；部队标签为空时返回未启用配置。 */
    private static SynchroConfig resolveSynchro(SynchroSetupRequest synchro) {
        if (synchro == null || synchro.team() == null || synchro.team().isBlank()) {
            return SynchroConfig.NONE;
        }
        double initialGauge = synchro.initialGauge() == null ? 0.0 : synchro.initialGauge();
        return new SynchroConfig(synchro.team(), initialGauge);
    }

    private Map<String, EnemySetup> assembleSummonCatalog(
            EnemySetup mainEnemy,
            List<EnemySetup> initialExtraEnemies) {
        Map<String, EnemySetup> catalog = new LinkedHashMap<>();
        Deque<String> pending = new ArrayDeque<>();
        Set<String> seen = new LinkedHashSet<>();
        collectSummonLabels(mainEnemy.skills(), pending, seen);
        if (initialExtraEnemies != null) {
            for (EnemySetup extra : initialExtraEnemies) {
                if (extra != null) {
                    collectSummonLabels(extra.skills(), pending, seen);
                }
            }
        }
        while (!pending.isEmpty()) {
            String label = pending.poll();
            registry.findEnemyByLabel(label).ifPresent(compiled -> {
                EnemySetup setup = EnemySetup.fromCompiled(compiled);
                catalog.put(label, setup);
                collectSummonLabels(setup.skills(), pending, seen);
            });
        }
        return catalog;
    }

    private static void collectSummonLabels(
            List<CompiledSkill> skills,
            Deque<String> pending,
            Set<String> seen) {
        if (skills == null) {
            return;
        }
        for (CompiledSkill skill : skills) {
            if (skill == null) {
                continue;
            }
            for (CompiledSkillPart part : skill.preEffects()) {
                enqueueSummonLabel(part, pending, seen);
            }
            for (CompiledSkillPart part : skill.attackParts()) {
                enqueueSummonLabel(part, pending, seen);
            }
            for (CompiledSkillPart part : skill.postEffects()) {
                enqueueSummonLabel(part, pending, seen);
            }
        }
    }

    private static void enqueueSummonLabel(
            CompiledSkillPart part,
            Deque<String> pending,
            Set<String> seen) {
        if (part != null
                && part.primitive() instanceof EffectPrimitive.EnemyShieldAndSummon gimmick
                && gimmick.mode() == EnemyGimmickMode.SUMMON) {
            String label = part.summonEnemyLabel();
            if (label != null && !label.isBlank() && seen.add(label)) {
                pending.add(label);
            }
        }
    }

    /** 宽松模式装配队伍成员，供 {@code /api/v1/calc/stats} 查询面板偏向值与可用技能。 */
    public List<AssembledMember> assembleMembersForCalc(List<PartyMemberRequest> requests) {
        return assembleMembers(requests, false);
    }

    private List<AssembledMember> assembleMembers(List<PartyMemberRequest> requests, boolean strict) {
        if (requests == null || requests.isEmpty() || requests.size() > 6) {
            throw new IllegalArgumentException("party 人数必须为 1 到 6");
        }
        List<AssembledMember> result = new ArrayList<>();
        boolean hasConfiguredMember = false;
        for (int position = 0; position < requests.size(); position++) {
            AssembledMember assembled = assembleMember(requests.get(position), position, strict);
            if (isConfigured(assembled.member())) {
                hasConfiguredMember = true;
            }
            result.add(assembled);
        }
        if (strict && !hasConfiguredMember) {
            throw new IllegalArgumentException("party 至少需要 1 名已配置成员");
        }
        return List.copyOf(result);
    }

    private AssembledMember assembleMember(PartyMemberRequest request, int position, boolean strict) {
        if (request == null) {
            throw new IllegalArgumentException("party 成员不能为空");
        }
        int limitBreak = request.limitBreak() == null ? 0 : request.limitBreak();
        if (limitBreak < 0) {
            throw new IllegalArgumentException("limitBreak 不能小于 0");
        }
        CompiledStyle style = null;
        CompiledCharacter character = null;
        if (request.styleId() != null && request.styleId() > 0) {
            style = registry.findStyleById(request.styleId())
                    .orElseThrow(() -> new NoSuchElementException("未找到风格: " + request.styleId()));
            String characterLabel = request.characterLabel() == null || request.characterLabel().isBlank()
                    ? style.characterLabel() : request.characterLabel();
            character = registry.findCharacterByLabel(characterLabel)
                    .orElseThrow(() -> new NoSuchElementException("未找到角色: " + characterLabel));
        } else if (request.characterLabel() != null && !request.characterLabel().isBlank()) {
            character = registry.findCharacterByLabel(request.characterLabel())
                    .orElseThrow(() -> new NoSuchElementException("未找到角色: " + request.characterLabel()));
        }
        int index = request.index() == null ? position : request.index();
        boolean configured = style != null || character != null;
        validateMemberStats(request, index, strict, configured);

        SixStats finalStats = null;
        BiasStats biases = null;
        if (request.str() != null && request.dex() != null && request.vit() != null
                && request.spr() != null && request.intel() != null && request.luck() != null) {
            finalStats = new SixStats(request.str(), request.dex(), request.vit(),
                    request.spr(), request.intel(), request.luck());
            biases = BaseStatCalculator.calculateBiases(finalStats);
        }
        Double finalDp = request.dp();
        Double finalHp = request.hp();

        List<AvailableSkillDto> available = resolveAvailableSkills(request, style, character);
        List<CompiledSkill> resolved = resolveSkillObjects(request, style, character, available);
        String characterLabel = character == null ? "" : character.label();
        int styleId = style == null ? 0 : style.id();
        String role = style == null ? "" : style.role();
        String team = resolveTeam(style, character);
        List<String> elements = style == null ? List.of() : style.elements();
        String element = elements.isEmpty() ? "" : elements.getFirst();
        String weaponType = style == null ? "" : style.weaponType();
        EquipmentConfig equipment = equipment(request);
        List<SkillLoadout> loadouts = buildLoadouts(resolved, request.skillLevel(), limitBreak);
        List<CompiledPassive> passives = new ArrayList<>(resolvePassives(style));
        int initialSpBonus = request.initialSpBonus() == null ? 0 : request.initialSpBonus();
        boolean skipDriveEarringPassive = equipment.odEarringPercent() > 0.0;
        initialSpBonus += mergeAccessories(
                request.accessoryIds(), characterLabel, role, weaponType, elements, passives, skipDriveEarringPassive);
        // 技能栏直接携带已精通的宝玉被动（如 46450002）时，同样包装为开局生效被动以施加状态 244000209。
        for (CompiledSkill skill : resolved) {
            if (hasForceOneDamageByHit(skill) && !containsPassive(passives, skill.id())) {
                passives.add(toBattleStartPassive(skill));
            }
        }
        mergeSupportSkill(request.supportSkillId(), passives);
        mergeLatentAbilities(request.latentAbilityIds(), passives);
        mergeMasterPassives(request.masterPassiveIds(), passives);
        MemberStats stats = memberStats(finalStats, finalDp, finalHp);
        OrbEnhancementConfig orbEnhancement = new OrbEnhancementConfig(
                request.skillDamageOrb() == null ? 0 : request.skillDamageOrb(),
                request.debuffOrb() == null ? 0 : request.debuffOrb(),
                request.attackBuffOrb() == null ? 0 : request.attackBuffOrb(),
                request.healOrb() == null ? 0 : request.healOrb(),
                request.critRateOrb() == null ? 0 : request.critRateOrb(),
                request.defenseOrb() == null ? 0 : request.defenseOrb());
        PartyMember member = new PartyMember(index, characterLabel, styleId, role, element, weaponType,
                stats, loadouts, passives, equipment, limitBreak, initialSpBonus, team, elements, orbEnhancement);
        String resonanceLabel = style == null ? "" : style.resonanceLabel();
        List<CatalogPassiveOptionDto> availableMasterPassives = resolveAvailableMasterPassives(character);
        List<CatalogLatentAbilityDto> availableLatentAbilities = resolveAvailableLatentAbilities(style);
        CatalogRoleAbilityDto roleAbility = resolveRoleAbility(style);
        boolean hasDamageLimiterOrb = hasForceOneDamage(passives, resolved);
        return new AssembledMember(
                member,
                finalStats,
                finalDp,
                finalHp,
                biases,
                available,
                resolved,
                resonanceLabel,
                availableMasterPassives,
                availableLatentAbilities,
                roleAbility,
                hasDamageLimiterOrb);
    }

    /** 优先使用风格的部队标签，空白时回退到角色的部队标签。 */
    private static String resolveTeam(CompiledStyle style, CompiledCharacter character) {
        if (style != null && style.team() != null && !style.team().isBlank()) {
            return style.team();
        }
        if (character != null && character.team() != null && !character.team().isBlank()) {
            return character.team();
        }
        return "";
    }

    /** 合并饰品提供的 SP 加成（含条件加成）、固定被动、最高档随机被动及伤害值限制宝珠技能，返回累计初始 SP 加成。 */
    private int mergeAccessories(
            List<Integer> accessoryIds,
            String characterLabel,
            String role,
            String weaponType,
            List<String> elements,
            List<CompiledPassive> passives,
            boolean skipDriveEarringPassive) {
        if (accessoryIds == null || accessoryIds.isEmpty()) {
            return 0;
        }
        int spBonus = 0;
        // 构造仅含当前成员的单体 DSL 状态，用于评估饰品条件属性加成。
        BattleDslState memberDslState = buildAccessoryDslState(characterLabel, role, weaponType, elements);
        for (Integer accessoryId : accessoryIds) {
            if (accessoryId == null) {
                continue;
            }
            CompiledAccessory accessory = registry.findAccessoryById(accessoryId)
                    .orElseThrow(() -> new NoSuchElementException("未找到饰品: " + accessoryId));
            spBonus += (int) Math.round(accessory.statBonuses().getOrDefault("Sp", 0.0));
            for (ConditionalStatBonus bonus : accessory.conditionalStatBonuses()) {
                if (!"Sp".equalsIgnoreCase(bonus.type())) {
                    continue;
                }
                String condition = bonus.condition();
                if (condition == null || condition.isBlank()
                        || DSL_EVALUATOR.evaluate(condition, memberDslState)) {
                    spBonus += (int) Math.round(bonus.value());
                }
            }
            for (CompiledPassive fixedPassive : accessory.fixedPassives()) {
                if (fixedPassive == null || containsPassive(passives, fixedPassive.id())) {
                    continue;
                }
                if (skipDriveEarringPassive && isDriveEarringPassive(fixedPassive)) {
                    continue;
                }
                passives.add(fixedPassive);
            }
            if (!accessory.randomPassives().isEmpty()) {
                // 炼成饰品取最高档随机被动（如 DRIVE 耳环 +6 对应的 57005203），按 ID 去重后合入。
                CompiledPassive highestRandom = accessory.randomPassives().getLast();
                if (highestRandom != null
                        && !containsPassive(passives, highestRandom.id())
                        && !(skipDriveEarringPassive && isDriveEarringPassive(highestRandom))) {
                    passives.add(highestRandom);
                }
            }
            for (CompiledSkill orbSkill : accessory.orbSkills()) {
                if (!hasForceOneDamageByHit(orbSkill) || containsPassive(passives, orbSkill.id())) {
                    continue;
                }
                passives.add(toBattleStartPassive(orbSkill));
            }
        }
        return spBonus;
    }

    /** 判断被动是否为 DRIVE 耳环类按 hit 提升 OD 上升量的被动（防止与快捷 odEarringPercent 重复叠加）。 */
    public static boolean isDriveEarringPassive(CompiledPassive passive) {
        if (passive == null) {
            return false;
        }
        for (CompiledSkillPart part : passive.parts()) {
            if (part != null
                    && part.primitive() instanceof EffectPrimitive.ModifyOverDrive modifyOverDrive
                    && (modifyOverDrive.mode() == OdModifyMode.POINT_UP_BY_HIT
                            || "OverDrivePointUpByHit".equals(modifyOverDrive.sourceSkillType()))) {
                return true;
            }
        }
        return false;
    }

    /** 将共鸣（支援）技能包装为被动并按 ID 去重后合入列表。 */
    private void mergeSupportSkill(Integer supportSkillId, List<CompiledPassive> passives) {
        if (supportSkillId == null) {
            return;
        }
        CompiledSupportSkill supportSkill = registry.findSupportSkillById(supportSkillId)
                .orElseThrow(() -> new NoSuchElementException("未找到共鸣技能: " + supportSkillId));
        if (containsPassive(passives, supportSkill.id())) {
            return;
        }
        passives.add(new CompiledPassive(
                supportSkill.id(),
                supportSkill.label(),
                supportSkill.name(),
                supportSkill.description(),
                supportSkill.timing(),
                supportSkill.condition(),
                100,
                0,
                0,
                "",
                supportSkill.parts()));
    }

    /** 将潜能能力列表包装为被动并按 ID 去重后合入列表。 */
    private void mergeLatentAbilities(List<Integer> latentAbilityIds, List<CompiledPassive> passives) {
        if (latentAbilityIds == null || latentAbilityIds.isEmpty()) {
            return;
        }
        for (Integer latentId : latentAbilityIds) {
            if (latentId == null) {
                continue;
            }
            CompiledLatentAbility latent = registry.findLatentAbilityById(latentId)
                    .orElseThrow(() -> new NoSuchElementException("未找到潜能能力: " + latentId));
            if (containsPassive(passives, latent.id())) {
                continue;
            }
            passives.add(new CompiledPassive(
                    latent.id(),
                    latent.label(),
                    latent.name(),
                    latent.description(),
                    latent.timing(),
                    latent.condition(),
                    100,
                    latent.limit(),
                    0,
                    "",
                    latent.parts()));
        }
    }

    /** 查找并按 ID 去重后合入角色精通被动。 */
    private void mergeMasterPassives(List<Integer> masterPassiveIds, List<CompiledPassive> passives) {
        if (masterPassiveIds == null || masterPassiveIds.isEmpty()) {
            return;
        }
        for (Integer masterPassiveId : masterPassiveIds) {
            if (masterPassiveId == null) {
                continue;
            }
            CompiledPassive masterPassive = registry.findMasterPassiveById(masterPassiveId)
                    .orElseThrow(() -> new NoSuchElementException("未找到精通被动: " + masterPassiveId));
            if (containsPassive(passives, masterPassive.id())) {
                continue;
            }
            passives.add(masterPassive);
        }
    }

    /** 判断宝玉技能是否携带「伤害值限制」能力部位。 */
    public static boolean hasForceOneDamageByHit(CompiledSkill orbSkill) {
        if (orbSkill == null) {
            return false;
        }
        return containsForceOneDamagePart(orbSkill.preEffects())
                || containsForceOneDamagePart(orbSkill.attackParts())
                || containsForceOneDamagePart(orbSkill.postEffects());
    }

    /** 判断成员已装配被动或技能是否包含「伤害值限制」能力部位。 */
    private static boolean hasForceOneDamage(List<CompiledPassive> passives, List<CompiledSkill> skills) {
        for (CompiledPassive passive : passives) {
            if (passive != null && containsForceOneDamagePart(passive.parts())) {
                return true;
            }
        }
        for (CompiledSkill skill : skills) {
            if (hasForceOneDamageByHit(skill)) {
                return true;
            }
        }
        return false;
    }

    private static boolean containsForceOneDamagePart(List<CompiledSkillPart> parts) {
        if (parts == null) {
            return false;
        }
        for (CompiledSkillPart part : parts) {
            if (part != null
                    && part.primitive() instanceof EffectPrimitive.DefenseUtility utility
                    && utility.mode() == DefenseUtilityMode.FORCE_ONE_DAMAGE_BY_HIT) {
                return true;
            }
        }
        return false;
    }

    /** 将角色精通被动列表映射为 DTO。 */
    private static List<CatalogPassiveOptionDto> resolveAvailableMasterPassives(CompiledCharacter character) {
        if (character == null || character.masterPassives().isEmpty()) {
            return List.of();
        }
        List<CatalogPassiveOptionDto> result = new ArrayList<>(character.masterPassives().size());
        for (CompiledPassive passive : character.masterPassives()) {
            if (passive != null) {
                result.add(CatalogController.toPassiveOptionDto(passive));
            }
        }
        return List.copyOf(result);
    }

    /** 构造可选潜能能力列表：当前风格推荐项置前，随后追加全部通用潜能能力（按 ID 去重）。 */
    private List<CatalogLatentAbilityDto> resolveAvailableLatentAbilities(CompiledStyle style) {
        Map<Integer, CatalogLatentAbilityDto> ordered = new LinkedHashMap<>();
        List<CompiledLatentAbility> allLatents = registry.currentData().latentAbilities();
        if (style != null) {
            for (Integer latentId : style.latentAbilityIds()) {
                if (latentId == null) {
                    continue;
                }
                registry.findLatentAbilityById(latentId).ifPresent(latent ->
                        ordered.putIfAbsent(latent.id(), CatalogController.toLatentAbilityDto(latent, true)));
            }
            String styleLabel = style.label();
            if (!styleLabel.isBlank()) {
                for (CompiledLatentAbility latent : allLatents) {
                    if (latent != null && styleLabel.equals(latent.styleLabel())) {
                        ordered.putIfAbsent(latent.id(), CatalogController.toLatentAbilityDto(latent, true));
                    }
                }
            }
        }
        for (CompiledLatentAbility latent : allLatents) {
            if (latent != null && (latent.styleLabel() == null || latent.styleLabel().isBlank())) {
                ordered.putIfAbsent(latent.id(), CatalogController.toLatentAbilityDto(latent, false));
            }
        }
        return List.copyOf(ordered.values());
    }

    /** 解析当前风格关联的角色职能能力元数据；若母版未填 roleAbilityLabel 则按已知风格标签兜底。 */
    private CatalogRoleAbilityDto resolveRoleAbility(CompiledStyle style) {
        if (style == null) {
            return null;
        }
        String label = style.roleAbilityLabel();
        if (label == null || label.isBlank()) {
            label = fallbackRoleAbilityLabel(style.label());
        }
        if (label.isBlank()) {
            return null;
        }
        RoleAbilityIr ir = registry.findRoleAbilityByLabel(label).orElse(null);
        return ir == null ? null : CatalogController.toRoleAbilityDto(ir);
    }

    private static String fallbackRoleAbilityLabel(String styleLabel) {
        if (styleLabel == null || styleLabel.isBlank()) {
            return "";
        }
        return switch (styleLabel) {
            case "MTsukishiro08" -> "RoleAbility.MTsukishiro08.1";
            case "HNaruse03" -> "RoleAbility.HNaruse03.1";
            case "STezuka03" -> "RoleAbility.STezuka03.1";
            case "EmaB03" -> "RoleAbility.EmaB03.1";
            case "EmaC03" -> "RoleAbility.EmaC03.1";
            case "EmaD03" -> "RoleAbility.EmaD03.1";
            default -> "";
        };
    }

    /** 将「伤害值限制」宝玉技能的前置效果包装为开局生效的被动，使佩戴者开局获得该能力状态。 */
    private static CompiledPassive toBattleStartPassive(CompiledSkill orbSkill) {
        List<CompiledSkillPart> parts = new ArrayList<>();
        for (CompiledSkillPart part : orbSkill.preEffects()) {
            if (part != null
                    && part.primitive() instanceof EffectPrimitive.DefenseUtility utility
                    && utility.mode() == DefenseUtilityMode.FORCE_ONE_DAMAGE_BY_HIT) {
                parts.add(part);
            }
        }
        return new CompiledPassive(
                orbSkill.id(),
                orbSkill.label(),
                orbSkill.name(),
                orbSkill.description(),
                EffectTiming.ON_FIRST_BATTLE_START,
                "",
                100,
                0,
                0,
                "",
                parts);
    }

    /** 判断被动列表中是否已存在指定 ID 的被动，避免重复合并。 */
    private static boolean containsPassive(List<CompiledPassive> passives, int passiveId) {
        for (CompiledPassive passive : passives) {
            if (passive != null && passive.id() == passiveId) {
                return true;
            }
        }
        return false;
    }

    /** 构造用于饰品条件属性加成求值的最小单体 DSL 状态，支持 Void 展开为六属性及多属性风格。 */
    private static BattleDslState buildAccessoryDslState(
            String characterLabel,
            String role,
            String weaponType,
            List<String> elements) {
        Set<String> natureElements = new LinkedHashSet<>();
        if (elements != null) {
            for (String entry : elements) {
                if (entry == null || entry.isBlank()) {
                    continue;
                }
                if ("Void".equalsIgnoreCase(entry)) {
                    natureElements.addAll(VOID_ELEMENTS);
                } else {
                    natureElements.add(entry);
                }
            }
        }
        if (weaponType != null && !weaponType.isBlank()) {
            natureElements.add(weaponType);
        }
        BattleUnitView unit = BattleUnitView.builder()
                .player(true)
                .characterId(characterLabel == null ? "" : characterLabel)
                .role(role == null ? "" : role)
                .natureElements(natureElements)
                .build();
        return BattleDslState.builder()
                .subject(unit)
                .allUnits(List.of(unit))
                .build();
    }

    /** 校验成员六维与 DP/HP；非空值必须为非负有限数，严格模式下已配置成员不允许缺失。 */
    private static void validateMemberStats(PartyMemberRequest request, int index,
            boolean strict, boolean configured) {
        List<String> invalid = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        boolean requireAll = strict && configured;
        checkStat("str", request.str(), requireAll, invalid, missing);
        checkStat("dex", request.dex(), requireAll, invalid, missing);
        checkStat("vit", request.vit(), requireAll, invalid, missing);
        checkStat("spr", request.spr(), requireAll, invalid, missing);
        checkStat("intel", request.intel(), requireAll, invalid, missing);
        checkStat("luck", request.luck(), requireAll, invalid, missing);
        checkStat("dp", request.dp(), requireAll, invalid, missing);
        checkStat("hp", request.hp(), requireAll, invalid, missing);
        if (!invalid.isEmpty()) {
            throw new IllegalArgumentException(
                    "成员槽位 " + index + " 存在无效属性（必须为非负有限数）: " + String.join(", ", invalid));
        }
        if (!missing.isEmpty()) {
            throw new IllegalArgumentException(
                    "成员槽位 " + index + " 缺少必填属性: " + String.join(", ", missing));
        }
    }

    private static void checkStat(String field, Double value, boolean required,
            List<String> invalid, List<String> missing) {
        if (value == null) {
            if (required) {
                missing.add(field);
            }
            return;
        }
        if (!Double.isFinite(value) || value < 0.0) {
            invalid.add(field + "=" + value);
        }
    }

    private static boolean isConfigured(PartyMember member) {
        return member.styleId() > 0 || (member.characterLabel() != null && !member.characterLabel().isBlank());
    }

    /** 解析成员可用技能，包含风格技能、通用技能、大师技能以及去重后的全部宝珠技能。 */
    public List<AvailableSkillDto> resolveAvailableSkills(PartyMemberRequest request, CompiledStyle style,
            CompiledCharacter character) {
        if (request == null) {
            return List.of();
        }
        Map<Integer, AvailableSkillDto> result = new LinkedHashMap<>();
        if (style != null) {
            for (Integer skillId : style.skillIds()) {
                addAvailable(result, skillId, STYLE);
            }
            String characterLabel = style.characterLabel();
            for (CompiledStyle other : registry.findStylesByCharacter(characterLabel)) {
                if (other.id() != style.id()) {
                    for (Integer skillId : other.skillIds()) {
                        if (skillId == null) {
                            continue;
                        }
                        CompiledSkill skill = registry.findSkillById(skillId)
                                .orElseThrow(() -> new NoSuchElementException("未找到技能: " + skillId));
                        // 同角色其他风格的非专属小技能可直接携带；专属技能仅在该风格已通用化时开放。
                        if (!skill.restricted() || other.generalized()) {
                            result.putIfAbsent(skill.id(), dto(skill, GENERALIZED));
                        }
                    }
                }
            }
        }
        if (character != null) {
            for (CompiledSkill skill : character.masterSkills()) {
                result.putIfAbsent(skill.id(), dto(skill, MASTER));
            }
        }
        if (style != null || character != null) {
            for (CompiledSkill skill : registry.findAllOrbSkills()) {
                result.putIfAbsent(skill.id(), dto(skill, ORB));
            }
        }
        return List.copyOf(result.values());
    }

    private void addAvailable(Map<Integer, AvailableSkillDto> result, Integer skillId, String source) {
        if (skillId == null) {
            return;
        }
        CompiledSkill skill = registry.findSkillById(skillId)
                .orElseThrow(() -> new NoSuchElementException("未找到技能: " + skillId));
        result.putIfAbsent(skill.id(), dto(skill, source));
    }

    private static AvailableSkillDto dto(CompiledSkill skill, String source) {
        return new AvailableSkillDto(skill.id(), skill.label(), skill.name().ja(), skill.name().displayZh(),
                skill.spCost(), skill.maxLevel(), skill.hitCount(), skill.targetType().name(), source);
    }

    private List<CompiledSkill> resolveSkillObjects(PartyMemberRequest request, CompiledStyle style,
            CompiledCharacter character, List<AvailableSkillDto> available) {
        if (request.skillIds() != null && !request.skillIds().isEmpty()) {
            List<CompiledSkill> result = new ArrayList<>();
            for (Integer skillId : request.skillIds()) {
                result.add(registry.findSkillById(skillId)
                        .orElseThrow(() -> new NoSuchElementException("未找到技能: " + skillId)));
            }
            return List.copyOf(result);
        }
        return available.stream().map(item -> registry.findSkillById(item.id()).orElseThrow()).toList();
    }

    private List<SkillLoadout> buildLoadouts(List<CompiledSkill> skills, Integer skillLevel,
            int limitBreak) {
        int level = skillLevel == null ? 10 : skillLevel;
        List<SkillLoadout> result = new ArrayList<>();
        for (CompiledSkill skill : skills) {
            int effectiveLevel = Math.max(1, Math.min(level, Math.max(1, skill.maxLevel())));
            int useCount = -1;
            List<Integer> byRank = skill.useCountByRank();
            if (!byRank.isEmpty()) {
                int rank = Math.min(limitBreak, byRank.size() - 1);
                useCount = Math.max(-1, byRank.get(rank));
            }
            result.add(new SkillLoadout(skill, effectiveLevel, useCount));
        }
        return List.copyOf(result);
    }

    private List<CompiledPassive> resolvePassives(CompiledStyle style) {
        if (style == null) {
            return List.of();
        }
        List<CompiledPassive> result = new ArrayList<>();
        for (Integer passiveId : style.passiveIds()) {
            registry.findPassiveById(passiveId).ifPresent(result::add);
        }
        return List.copyOf(result);
    }

    public EnemySetup assembleEnemy(EnemySetupRequest request) {
        return assembleEnemy(request, null);
    }

    /** 按可选的高分挑战场次装配真实敌人（覆盖对应场次的 DP/HP/属性边界/攻击倍率）。 */
    public EnemySetup assembleEnemy(EnemySetupRequest request, Integer scoreAttackId) {
        if (request == null) {
            return EnemySetup.dummy(0, 0);
        }
        String battleLabel = request.scoreAttackBattleLabel();
        if (battleLabel != null && !battleLabel.isBlank()) {
            ScoreAttackBattleIr battle = resolveScoreAttackBattle(scoreAttackId, battleLabel.trim());
            int slotIndex = request.enemySlotIndex() == null ? 0 : request.enemySlotIndex();
            if (slotIndex < 0 || slotIndex >= battle.enemyLabels().size()) {
                throw new IllegalArgumentException(
                        "enemySlotIndex 超出范围: " + slotIndex + "（场次 " + battle.label()
                                + " 共有 " + battle.enemyLabels().size() + " 名敌人）");
            }
            CompiledEnemy compiled = resolveExplicitEnemy(request)
                    .orElseGet(() -> {
                        String label = battle.enemyLabels().get(slotIndex);
                        return registry.findEnemyByLabel(label)
                                .orElseThrow(() -> new NoSuchElementException("未找到敌人: " + label));
                    });
            EnemySetup base = EnemySetup.fromCompiled(compiled);
            EnemyBattleScaling.ResolvedBattleEnemy scaled = EnemyBattleScaling.resolve(compiled, battle, slotIndex);
            return new EnemySetup(base.label(),
                    request.paramBorder() == null ? scaled.paramBorder() : request.paramBorder(),
                    request.atkRate() == null ? scaled.atkRate() : request.atkRate(),
                    base.paramDef(), base.paramDiffRate(), base.destructionRatePerHit(),
                    base.resistances(), scaled.dpBars(), scaled.hpBars(), base.elementShield(),
                    base.baseBreakRate(), base.maxBreakRate(), base.breakDownTurn(), base.odRate(),
                    base.skills(), base.pattern());
        }
        CompiledEnemy compiled = resolveExplicitEnemy(request).orElse(null);
        if (compiled != null) {
            EnemySetup base = EnemySetup.fromCompiled(compiled);
            return new EnemySetup(base.label(),
                    request.paramBorder() == null ? base.paramBorder() : request.paramBorder(),
                    request.atkRate() == null ? base.atkRate() : request.atkRate(),
                    base.paramDef(), base.paramDiffRate(), base.destructionRatePerHit(),
                    base.resistances(), base.dpBars(), base.hpBars(), base.elementShield(),
                    base.baseBreakRate(), base.maxBreakRate(), base.breakDownTurn(), base.odRate(),
                    base.skills(), base.pattern());
        }
        Double dp = request.dummyDp();
        Double hp = request.dummyHp();
        if (dp == null || hp == null || !Double.isFinite(dp) || !Double.isFinite(hp) || dp < 0 || hp < 0) {
            throw new IllegalArgumentException("木桩 DP/HP 必须为非负有限数");
        }
        return EnemySetup.dummy(dp, hp);
    }

    /**
     * 当积分挑战场次配置了多名开局同时在场的敌人且未显式覆盖单敌人目标时，
     * 按场次槽位顺序装配主槽位之外的其余开局在场敌人。
     */
    public List<EnemySetup> assembleInitialExtraEnemies(EnemySetupRequest request, Integer scoreAttackId) {
        if (request == null) {
            return List.of();
        }
        String battleLabel = request.scoreAttackBattleLabel();
        if (battleLabel == null || battleLabel.isBlank() || resolveExplicitEnemy(request).isPresent()) {
            return List.of();
        }
        ScoreAttackBattleIr battle = resolveScoreAttackBattle(scoreAttackId, battleLabel.trim());
        if (battle.enemyLabels().size() <= 1) {
            return List.of();
        }
        int mainSlot = request.enemySlotIndex() == null ? 0 : request.enemySlotIndex();
        int maxExtras = com.hbr.planner.simulator.BattleRuntimeState.MAX_ENEMY_SLOTS - 1;
        List<EnemySetup> extras = new ArrayList<>();
        for (int slotIndex = 0; slotIndex < battle.enemyLabels().size() && extras.size() < maxExtras; slotIndex++) {
            if (slotIndex == mainSlot) {
                continue;
            }
            String label = battle.enemyLabels().get(slotIndex);
            CompiledEnemy compiled = registry.findEnemyByLabel(label)
                    .orElseThrow(() -> new NoSuchElementException("未找到敌人: " + label));
            EnemySetup base = EnemySetup.fromCompiled(compiled);
            EnemyBattleScaling.ResolvedBattleEnemy scaled = EnemyBattleScaling.resolve(compiled, battle, slotIndex);
            extras.add(new EnemySetup(base.label(),
                    request.paramBorder() == null ? scaled.paramBorder() : request.paramBorder(),
                    request.atkRate() == null ? scaled.atkRate() : request.atkRate(),
                    base.paramDef(), base.paramDiffRate(), base.destructionRatePerHit(),
                    base.resistances(), scaled.dpBars(), scaled.hpBars(), base.elementShield(),
                    base.baseBreakRate(), base.maxBreakRate(), base.breakDownTurn(), base.odRate(),
                    base.skills(), base.pattern()));
        }
        return List.copyOf(extras);
    }

    private java.util.Optional<CompiledEnemy> resolveExplicitEnemy(EnemySetupRequest request) {
        if (request.enemyLabel() != null && !request.enemyLabel().isBlank()) {
            return java.util.Optional.of(registry.findEnemyByLabel(request.enemyLabel())
                    .orElseThrow(() -> new NoSuchElementException("未找到敌人: " + request.enemyLabel())));
        }
        if (request.enemyId() != null) {
            return java.util.Optional.of(registry.findEnemyById(request.enemyId())
                    .orElseThrow(() -> new NoSuchElementException("未找到敌人: " + request.enemyId())));
        }
        return java.util.Optional.empty();
    }

    private ScoreAttackBattleIr resolveScoreAttackBattle(Integer scoreAttackId, String battleLabel) {
        if (scoreAttackId != null) {
            var scoreAttack = registry.findScoreAttackById(scoreAttackId)
                    .orElseThrow(() -> new NoSuchElementException("未找到积分挑战: " + scoreAttackId));
            return scoreAttack.battles().stream()
                    .filter(battle -> battleLabel.equals(battle.label()))
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException(
                            "积分挑战 " + scoreAttackId + " 中未找到场次: " + battleLabel));
        }
        for (var scoreAttack : registry.currentData().scoreAttacks()) {
            for (ScoreAttackBattleIr battle : scoreAttack.battles()) {
                if (battleLabel.equals(battle.label())) {
                    return battle;
                }
            }
        }
        throw new NoSuchElementException("未找到积分挑战场次: " + battleLabel);
    }

    public List<ScoreAttackRuleIr> resolveRules(Integer scoreAttackId, List<Integer> ruleIds,
            List<String> ruleLabels) {
        if (scoreAttackId != null) {
            registry.findScoreAttackById(scoreAttackId)
                    .orElseThrow(() -> new NoSuchElementException("未找到积分挑战: " + scoreAttackId));
        }
        Set<ScoreAttackRuleIr> result = new LinkedHashSet<>();
        if (ruleIds != null) {
            for (Integer ruleId : ruleIds) {
                if (ruleId == null) {
                    continue;
                }
                result.add(registry.findRuleById(ruleId)
                        .orElseThrow(() -> new NoSuchElementException("未找到规则: " + ruleId)));
            }
        }
        if (ruleLabels != null) {
            for (String ruleLabel : ruleLabels) {
                if (ruleLabel == null || ruleLabel.isBlank()) {
                    continue;
                }
                result.add(registry.findRuleByLabel(ruleLabel)
                        .orElseThrow(() -> new NoSuchElementException("未找到规则: " + ruleLabel)));
            }
        }
        return List.copyOf(result);
    }

    private EquipmentConfig equipment(PartyMemberRequest request) {
        boolean ring = Boolean.TRUE.equals(request.ring());
        boolean silver = Boolean.TRUE.equals(request.silverNecklace());
        boolean earring = Boolean.TRUE.equals(request.hpEarring());
        int hitCount = request.hitCount() == null ? 0 : request.hitCount();
        if (earring && hitCount <= 0) {
            throw new IllegalArgumentException("装备 HP/DP 耳环时 hitCount 必须大于 0");
        }
        double odEarringPercent = request.odEarringPercent() == null ? 0.0 : request.odEarringPercent();
        if (!Double.isFinite(odEarringPercent) || odEarringPercent < 0.0) {
            throw new IllegalArgumentException("odEarringPercent 必须为非负有限数: " + odEarringPercent);
        }
        boolean breakNecklace = Boolean.TRUE.equals(request.breakNecklace());
        return new EquipmentConfig(ring, silver, earring, Math.max(0, hitCount), odEarringPercent, breakNecklace);
    }

    private static MemberStats memberStats(SixStats finalStats, Double finalDp, Double finalHp) {
        int str = finalStats == null ? 0 : round(finalStats.str());
        int dex = finalStats == null ? 0 : round(finalStats.dex());
        int vit = finalStats == null ? 0 : round(finalStats.vit());
        int spr = finalStats == null ? 0 : round(finalStats.spr());
        int intel = finalStats == null ? 0 : round(finalStats.intel());
        int luck = finalStats == null ? 0 : round(finalStats.luck());
        long dp = finalDp == null ? 0L : roundLong(finalDp);
        long hp = finalHp == null ? 0L : roundLong(finalHp);
        return new MemberStats(str, dex, vit, spr, intel, luck, dp, hp);
    }

    private static int round(double value) {
        return (int) Math.max(0, Math.round(value));
    }

    private static long roundLong(double value) {
        return Math.max(0L, Math.round(value));
    }
}
