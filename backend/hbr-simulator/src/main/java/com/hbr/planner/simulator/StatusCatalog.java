package com.hbr.planner.simulator;

import com.hbr.planner.model.ir.SpecialStatusIr;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** 特殊状态只读索引。 */
public final class StatusCatalog {

    /** 无属性（或未指定属性）位掩码。 */
    public static final int ELEMENT_NONE = 0;
    /** 火属性位。 */
    public static final int ELEMENT_FIRE = 1 << 0;
    /** 冰属性位。 */
    public static final int ELEMENT_ICE = 1 << 1;
    /** 雷属性位。 */
    public static final int ELEMENT_THUNDER = 1 << 2;
    /** 光属性位。 */
    public static final int ELEMENT_LIGHT = 1 << 3;
    /** 暗属性位。 */
    public static final int ELEMENT_DARK = 1 << 4;
    /** 虚属性位。 */
    public static final int ELEMENT_VOID = 1 << 5;
    /** 五种常规元素属性位掩码合集。 */
    public static final int ELEMENT_FIVE_MASK =
            ELEMENT_FIRE | ELEMENT_ICE | ELEMENT_THUNDER | ELEMENT_LIGHT | ELEMENT_DARK;
    /** 全部属性位掩码合集（含虚属性）。 */
    public static final int ELEMENT_ALL_MASK = ELEMENT_FIVE_MASK | ELEMENT_VOID;

    private static final StatusCatalog EMPTY = new StatusCatalog(List.of());
    private static final String TAKEN_DAMAGE_LIMIT = "TakenDamageLimit";
    private static final int DEFAULT_TAKEN_DAMAGE_LIMIT_STATUS_ID = 244000112;
    /** 64 种属性掩码对应的不可变元素名称列表，热路径按掩码直接返回零分配。 */
    private static final List<String>[] ELEMENT_NAMES_BY_MASK = buildElementNamesTable();

    @SuppressWarnings("unchecked")
    private static List<String>[] buildElementNamesTable() {
        List<String>[] table = new List[ELEMENT_ALL_MASK + 1];
        for (int mask = 0; mask <= ELEMENT_ALL_MASK; mask++) {
            List<String> names = new ArrayList<>(6);
            if ((mask & ELEMENT_FIRE) != 0) {
                names.add("Fire");
            }
            if ((mask & ELEMENT_ICE) != 0) {
                names.add("Ice");
            }
            if ((mask & ELEMENT_THUNDER) != 0) {
                names.add("Thunder");
            }
            if ((mask & ELEMENT_LIGHT) != 0) {
                names.add("Light");
            }
            if ((mask & ELEMENT_DARK) != 0) {
                names.add("Dark");
            }
            if ((mask & ELEMENT_VOID) != 0) {
                names.add("Void");
            }
            table[mask] = List.copyOf(names);
        }
        return table;
    }

    private final List<SpecialStatusIr> all;
    private final Map<String, SpecialStatusIr> byLabel;
    private final Map<String, List<SpecialStatusIr>> byType;
    private final boolean hasCustomTakenDamageLimit;
    private final long defenseIdBloom;
    // 开放寻址原语键表：避免热路径 MapN.get(Integer) 的装箱分配与哈希盐扰动探测开销。
    private final int[] idTableKeys;
    private final SpecialStatusIr[] idTableValues;
    private final int idTableMask;
    private final int[] typeIdTableKeys;
    private final SpecialStatusIr[] typeIdTableValues;
    private final int typeIdTableMask;
    private final int[] defenseTableKeys;
    private final String[] defenseTableValues;
    private final int defenseTableMask;

