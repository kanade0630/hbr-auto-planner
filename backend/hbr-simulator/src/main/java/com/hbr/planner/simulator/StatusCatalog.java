package com.hbr.planner.simulator;

import com.hbr.planner.model.ir.SpecialStatusIr;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** 特殊状态只读索引。 */
public final class StatusCatalog {

    private static final StatusCatalog EMPTY = new StatusCatalog(List.of());
    private static final String TAKEN_DAMAGE_LIMIT = "TakenDamageLimit";
    private static final int DEFAULT_TAKEN_DAMAGE_LIMIT_STATUS_ID = 244000112;

    private final List<SpecialStatusIr> all;
    private final Map<Integer, SpecialStatusIr> byId;
    private final Map<String, SpecialStatusIr> byLabel;
    private final Map<String, List<SpecialStatusIr>> byType;
    private final boolean hasCustomTakenDamageLimit;
    private final long defenseIdBloom;
    private final Map<Integer, String> defenseTypeById;

    private StatusCatalog(List<SpecialStatusIr> statuses) {
        this.all = List.copyOf(statuses);
        Map<Integer, SpecialStatusIr> idIndex = new LinkedHashMap<>();
        Map<String, SpecialStatusIr> labelIndex = new LinkedHashMap<>();
        Map<String, List<SpecialStatusIr>> typeIndex = new LinkedHashMap<>();
        Map<Integer, String> defenseIndex = new LinkedHashMap<>();
        long bloom = 0L;
        boolean customTakenDamageLimit = false;
        for (SpecialStatusIr status : all) {
            Objects.requireNonNull(status, "status must not be null");
            idIndex.putIfAbsent(status.id(), status);
            // 标签重复时保留首个条目，保证索引结果确定。
            labelIndex.putIfAbsent(status.label(), status);
            typeIndex.computeIfAbsent(status.type(), key -> new ArrayList<>()).add(status);
            if (!customTakenDamageLimit
                    && TAKEN_DAMAGE_LIMIT.equals(status.type())
                    && status.id() != DEFAULT_TAKEN_DAMAGE_LIMIT_STATUS_ID) {
                customTakenDamageLimit = true;
            }
            if (isDefenseType(status.type())) {
                defenseIndex.putIfAbsent(status.id(), status.type());
                bloom |= bloomBit(status.id());
            }
        }
        Map<String, List<SpecialStatusIr>> immutableTypeIndex = new LinkedHashMap<>();
        typeIndex.forEach((key, value) -> immutableTypeIndex.put(key, List.copyOf(value)));
        this.byId = Map.copyOf(idIndex);
        this.byLabel = Map.copyOf(labelIndex);
        this.byType = Map.copyOf(immutableTypeIndex);
        this.hasCustomTakenDamageLimit = customTakenDamageLimit;
        this.defenseIdBloom = bloom;
        this.defenseTypeById = defenseIndex.isEmpty() ? Map.of() : Map.copyOf(defenseIndex);
    }

    /** 判断状态类型是否属于承伤防御/防御辅助类别。 */
    private static boolean isDefenseType(String type) {
        if (type == null || type.isEmpty()) {
            return false;
        }
        if (type.startsWith("DefenseUp")) {
            return true;
        }
        return switch (type) {
            case "Provoke", "Invincible", "SuperIllusion", "SuperAvoidance",
                 "Immortality", "Cover", "ImmortalityDp", "SuperCover",
                 "DebuffGuard", "BreakGuard", "Dodge", "Barrier", "EAGuard" -> true;
            default -> false;
        };
    }

    /** 计算状态 ID 在 64 位布隆掩码中的位，用于在热路径无装箱跳过非防御状态。 */
    private static long bloomBit(int id) {
        int h = id * 0x9E3779B9;
        return 1L << (h & 63);
    }

    /** 返回空目录。 */
    public static StatusCatalog empty() {
        return EMPTY;
    }

    /** 从状态列表构建不可变目录。 */
    public static StatusCatalog from(List<SpecialStatusIr> statuses) {
        return new StatusCatalog(List.copyOf(Objects.requireNonNull(statuses, "statuses must not be null")));
    }

    public Optional<SpecialStatusIr> findById(int id) {
        return Optional.ofNullable(byId.get(id));
    }

    /**
     * 快速查询目录内缓存的承伤防御状态类型；布隆掩码未命中或不在防御映射中时返回 {@code null}。
     */
    public String cachedDefenseType(int id) {
        if ((defenseIdBloom & bloomBit(id)) == 0L) {
            return null;
        }
        return defenseTypeById.get(id);
    }

    /** 直接按 ID 查询状态定义（无 Optional 包装），未命中返回 {@code null}。 */
    public SpecialStatusIr rawById(int id) {
        return byId.get(id);
    }

    public Optional<SpecialStatusIr> findByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(byLabel.get(label));
    }

    public List<SpecialStatusIr> findByType(String type) {
        return type == null ? List.of() : byType.getOrDefault(type, List.of());
    }

    public String limitCategory(int id) {
        return findById(id).map(SpecialStatusIr::limitCategory).orElse("");
    }

    public String limitCategory(String label) {
        return findByLabel(label).map(SpecialStatusIr::limitCategory).orElse("");
    }

    public boolean forcedOne(int id) {
        return findById(id).map(SpecialStatusIr::forcedOne).orElse(false);
    }

    public boolean forcedOne(String label) {
        return findByLabel(label).map(SpecialStatusIr::forcedOne).orElse(false);
    }

    /** 是否存在除默认 ID（244000112）以外的 TakenDamageLimit 状态定义，供热路径跳过类型表查找。 */
    public boolean hasCustomTakenDamageLimit() {
        return hasCustomTakenDamageLimit;
    }

    public int size() {
        return all.size();
    }

    public List<SpecialStatusIr> all() {
        return all;
    }
}
