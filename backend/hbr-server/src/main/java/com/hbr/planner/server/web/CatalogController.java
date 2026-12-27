package com.hbr.planner.server.web;

import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.model.ir.CompiledCharacter;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.server.data.MasterDataRegistry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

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
    private volatile CatalogTeamsResponse cachedTeams;

    public CatalogController(MasterDataRegistry masterDataRegistry) {
        this.masterDataRegistry = masterDataRegistry;
    }

    @GetMapping("/index")
    public CatalogIndexResponse index() {
        return masterDataRegistry.buildCatalogIndex();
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