    private StatusCatalog(List<SpecialStatusIr> statuses) {
        this.all = List.copyOf(statuses);
        Map<Integer, SpecialStatusIr> idIndex = new LinkedHashMap<>();
        Map<Integer, SpecialStatusIr> typeIdIndex = new LinkedHashMap<>();
        Map<String, SpecialStatusIr> labelIndex = new LinkedHashMap<>();
        Map<String, List<SpecialStatusIr>> typeIndex = new LinkedHashMap<>();
        Map<Integer, String> defenseIndex = new LinkedHashMap<>();
        long bloom = 0L;
        boolean customTakenDamageLimit = false;
        for (SpecialStatusIr status : all) {
            Objects.requireNonNull(status, "status must not be null");
            idIndex.putIfAbsent(status.id(), status);
            typeIdIndex.putIfAbsent(status.typeId(), status);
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
        this.byLabel = Map.copyOf(labelIndex);
        this.byType = Map.copyOf(immutableTypeIndex);
        this.hasCustomTakenDamageLimit = customTakenDamageLimit;
        this.defenseIdBloom = bloom;

        int idCap = tableCapacity(idIndex.size());
        this.idTableKeys = new int[idCap];
        this.idTableValues = new SpecialStatusIr[idCap];
        this.idTableMask = idCap - 1;
        for (Map.Entry<Integer, SpecialStatusIr> entry : idIndex.entrySet()) {
            insertIrEntry(idTableKeys, idTableValues, idTableMask, entry.getKey(), entry.getValue());
        }
        int typeIdCap = tableCapacity(typeIdIndex.size());
        this.typeIdTableKeys = new int[typeIdCap];
        this.typeIdTableValues = new SpecialStatusIr[typeIdCap];
        this.typeIdTableMask = typeIdCap - 1;
        for (Map.Entry<Integer, SpecialStatusIr> entry : typeIdIndex.entrySet()) {
            insertIrEntry(typeIdTableKeys, typeIdTableValues, typeIdTableMask, entry.getKey(), entry.getValue());
        }
        int defCap = tableCapacity(defenseIndex.size());
        this.defenseTableKeys = new int[defCap];
        this.defenseTableValues = new String[defCap];
        this.defenseTableMask = defCap - 1;
        for (Map.Entry<Integer, String> entry : defenseIndex.entrySet()) {
            int slot = mixKey(entry.getKey()) & defenseTableMask;
            while (defenseTableValues[slot] != null) {
                slot = (slot + 1) & defenseTableMask;
            }
            defenseTableKeys[slot] = entry.getKey();
            defenseTableValues[slot] = entry.getValue();
        }
    }

    private static int tableCapacity(int size) {
        int cap = 8;
        while (cap < size * 2) {
            cap <<= 1;
        }
        return cap;
    }

    private static int mixKey(int key) {
        int h = key * 0x9E3779B1;
        return h ^ (h >>> 16);
    }

    private static void insertIrEntry(
            int[] keys, SpecialStatusIr[] values, int mask, int key, SpecialStatusIr value) {
        int slot = mixKey(key) & mask;
        while (values[slot] != null) {
            slot = (slot + 1) & mask;
        }
        keys[slot] = key;
        values[slot] = value;
    }

    private static SpecialStatusIr lookupIr(
            int[] keys, SpecialStatusIr[] values, int mask, int key) {
        int slot = mixKey(key) & mask;
        SpecialStatusIr value = values[slot];
        if (value == null) {
            return null;
        }
        if (keys[slot] == key) {
            return value;
        }
        while (true) {
            slot = (slot + 1) & mask;
            value = values[slot];
            if (value == null) {
                return null;
            }
            if (keys[slot] == key) {
                return value;
            }
        }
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
        return Optional.ofNullable(rawById(id));
    }

    /**
     * 快速查询目录内缓存的承伤防御状态类型；布隆掩码未命中或不在防御映射中时返回 {@code null}。
     */
    public String cachedDefenseType(int id) {
        if ((defenseIdBloom & bloomBit(id)) == 0L || defenseTableValues.length == 0) {
            return null;
        }
        int slot = mixKey(id) & defenseTableMask;
        while (true) {
            String value = defenseTableValues[slot];
            if (value == null) {
                return null;
            }
            if (defenseTableKeys[slot] == id) {
                return value;
            }
            slot = (slot + 1) & defenseTableMask;
        }
    }

    /** 直接按 ID 查询状态定义（原语开放寻址零装箱），未命中返回 {@code null}。 */
    public SpecialStatusIr rawById(int id) {
        return lookupIr(idTableKeys, idTableValues, idTableMask, id);
    }

    public Optional<SpecialStatusIr> findByLabel(String label) {
        return label == null ? Optional.empty() : Optional.ofNullable(byLabel.get(label));
    }

    /** 直接按标签查询状态定义，未命中返回 {@code null}，避免热路径分配 {@link Optional}。 */
    public SpecialStatusIr rawByLabel(String label) {
        return label == null ? null : byLabel.get(label);
    }

    /** 按类型返回首个状态定义，未命中返回 {@code null}，避免包装 List 与 Optional 分配。 */
    public SpecialStatusIr firstByType(String type) {
        if (type == null) {
            return null;
        }
        List<SpecialStatusIr> list = byType.get(type);
        return list == null || list.isEmpty() ? null : list.get(0);
    }

    public List<SpecialStatusIr> findByType(String type) {
        return type == null ? List.of() : byType.getOrDefault(type, List.of());
    }

    public String limitCategory(int id) {
        SpecialStatusIr ir = rawById(id);
        String category = ir == null ? null : ir.limitCategory();
        return category == null ? "" : category;
    }

    public String limitCategory(String label) {
        SpecialStatusIr ir = label == null ? null : byLabel.get(label);
        String category = ir == null ? null : ir.limitCategory();
        return category == null ? "" : category;
    }

    public boolean forcedOne(int id) {
        SpecialStatusIr ir = rawById(id);
        return ir != null && ir.forcedOne();
    }

    public boolean forcedOne(String label) {
        SpecialStatusIr ir = label == null ? null : byLabel.get(label);
        return ir != null && ir.forcedOne();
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

    /** 直接按状态类型编号（typeId）查询首个匹配的状态定义，未命中返回 {@code null}。 */
    public SpecialStatusIr rawByTypeId(int typeId) {
        return lookupIr(typeIdTableKeys, typeIdTableValues, typeIdTableMask, typeId);
    }

    /** 将单个元素名称转换为属性位掩码（忽略大小写；武器类型、空值或未知名称返回 {@link #ELEMENT_NONE}）。 */
    public static int elementMaskFromName(String element) {
        if (element == null) {
            return ELEMENT_NONE;
        }
        // 规范名称直接命中零分配快路径，非规范大小写/空白再走兜底转换。
        switch (element) {
            case "Fire":
                return ELEMENT_FIRE;
            case "Ice":
                return ELEMENT_ICE;
            case "Thunder":
                return ELEMENT_THUNDER;
            case "Light":
                return ELEMENT_LIGHT;
            case "Dark":
                return ELEMENT_DARK;
            case "Void":
                return ELEMENT_VOID;
            default:
                break;
        }
        return switch (element.trim().toLowerCase(Locale.ROOT)) {
            case "fire" -> ELEMENT_FIRE;
            case "ice" -> ELEMENT_ICE;
            case "thunder" -> ELEMENT_THUNDER;
            case "light" -> ELEMENT_LIGHT;
            case "dark" -> ELEMENT_DARK;
            case "void" -> ELEMENT_VOID;
            default -> ELEMENT_NONE;
        };
    }

    /** 将元素名称列表合并为属性位掩码（{@code null} 安全，按位或累加）。 */
    public static int elementMaskFromNames(List<String> elements) {
        if (elements == null || elements.isEmpty()) {
            return ELEMENT_NONE;
        }
        int mask = ELEMENT_NONE;
        for (int i = 0; i < elements.size(); i++) {
            mask |= elementMaskFromName(elements.get(i));
        }
        return mask;
    }

    /**
     * 解析状态定义对应的属性位掩码：显式属性列表非空优先；否则当 {@code iconElement} 为真时
     * 从标签或类型文本中识别已知元素名（如 {@code SpecialStatus.FireAttackUp}）。
     */
    public static int elementMaskFromStatus(SpecialStatusIr ir, List<String> explicitElements) {
        int explicit = elementMaskFromNames(explicitElements);
        if (explicit != ELEMENT_NONE) {
            return explicit;
        }
        if (ir == null || !ir.iconElement()) {
            return ELEMENT_NONE;
        }
        int direct = elementMaskFromName(ir.type()) | elementMaskFromName(ir.label());
        if (direct != ELEMENT_NONE) {
            return direct;
        }
        // 分别检索 label 与 type，避免字符串拼接分配（等价于二者拼接后的子串包含判断）。
        String label = ir.label();
        String type = ir.type();
        int embedded = ELEMENT_NONE;
        if (containsEither(label, type, "Fire")) {
            embedded |= ELEMENT_FIRE;
        }
        if (containsEither(label, type, "Ice")) {
            embedded |= ELEMENT_ICE;
        }
        if (containsEither(label, type, "Thunder")) {
            embedded |= ELEMENT_THUNDER;
        }
        if (containsEither(label, type, "Light")) {
            embedded |= ELEMENT_LIGHT;
        }
        if (containsEither(label, type, "Dark")) {
            embedded |= ELEMENT_DARK;
        }
        if (containsEither(label, type, "Void")) {
            embedded |= ELEMENT_VOID;
        }
        return embedded;
    }

    /**
     * 判断状态属性掩码是否匹配本次攻击属性掩码。
     *
     * <p>无属性状态匹配所有攻击；虚属性攻击与虚属性状态均可桥接五种常规元素状态/攻击；
     * 其余情况按位与判断交集。攻击掩码为无属性时，仅无属性状态匹配。</p>
     */
    public static boolean elementMatchesAttack(int statusElementMask, int attackElementMask) {
        int statusMask = statusElementMask & ELEMENT_ALL_MASK;
        int attackMask = attackElementMask & ELEMENT_ALL_MASK;
        if (statusMask == ELEMENT_NONE) {
            return true;
        }
        if ((attackMask & ELEMENT_VOID) != 0 && (statusMask & ELEMENT_FIVE_MASK) != 0) {
            return true;
        }
        if ((statusMask & ELEMENT_VOID) != 0 && (attackMask & ELEMENT_FIVE_MASK) != 0) {
            return true;
        }
        return (statusMask & attackMask) != 0;
    }

    /** 判断两个非空候选串之一是否包含目标子串。 */
    private static boolean containsEither(String label, String type, String token) {
        return (label != null && label.contains(token)) || (type != null && type.contains(token));
    }

    /** 将属性位掩码还原为不可变的标准元素名称列表（固定按 Fire/Ice/Thunder/Light/Dark/Void 顺序）。 */
    public static List<String> elementNamesFromMask(int elementMask) {
        return ELEMENT_NAMES_BY_MASK[elementMask & ELEMENT_ALL_MASK];
    }

    /** 判断是否为异常状态类型（含眩晕、束缚、混乱、病毒、恐惧、SP 抑制、幼体化、毒与持续 SP 伤害）。 */
    public static boolean isAilmentType(String type) {
        if (type == null) {
            return false;
        }
        return switch (type) {
            case "Stun", "SuperStun", "Bind", "Confusion", "Virus", "FearOfDevil",
                 "SuppressSp", "Infantilized", "Venom", "ContinuousSpDamage" -> true;
            default -> false;
        };
    }

    /** 判断是否为限制角色行动的异常状态类型（眩晕、强眩晕、束缚、混乱、SP 抑制）。 */
    public static boolean isActionRestrictingAilmentType(String type) {
        if (type == null) {
            return false;
        }
        return switch (type) {
            case "Stun", "SuperStun", "Bind", "Confusion", "SuppressSp" -> true;
            default -> false;
        };
    }

    /** 判断状态定义是否属于异常状态（{@code null} 安全）。 */
    public static boolean isAilmentStatus(SpecialStatusIr ir) {
        return ir != null && isAilmentType(ir.type());
    }

    /** 判断状态类型是否为弱点植入（弱点覆盖或机制弱点改写）。 */
    public static boolean isWeaknessImplantType(String type) {
        return "ResistDownOverwrite".equals(type) || "ResistDownGimmick".equals(type);
    }
}
