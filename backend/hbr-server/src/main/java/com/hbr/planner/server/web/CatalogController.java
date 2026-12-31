package com.hbr.planner.server.web;

import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.model.ir.CompiledAccessory;
import com.hbr.planner.model.ir.CompiledCharacter;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledLatentAbility;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledScoreAttack;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.model.ir.CompiledSupportSkill;
import com.hbr.planner.model.ir.EnemyBarIr;
import com.hbr.planner.model.ir.LocalizedText;
import com.hbr.planner.model.ir.RoleAbilityIr;
import com.hbr.planner.model.ir.ScoreAttackBattleIr;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.server.battle.BattleContextAssembler;
import com.hbr.planner.server.battle.EnemyBattleScaling;
import com.hbr.planner.server.data.MasterDataRegistry;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.ObjectMapper;

/** 母版目录查询接口。 */
@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogController {

    private static final String FALLBACK_TEAM = "其他";

    private static final List<String> FIXED_TEAM_ORDER = List.of(
            "31A", "31B", "31C", "31D", "31E", "31F", "31X", "30G", "司令部", "19A", "Angel Beats", "PERSONA5R");

    private static final Map<String, Integer> TEAM_ORDER_INDEX = buildTeamOrderIndex();

    private static final Comparator<CatalogStyleItemDto> STYLE_COMPARATOR = Comparator
            .comparingInt((CatalogStyleItemDto item) -> tierPriority(item.tier()))
            .thenComparing(Comparator.comparingInt(CatalogStyleItemDto::id).reversed());

    private static final Comparator<CatalogCharacterGroupDto> CHARACTER_COMPARATOR = Comparator
            .comparingInt(CatalogCharacterGroupDto::id)
            .thenComparing(CatalogCharacterGroupDto::characterLabel);

    private static final Comparator<String> TEAM_COMPARATOR = (left, right) -> {
        int leftRank = teamRank(left);
        int rightRank = teamRank(right);
        if (leftRank != rightRank) {
            return Integer.compare(leftRank, rightRank);
        }
        return left.compareTo(right);
    };

    private final MasterDataRegistry masterDataRegistry;
    private final ObjectMapper objectMapper;
    private volatile CachedIndexJson cachedIndexJson;
    private volatile CatalogTeamsResponse cachedTeams;
    private volatile CatalogScoreAttacksResponse cachedScoreAttacks;
    private volatile CatalogGrowthResponse cachedGrowth;

    public CatalogController(MasterDataRegistry masterDataRegistry) {
        this(masterDataRegistry, new ObjectMapper());
    }

    @Autowired
    public CatalogController(MasterDataRegistry masterDataRegistry, ObjectMapper objectMapper) {
        this.masterDataRegistry = masterDataRegistry;
        this.objectMapper = objectMapper;
    }

    private record CachedIndexJson(CatalogIndexResponse source, byte[] json) {}

    @GetMapping(value = "/index", produces = MediaType.APPLICATION_JSON_VALUE)
    @ApiResponse(
            responseCode = "200",
            content = @Content(
                    mediaType = MediaType.APPLICATION_JSON_VALUE,
                    schema = @Schema(implementation = CatalogIndexResponse.class)))
    public ResponseEntity<byte[]> index() {
        CatalogIndexResponse source = masterDataRegistry.buildCatalogIndex();
        CachedIndexJson cached = cachedIndexJson;
        if (cached != null && cached.source() == source) {
            return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(cached.json());
        }
        byte[] bytes = objectMapper.writeValueAsBytes(source);
        cachedIndexJson = new CachedIndexJson(source, bytes);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).body(bytes);
    }

    /** 返回按固定部队顺序、角色 ID 升序、风格稀有度与 ID 降序排列的目录树。 */
    @GetMapping("/teams")
    public CatalogTeamsResponse teams() {
        CatalogTeamsResponse cached = cachedTeams;
        if (cached != null) {
            return cached;
        }
        CatalogTeamsResponse built = buildTeamsResponse(masterDataRegistry.currentData());
        cachedTeams = built;
        return built;
    }

    /** 返回按期数倒序排列的全部高分挑战目录（含解析后的场次数值与去重后的词条）。 */
    @GetMapping("/score-attacks")
    public CatalogScoreAttacksResponse scoreAttacks() {
        CatalogScoreAttacksResponse cached = cachedScoreAttacks;
        if (cached != null) {
            return cached;
        }
        CatalogScoreAttacksResponse built = buildScoreAttacksResponse(masterDataRegistry.currentData());
        cachedScoreAttacks = built;
        return built;
    }

    /** 返回养成与职能能力目录（饰品、共鸣技能、潜能能力、角色能力），结果带 volatile 缓存。 */
    @GetMapping("/growth")
    public CatalogGrowthResponse growth() {
        CatalogGrowthResponse cached = cachedGrowth;
        if (cached != null) {
            return cached;
        }
        CatalogGrowthResponse built = buildGrowthResponse(masterDataRegistry.currentData());
        cachedGrowth = built;
        return built;
    }

    private CatalogGrowthResponse buildGrowthResponse(CompiledMasterData data) {
        List<CatalogAccessoryDto> accessories = data.accessories().stream()
                .sorted(Comparator.comparingInt(CompiledAccessory::id))
                .map(CatalogController::toAccessoryDto)
                .toList();
        List<CatalogSupportSkillDto> supportSkills = data.supportSkills().stream()
                .sorted(Comparator.comparingInt(CompiledSupportSkill::id))
                .map(CatalogController::toSupportSkillDto)
                .toList();
        List<CatalogLatentAbilityDto> latentAbilities = data.latentAbilities().stream()
                .sorted(Comparator.comparingInt(CompiledLatentAbility::id))
                .map(item -> toLatentAbilityDto(item, false))
                .toList();
        List<CatalogRoleAbilityDto> roleAbilities = masterDataRegistry.findAllRoleAbilities().stream()
                .map(CatalogController::toRoleAbilityDto)
                .toList();
        return new CatalogGrowthResponse(accessories, supportSkills, latentAbilities, roleAbilities);
    }

    /** 将编译饰品映射为目录 DTO，标记是否携带伤害值限制宝珠或 DRIVE 耳环被动。 */
    public static CatalogAccessoryDto toAccessoryDto(CompiledAccessory accessory) {
        List<String> fixedPassiveNames = new ArrayList<>(accessory.fixedPassives().size());
        boolean driveEarring = false;
        for (CompiledPassive passive : accessory.fixedPassives()) {
            if (passive == null) {
                continue;
            }
            fixedPassiveNames.add(displayName(passive.name(), passive.label()));
            driveEarring |= BattleContextAssembler.isDriveEarringPassive(passive);
        }
        String highestRandomPassiveName = "";
        if (!accessory.randomPassives().isEmpty()) {
            CompiledPassive highest = accessory.randomPassives().getLast();
            if (highest != null) {
                highestRandomPassiveName = displayName(highest.name(), highest.label());
            }
        }
        for (CompiledPassive randomPassive : accessory.randomPassives()) {
            driveEarring |= BattleContextAssembler.isDriveEarringPassive(randomPassive);
        }
        List<String> orbSkillNames = new ArrayList<>(accessory.orbSkills().size());
        boolean hasForceOneDamage = false;
        for (CompiledSkill orbSkill : accessory.orbSkills()) {
            if (orbSkill == null) {
                continue;
            }
            orbSkillNames.add(displayName(orbSkill.name(), orbSkill.label()));
            hasForceOneDamage |= BattleContextAssembler.hasForceOneDamageByHit(orbSkill);
        }
        return new CatalogAccessoryDto(
                accessory.id(),
                accessory.label(),
                localizedJa(accessory.name(), accessory.label()),
                localizedZh(accessory.name(), accessory.label()),
                localizedJa(accessory.description(), ""),
                localizedZh(accessory.description(), ""),
                accessory.rarity(),
                accessory.category(),
                Map.copyOf(accessory.statBonuses()),
                List.copyOf(fixedPassiveNames),
                highestRandomPassiveName,
                List.copyOf(orbSkillNames),
                hasForceOneDamage,
                driveEarring);
    }

    /** 将编译共鸣技能映射为目录 DTO。 */
    public static CatalogSupportSkillDto toSupportSkillDto(CompiledSupportSkill skill) {
        return new CatalogSupportSkillDto(
                skill.id(),
                skill.label(),
                localizedJa(skill.name(), skill.label()),
                localizedZh(skill.name(), skill.label()),
                localizedJa(skill.description(), ""),
                localizedZh(skill.description(), ""),
                skill.timing().name());
    }

    /** 将编译潜能能力映射为目录 DTO。 */
    public static CatalogLatentAbilityDto toLatentAbilityDto(CompiledLatentAbility latent, boolean recommended) {
        return new CatalogLatentAbilityDto(
                latent.id(),
                latent.label(),
                latent.styleLabel(),
                localizedJa(latent.name(), latent.label()),
                localizedZh(latent.name(), latent.label()),
                localizedJa(latent.description(), ""),
                localizedZh(latent.description(), ""),
                latent.timing().name(),
                latent.limit(),
                recommended);
    }

    /** 将角色精通被动映射为目录选项 DTO。 */
    public static CatalogPassiveOptionDto toPassiveOptionDto(CompiledPassive passive) {
        return new CatalogPassiveOptionDto(
                passive.id(),
                passive.label(),
                localizedJa(passive.name(), passive.label()),
                localizedZh(passive.name(), passive.label()),
                localizedJa(passive.description(), ""),
                localizedZh(passive.description(), ""));
    }

    /** 将角色职能能力元数据映射为目录 DTO，附带模拟器支持与交互标志。 */
    public static CatalogRoleAbilityDto toRoleAbilityDto(RoleAbilityIr ability) {
        String label = ability.label();
        List<String> selectableElements = List.of();
        boolean activatable = false;
        boolean supportedInSimulator = false;
        switch (label) {
            case "RoleAbility.HNaruse03.1" -> {
                selectableElements = List.of("Thunder", "Light", "Dark");
                activatable = false;
                supportedInSimulator = true;
            }
            case "RoleAbility.HNaruse03.2" -> {
                selectableElements = List.of();
                activatable = false;
                supportedInSimulator = true;
            }
            case "RoleAbility.MTsukishiro08.1" -> {
                selectableElements = List.of();
                activatable = true;
                supportedInSimulator = true;
            }
            case "RoleAbility.STezuka03.1",
                    "RoleAbility.EmaB03.1",
                    "RoleAbility.EmaC03.1",
                    "RoleAbility.EmaD03.1" -> {
                selectableElements = List.of();
                activatable = true;
                supportedInSimulator = false;
            }
            default -> {
                // 其他未知能力默认不可手动激活且暂未接入模拟器
            }
        }
        return new CatalogRoleAbilityDto(
                label,
                ability.icon(),
                localizedJa(ability.name(), label),
                localizedZh(ability.name(), label),
                localizedJa(ability.description(), ""),
                localizedZh(ability.description(), ""),
                selectableElements,
                activatable,
                supportedInSimulator);
    }

    private static String displayName(LocalizedText text, String fallback) {
        String ja = localizedJa(text, fallback);
        return localizedZh(text, ja);
    }

    private CatalogScoreAttacksResponse buildScoreAttacksResponse(CompiledMasterData data) {
        List<CompiledScoreAttack> sortedAttacks = data.scoreAttacks().stream()
                .sorted(Comparator.comparingInt(CompiledScoreAttack::id).reversed())
                .toList();

        List<CatalogScoreAttackDto> result = new ArrayList<>(sortedAttacks.size());
        for (CompiledScoreAttack attack : sortedAttacks) {
            List<ScoreAttackBattleIr> sortedBattles = attack.battles().stream()
                    .sorted(Comparator
                            .comparing(EnemyBattleScaling::isExBattle)
                            .reversed()
                            .thenComparing(Comparator.comparingInt(ScoreAttackBattleIr::difficulty).reversed())
                            .thenComparingInt(ScoreAttackBattleIr::id))
                    .toList();

            boolean hasEx = false;
            List<CatalogScoreAttackBattleDto> battles = new ArrayList<>(sortedBattles.size());
            for (ScoreAttackBattleIr battle : sortedBattles) {
                boolean isEx = EnemyBattleScaling.isExBattle(battle);
                if (isEx) {
                    hasEx = true;
                }
                List<CatalogScoreAttackEnemyDto> enemies = new ArrayList<>(battle.enemyLabels().size());
                for (int slotIndex = 0; slotIndex < battle.enemyLabels().size(); slotIndex++) {
                    String enemyLabel = battle.enemyLabels().get(slotIndex);
                    CompiledEnemy compiled = masterDataRegistry.findEnemyByLabel(enemyLabel).orElse(null);
                    if (compiled == null) {
                        continue;
                    }
                    EnemyBattleScaling.ResolvedBattleEnemy resolved =
                            EnemyBattleScaling.resolve(compiled, battle, slotIndex);
                    List<Long> dpBars = resolved.dpBars().stream().map(EnemyBarIr::value).toList();
                    List<Long> hpBars = resolved.hpBars().stream().map(EnemyBarIr::value).toList();
                    long totalDp = dpBars.stream().mapToLong(Long::longValue).sum();
                    long totalHp = hpBars.stream().mapToLong(Long::longValue).sum();

                    Map<String, Integer> rawResistances = new TreeMap<>();
                    if (compiled.resistances() != null && compiled.resistances().rawElementResistances() != null) {
                        for (Map.Entry<String, Integer> entry : compiled.resistances().rawElementResistances().entrySet()) {
                            if (entry.getValue() != null && entry.getValue() != 0) {
                                rawResistances.put(entry.getKey(), entry.getValue());
                            }
                        }
                    }
                    List<String> absorbElements = compiled.resistances() != null
                            && compiled.resistances().absorbElements() != null
                            ? List.copyOf(compiled.resistances().absorbElements())
                            : List.of();
                    List<String> shieldElements = compiled.elementShield() != null
                            && compiled.elementShield().elements() != null
                            ? List.copyOf(compiled.elementShield().elements())
                            : List.of();
                    Double shieldDefUpRate = compiled.elementShield() != null
                            ? compiled.elementShield().defUpRate()
                            : null;

                    enemies.add(new CatalogScoreAttackEnemyDto(
                            slotIndex,
                            compiled.id(),
                            compiled.label(),
                            localizedJa(compiled.name(), compiled.label()),
                            localizedZh(compiled.name(), compiled.label()),
                            totalDp,
                            totalHp,
                            resolved.paramBorder(),
                            resolved.atkRate(),
                            dpBars.size(),
                            hpBars.size(),
                            dpBars,
                            hpBars,
                            Collections.unmodifiableMap(new LinkedHashMap<>(rawResistances)),
                            absorbElements,
                            shieldElements,
                            shieldDefUpRate));
                }

                battles.add(new CatalogScoreAttackBattleDto(
                        battle.id(),
                        battle.label(),
                        battle.difficulty(),
                        localizedJa(battle.difficultyName(), isEx ? "EX" : ""),
                        localizedZh(battle.difficultyName(), isEx ? "EX" : ""),
                        isEx,
                        battle.turnLimit(),
                        List.copyOf(enemies)));
            }

            CatalogScoreAttackEnemyDto primaryBoss = battles.stream()
                    .filter(b -> !b.enemies().isEmpty())
                    .map(b -> b.enemies().getFirst())
                    .findFirst()
                    .orElse(null);

            String primaryBossNameJa = primaryBoss != null ? primaryBoss.nameJa() : "";
            String primaryBossNameZh = primaryBoss != null ? primaryBoss.nameZh() : "";
            List<String> previewWeaknesses = primaryBoss == null
                    ? List.of()
                    : primaryBoss.rawResistances().entrySet().stream()
                            .filter(entry -> entry.getValue() < 0)
                            .map(Map.Entry::getKey)
                            .toList();
            List<String> previewResistances = primaryBoss == null
                    ? List.of()
                    : primaryBoss.rawResistances().entrySet().stream()
                            .filter(entry -> entry.getValue() > 0)
                            .map(Map.Entry::getKey)
                            .toList();

            List<CatalogScoreAttackRuleDto> rules = buildNormalizedRules(attack.rules());

            result.add(new CatalogScoreAttackDto(
                    attack.id(),
                    attack.label(),
                    localizedJa(attack.name(), attack.label()),
                    localizedZh(attack.name(), ""),
                    hasEx,
                    attack.maxRules(),
                    primaryBossNameJa,
                    primaryBossNameZh,
                    previewWeaknesses,
                    previewResistances,
                    List.copyOf(battles),
                    rules));
        }

        return new CatalogScoreAttacksResponse(List.copyOf(result));
    }

    private static List<CatalogScoreAttackRuleDto> buildNormalizedRules(List<ScoreAttackRuleIr> rawRules) {
        List<CatalogScoreAttackRuleDto> result = new ArrayList<>();
        Map<String, Integer> exCanonicalIndex = new LinkedHashMap<>();
        List<List<Integer>> aliasLists = new ArrayList<>();

        for (ScoreAttackRuleIr rule : rawRules) {
            boolean isEx = EnemyBattleScaling.isExRule(rule);
            String nameJa = localizedJa(rule.name(), rule.label());
            String descJa = localizedJa(rule.description(), "");
            String[] zhPair = normalizeRuleZh(rule.name(), rule.description());
            String nameZh = zhPair[0];
            String descZh = zhPair[1];

            if (isEx) {
                String dedupKey = rule.ruleType() + "|" + rule.target() + "|" + rule.grade()
                        + "|" + rule.arg() + "|" + rule.arg2() + "|" + nameJa;
                Integer existingIndex = exCanonicalIndex.get(dedupKey);
                if (existingIndex != null) {
                    aliasLists.get(existingIndex).add(rule.id());
                    continue;
                }
                int newIndex = result.size();
                exCanonicalIndex.put(dedupKey, newIndex);
                List<Integer> aliases = new ArrayList<>();
                aliases.add(rule.id());
                aliasLists.add(aliases);
                result.add(new CatalogScoreAttackRuleDto(
                        rule.id(),
                        rule.label(),
                        nameJa,
                        nameZh,
                        descJa,
                        descZh,
                        rule.ruleType(),
                        rule.target(),
                        rule.grade(),
                        rule.arg(),
                        true,
                        List.of(rule.id())));
            } else {
                List<Integer> aliases = new ArrayList<>();
                aliases.add(rule.id());
                aliasLists.add(aliases);
                result.add(new CatalogScoreAttackRuleDto(
                        rule.id(),
                        rule.label(),
                        nameJa,
                        nameZh,
                        descJa,
                        descZh,
                        rule.ruleType(),
                        rule.target(),
                        rule.grade(),
                        rule.arg(),
                        false,
                        List.of(rule.id())));
            }
        }

        List<CatalogScoreAttackRuleDto> finalized = new ArrayList<>(result.size());
        for (int i = 0; i < result.size(); i++) {
            CatalogScoreAttackRuleDto dto = result.get(i);
            finalized.add(new CatalogScoreAttackRuleDto(
                    dto.id(),
                    dto.label(),
                    dto.nameJa(),
                    dto.nameZh(),
                    dto.descriptionJa(),
                    dto.descriptionZh(),
                    dto.ruleType(),
                    dto.target(),
                    dto.grade(),
                    dto.arg(),
                    dto.ex(),
                    List.copyOf(aliasLists.get(i))));
        }
        return List.copyOf(finalized);
    }

    /** 修正母版中繁中词条 name.zhTw（长说明）与 description.zhTw（短标题）颠倒的问题。 */
    private static String[] normalizeRuleZh(LocalizedText name, LocalizedText description) {
        String nameCn = name != null && name.zhCn() != null ? name.zhCn().trim() : "";
        String descCn = description != null && description.zhCn() != null ? description.zhCn().trim() : "";
        if (!nameCn.isEmpty() || !descCn.isEmpty()) {
            return new String[] { nameCn, descCn };
        }
        String nameTw = name != null && name.zhTw() != null ? name.zhTw().trim() : "";
        String descTw = description != null && description.zhTw() != null ? description.zhTw().trim() : "";
        if (!nameTw.isEmpty() && !descTw.isEmpty() && nameTw.length() > descTw.length()) {
            return new String[] { descTw, nameTw };
        }
        return new String[] { nameTw, descTw };
    }

    private static String localizedJa(LocalizedText text, String fallback) {
        if (text != null && text.ja() != null && !text.ja().isBlank()) {
            return text.ja();
        }
        return fallback == null ? "" : fallback;
    }

    private static String localizedZh(LocalizedText text, String fallback) {
        if (text != null) {
            String zh = text.displayZh();
            if (zh != null && !zh.isBlank()) {
                return zh;
            }
        }
        return fallback == null ? "" : fallback;
    }

    private CatalogTeamsResponse buildTeamsResponse(CompiledMasterData data) {
        Map<String, CompiledCharacter> charactersByLabel = new LinkedHashMap<>();
        for (CompiledCharacter character : data.characters()) {
            charactersByLabel.putIfAbsent(character.label(), character);
        }

        // 按角色标签聚合所有风格，保留首次出现顺序。
        Map<String, List<CompiledStyle>> stylesByCharacterLabel = new LinkedHashMap<>();
        for (CompiledStyle style : data.styles()) {
            stylesByCharacterLabel.computeIfAbsent(style.characterLabel(), key -> new ArrayList<>()).add(style);
        }

        // 构建角色分组并归入所属部队；无角色记录的孤立风格使用首个风格的字段兜底。
        Map<String, List<CatalogCharacterGroupDto>> charactersByTeam = new LinkedHashMap<>();
        for (Map.Entry<String, List<CompiledStyle>> entry : stylesByCharacterLabel.entrySet()) {
            String characterLabel = entry.getKey();
            List<CompiledStyle> rawStyles = entry.getValue();
            if (rawStyles.isEmpty()) {
                continue;
            }
            CompiledCharacter character = charactersByLabel.get(characterLabel);
            CompiledStyle firstStyle = rawStyles.getFirst();

            int characterId = character != null ? character.id() : Integer.MAX_VALUE;
            String nameJa = character != null && character.name() != null ? character.name().ja() : characterLabel;
            String nameZh = character != null && character.name() != null
                    ? character.name().displayZh()
                    : characterLabel;
            String team = normalizeTeam(character != null ? character.team() : firstStyle.team());

            List<CatalogStyleItemDto> sortedStyles = rawStyles.stream()
                    .map(style -> new CatalogStyleItemDto(
                            style.id(),
                            style.label(),
                            style.characterLabel(),
                            style.name() != null ? style.name().ja() : "",
                            style.name() != null ? style.name().displayZh() : "",
                            style.team(),
                            style.tier(),
                            style.role(),
                            style.weaponType(),
                            List.copyOf(style.elements())))
                    .sorted(STYLE_COMPARATOR)
                    .toList();

            CatalogCharacterGroupDto characterGroup = new CatalogCharacterGroupDto(
                    characterId,
                    characterLabel,
                    nameJa,
                    nameZh,
                    team,
                    sortedStyles);
            charactersByTeam.computeIfAbsent(team, key -> new ArrayList<>()).add(characterGroup);
        }

        List<CatalogTeamGroupDto> teams = charactersByTeam.entrySet().stream()
                .sorted(Map.Entry.comparingByKey(TEAM_COMPARATOR))
                .map(entry -> new CatalogTeamGroupDto(
                        entry.getKey(),
                        entry.getValue().stream().sorted(CHARACTER_COMPARATOR).toList()))
                .toList();

        return new CatalogTeamsResponse(teams);
    }

    private static Map<String, Integer> buildTeamOrderIndex() {
        Map<String, Integer> index = new LinkedHashMap<>();
        for (int i = 0; i < FIXED_TEAM_ORDER.size(); i++) {
            index.put(FIXED_TEAM_ORDER.get(i), i);
        }
        return Map.copyOf(index);
    }

    private static String normalizeTeam(String team) {
        return team == null || team.isBlank() ? FALLBACK_TEAM : team;
    }

    private static int teamRank(String team) {
        Integer fixedIndex = TEAM_ORDER_INDEX.get(team);
        if (fixedIndex != null) {
            return fixedIndex;
        }
        return FALLBACK_TEAM.equals(team) ? FIXED_TEAM_ORDER.size() + 1 : FIXED_TEAM_ORDER.size();
    }

    private static int tierPriority(String tier) {
        if (tier == null) {
            return 4;
        }
        return switch (tier.toUpperCase(Locale.ROOT)) {
            case "SSR" -> 0;
            case "SS" -> 1;
            case "S" -> 2;
            case "A" -> 3;
            default -> 4;
        };
    }
}
