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

    private StatusCatalog(List<SpecialStatusIr> statuses) {
        this.all = List.copyOf(statuses);
        Map<Integer, SpecialStatusIr> idIndex = new LinkedHashMap<>();
        Map<String, SpecialStatusIr> labelIndex = new LinkedHashMap<>();
        Map<String, List<SpecialStatusIr>> typeIndex = new LinkedHashMap<>();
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
        }
        Map<String, List<SpecialStatusIr>> immutableTypeIndex = new LinkedHashMap<>();
        typeIndex.forEach((key, value) -> immutableTypeIndex.put(key, List.copyOf(value)));
        this.byId = Map.copyOf(idIndex);
        this.byLabel = Map.copyOf(labelIndex);
        this.byType = Map.copyOf(immutableTypeIndex);
        this.hasCustomTakenDamageLimit = customTakenDamageLimit;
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
