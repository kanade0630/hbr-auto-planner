package com.hbr.planner.server.data;

import com.hbr.planner.model.CatalogIndexItem;
import com.hbr.planner.model.CatalogIndexResponse;
import com.hbr.planner.model.ir.BattleConfigIr;
import com.hbr.planner.model.ir.CompiledAccessory;
import com.hbr.planner.model.ir.CompiledBooster;
import com.hbr.planner.model.ir.CompiledCharacter;
import com.hbr.planner.model.ir.CompiledChip;
import com.hbr.planner.model.ir.CompiledEnemy;
import com.hbr.planner.model.ir.CompiledLatentAbility;
import com.hbr.planner.model.ir.CompiledMasterData;
import com.hbr.planner.model.ir.CompiledPassive;
import com.hbr.planner.model.ir.CompiledScoreAttack;
import com.hbr.planner.model.ir.CompiledSkill;
import com.hbr.planner.model.ir.CompiledStyle;
import com.hbr.planner.model.ir.CompiledSupportSkill;
import com.hbr.planner.model.ir.RoleAbilityIr;
import com.hbr.planner.model.ir.ScoreAttackRuleIr;
import com.hbr.planner.pipeline.compile.CompiledDataReader;
import com.hbr.planner.simulator.StatusCatalog;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;

/** 启动时加载编译后的母版数据并提供不可变查找索引。 */
@Component
@EnableConfigurationProperties(MasterDataProperties.class)
public class MasterDataRegistry {

    private final AtomicReference<CompiledMasterData> dataRef = new AtomicReference<>();
    private final Map<Integer, CompiledCharacter> charactersById = new LinkedHashMap<>();
    private final Map<String, CompiledCharacter> charactersByLabel = new LinkedHashMap<>();
    private final Map<Integer, CompiledStyle> stylesById = new LinkedHashMap<>();
    private final Map<String, CompiledStyle> stylesByLabel = new LinkedHashMap<>();
    private final Map<String, List<CompiledStyle>> stylesByCharacter = new LinkedHashMap<>();
    private final Map<Integer, CompiledSkill> skillsById = new LinkedHashMap<>();
    private final Map<String, CompiledSkill> skillsByLabel = new LinkedHashMap<>();
    private final Map<Integer, CompiledPassive> passivesById = new LinkedHashMap<>();
    private final Map<String, CompiledPassive> passivesByLabel = new LinkedHashMap<>();
    private Map<Integer, CompiledSupportSkill> supportSkillsById = Map.of();
    private Map<String, CompiledSupportSkill> supportSkillsByLabel = Map.of();
    private Map<Integer, CompiledLatentAbility> latentAbilitiesById = Map.of();
    private Map<String, CompiledLatentAbility> latentAbilitiesByLabel = Map.of();
    private Map<Integer, CompiledPassive> masterPassivesById = Map.of();
    private Map<String, RoleAbilityIr> roleAbilitiesByLabel = Map.of();
    private final Map<Integer, CompiledAccessory> accessoriesById = new LinkedHashMap<>();
    private final Map<String, CompiledAccessory> accessoriesByLabel = new LinkedHashMap<>();
    private final Map<Integer, CompiledBooster> boostersById = new LinkedHashMap<>();
    private final Map<String, CompiledBooster> boostersByLabel = new LinkedHashMap<>();
    private final Map<Integer, CompiledChip> chipsById = new LinkedHashMap<>();
    private final Map<String, CompiledChip> chipsByLabel = new LinkedHashMap<>();
    private final Map<Integer, CompiledEnemy> enemiesById = new LinkedHashMap<>();
    private final Map<String, CompiledEnemy> enemiesByLabel = new LinkedHashMap<>();
    private final Map<Integer, CompiledScoreAttack> scoreAttacksById = new LinkedHashMap<>();
    private final Map<String, CompiledScoreAttack> scoreAttacksByLabel = new LinkedHashMap<>();
    private final Map<Integer, ScoreAttackRuleIr> rulesById = new LinkedHashMap<>();
    private final Map<String, ScoreAttackRuleIr> rulesByLabel = new LinkedHashMap<>();
    private final StatusCatalog statusCatalog;
    private List<CompiledSkill> orbSkills = List.of();
    private volatile CatalogIndexResponse catalogIndex;

    public MasterDataRegistry(MasterDataProperties properties) {
        Path compiledDir = resolveCompiledDir(properties);
        CompiledDataReader.ReadResult readResult;
        try {
            readResult = new CompiledDataReader().read(compiledDir);
        } catch (IOException ex) {
            throw new IllegalStateException("无法读取母版编译数据: " + compiledDir.toAbsolutePath(), ex);
        }
        CompiledMasterData data = readResult.masterData();
        this.dataRef.set(data);
        this.statusCatalog = StatusCatalog.from(data.specialStatuses());
        buildIndexes(data);
        CatalogIndexResponse index = readResult.catalogIndex();
        this.catalogIndex = index != null && !index.styles().isEmpty() && !index.skills().isEmpty()
                && !index.enemies().isEmpty() ? index : null;
    }

    private static Path resolveCompiledDir(MasterDataProperties properties) {
        Set<String> candidates = new LinkedHashSet<>();
        String configured = properties == null ? null : properties.resolvedCompiledDir();
        if (configured != null && !configured.isBlank()) {
            candidates.add(configured);
        }
        candidates.add("../data/compiled");
        candidates.add("../../data/compiled");
        candidates.add("data/compiled");
        List<String> tried = new ArrayList<>();
        for (String candidate : candidates) {
            Path path = Path.of(candidate).toAbsolutePath().normalize();
            tried.add(candidate + " (" + path + ")");
            if (Files.isRegularFile(path.resolve("manifest.json"))) {
                return path;
            }
        }
        throw new IllegalStateException("未找到 manifest.json，已尝试路径: " + String.join(", ", tried));
    }

    private void buildIndexes(CompiledMasterData data) {
        for (CompiledCharacter item : data.characters()) {
            charactersById.putIfAbsent(item.id(), item);
            charactersByLabel.putIfAbsent(item.label(), item);
        }
        for (CompiledStyle item : data.styles()) {
            stylesById.putIfAbsent(item.id(), item);
            stylesByLabel.putIfAbsent(item.label(), item);
            stylesByCharacter.computeIfAbsent(item.characterLabel(), key -> new ArrayList<>()).add(item);
        }
        for (CompiledSkill item : data.skills()) {
            putSkill(item);
        }
        for (CompiledCharacter character : data.characters()) {
            for (CompiledSkill item : character.masterSkills()) {
                putSkill(item);
            }
        }
        Map<Integer, CompiledPassive> masterPassivesMap = new LinkedHashMap<>();
        for (CompiledCharacter character : data.characters()) {
            for (CompiledPassive item : character.masterPassives()) {
                masterPassivesMap.putIfAbsent(item.id(), item);
            }
        }
        this.masterPassivesById = Map.copyOf(masterPassivesMap);
        Map<Integer, CompiledSkill> orbSkillsById = new LinkedHashMap<>();
        for (CompiledAccessory accessory : data.accessories()) {
            for (CompiledSkill item : accessory.orbSkills()) {
                putSkill(item);
                orbSkillsById.putIfAbsent(item.id(), item);
            }
        }
        this.orbSkills = List.copyOf(orbSkillsById.values());
        for (CompiledPassive item : data.passives()) {
            passivesById.putIfAbsent(item.id(), item);
            passivesByLabel.putIfAbsent(item.label(), item);
        }
        Map<Integer, CompiledSupportSkill> supportById = new LinkedHashMap<>();
        Map<String, CompiledSupportSkill> supportByLabel = new LinkedHashMap<>();
        for (CompiledSupportSkill item : data.supportSkills()) {
            supportById.putIfAbsent(item.id(), item);
            supportByLabel.putIfAbsent(item.label(), item);
        }
        this.supportSkillsById = Map.copyOf(supportById);
        this.supportSkillsByLabel = Map.copyOf(supportByLabel);
        Map<Integer, CompiledLatentAbility> latentById = new LinkedHashMap<>();
        Map<String, CompiledLatentAbility> latentByLabel = new LinkedHashMap<>();
        for (CompiledLatentAbility item : data.latentAbilities()) {
            latentById.putIfAbsent(item.id(), item);
            latentByLabel.putIfAbsent(item.label(), item);
        }
        this.latentAbilitiesById = Map.copyOf(latentById);
        this.latentAbilitiesByLabel = Map.copyOf(latentByLabel);
        Map<String, RoleAbilityIr> roleByLabel = new LinkedHashMap<>();
        for (RoleAbilityIr item : data.roleAbilities()) {
            if (item != null && !item.label().isBlank()) {
                roleByLabel.putIfAbsent(item.label(), item);
            }
        }
        this.roleAbilitiesByLabel = Map.copyOf(roleByLabel);
        for (CompiledAccessory item : data.accessories()) {
            accessoriesById.putIfAbsent(item.id(), item);
            accessoriesByLabel.putIfAbsent(item.label(), item);
        }
        for (CompiledBooster item : data.boosters()) {
            boostersById.putIfAbsent(item.id(), item);
            boostersByLabel.putIfAbsent(item.label(), item);
        }
        for (CompiledChip item : data.chips()) {
            chipsById.putIfAbsent(item.id(), item);
            chipsByLabel.putIfAbsent(item.label(), item);
        }
        for (CompiledEnemy item : data.enemies()) {
            enemiesById.putIfAbsent(item.id(), item);
            enemiesByLabel.putIfAbsent(item.label(), item);
        }
        for (CompiledScoreAttack item : data.scoreAttacks()) {
            scoreAttacksById.putIfAbsent(item.id(), item);
            scoreAttacksByLabel.putIfAbsent(item.label(), item);
            for (ScoreAttackRuleIr rule : item.rules()) {
                rulesById.putIfAbsent(rule.id(), rule);
                rulesByLabel.putIfAbsent(rule.label(), rule);
            }
        }
        stylesByCharacter.replaceAll((key, value) -> List.copyOf(value));
    }

    private void putSkill(CompiledSkill item) {
        skillsById.putIfAbsent(item.id(), item);
        skillsByLabel.putIfAbsent(item.label(), item);
    }

    public CompiledMasterData currentData() {
        return dataRef.get();
    }

    public StatusCatalog statusCatalog() {
        return statusCatalog;
    }

    public BattleConfigIr battleConfig() {
        return currentData().battleConfig();
    }

    public Optional<CompiledCharacter> findCharacterById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(charactersById.get(id));
    }

    public Optional<CompiledCharacter> findCharacterByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(charactersByLabel.get(label));
    }

    public Optional<CompiledStyle> findStyleById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(stylesById.get(id));
    }

    public Optional<CompiledStyle> findStyleByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(stylesByLabel.get(label));
    }

    public List<CompiledStyle> findStylesByCharacter(String characterLabel) {
        return characterLabel == null ? List.of()
                : stylesByCharacter.getOrDefault(characterLabel, List.of());
    }

    public Optional<CompiledSkill> findSkillById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(skillsById.get(id));
    }

    public Optional<CompiledSkill> findSkillByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(skillsByLabel.get(label));
    }

    /** 返回母版中按技能 ID 去重后的全部宝珠技能。 */
    public List<CompiledSkill> findAllOrbSkills() {
        return orbSkills;
    }

    public Optional<CompiledPassive> findPassiveById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(passivesById.get(id));
    }

    public Optional<CompiledPassive> findPassiveByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(passivesByLabel.get(label));
    }

    /** 按 ID 查找共鸣（支援）技能。 */
    public Optional<CompiledSupportSkill> findSupportSkillById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(supportSkillsById.get(id));
    }

    /** 按 ID 查找潜能能力。 */
    public Optional<CompiledLatentAbility> findLatentAbilityById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(latentAbilitiesById.get(id));
    }

    /** 按 ID 查找角色精通被动。 */
    public Optional<CompiledPassive> findMasterPassiveById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(masterPassivesById.get(id));
    }

    /** 按标签查找角色职能能力元数据。 */
    public Optional<RoleAbilityIr> findRoleAbilityByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(roleAbilitiesByLabel.get(label));
    }

    /** 返回全部角色职能能力元数据（按母版编译顺序）。 */
    public List<RoleAbilityIr> findAllRoleAbilities() {
        return List.copyOf(roleAbilitiesByLabel.values());
    }

    public Optional<CompiledAccessory> findAccessoryById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(accessoriesById.get(id));
    }

    public Optional<CompiledAccessory> findAccessoryByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(accessoriesByLabel.get(label));
    }

    public Optional<CompiledBooster> findBoosterById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(boostersById.get(id));
    }

    public Optional<CompiledBooster> findBoosterByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(boostersByLabel.get(label));
    }

    public Optional<CompiledChip> findChipById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(chipsById.get(id));
    }

    public Optional<CompiledChip> findChipByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(chipsByLabel.get(label));
    }

    public Optional<CompiledEnemy> findEnemyByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(enemiesByLabel.get(label));
    }

    public Optional<CompiledEnemy> findEnemyById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(enemiesById.get(id));
    }

    public Optional<CompiledScoreAttack> findScoreAttackById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(scoreAttacksById.get(id));
    }

    public Optional<CompiledScoreAttack> findScoreAttackByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(scoreAttacksByLabel.get(label));
    }

    public Optional<ScoreAttackRuleIr> findRuleById(Integer id) {
        return id == null ? Optional.empty() : Optional.ofNullable(rulesById.get(id));
    }

    public Optional<ScoreAttackRuleIr> findRuleByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(rulesByLabel.get(label));
    }

    public CatalogIndexResponse buildCatalogIndex() {
        CatalogIndexResponse cached = catalogIndex;
        if (cached != null) {
            return cached;
        }
        CompiledMasterData data = currentData();
        List<CatalogIndexItem> styles = data.styles().stream()
                .map(item -> new CatalogIndexItem(String.valueOf(item.id()), item.label(),
                        item.name().ja(), item.name().displayZh(), "style"))
                .toList();
        List<CatalogIndexItem> skills = data.skills().stream()
                .map(item -> new CatalogIndexItem(String.valueOf(item.id()), item.label(),
                        item.name().ja(), item.name().displayZh(), "skill"))
                .toList();
        List<CatalogIndexItem> enemies = data.enemies().stream()
                .map(item -> new CatalogIndexItem(String.valueOf(item.id()), item.label(),
                        item.name().ja(), item.name().displayZh(), "enemy"))
                .toList();
        CatalogIndexResponse built = new CatalogIndexResponse(styles, skills, enemies);
        catalogIndex = built;
        return built;
    }
}
