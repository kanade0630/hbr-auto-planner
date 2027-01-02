package com.hbr.planner.dsl;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * 全部 56 个 HBR 战斗内置函数的注册表。
 */
public final class DslFunctionRegistry {

    /** 内置函数总数。 */
    public static final int EXPECTED_FUNCTION_COUNT = 59;

    private static final DslFunctionRegistry DEFAULT = new DslFunctionRegistry(buildDefaults());

    private final Map<String, DslFunctionSpec> functions;

    private DslFunctionRegistry(Map<String, DslFunctionSpec> functions) {
        this.functions = Collections.unmodifiableMap(new LinkedHashMap<>(functions));
    }

    /**
     * 获取默认注册表（全局唯一、不可变）。
     */
    public static DslFunctionRegistry defaultRegistry() {
        return DEFAULT;
    }

    /**
     * 以给定签名集合构建自定义注册表（主要供审计器测试覆盖全部形参类型）。
     *
     * @param specs 函数签名集合
     * @return 不可变注册表
     */
    public static DslFunctionRegistry of(Collection<DslFunctionSpec> specs) {
        if (specs == null) {
            throw new IllegalArgumentException("specs must not be null");
        }
        Map<String, DslFunctionSpec> map = new LinkedHashMap<>();
        for (DslFunctionSpec spec : specs) {
            if (spec == null) {
                throw new IllegalArgumentException("specs must not contain null");
            }
            if (map.put(spec.name(), spec) != null) {
                throw new IllegalStateException("重复登记的函数: " + spec.name());
            }
        }
        return new DslFunctionRegistry(map);
    }

    /**
     * 按函数名查找签名。
     */
    public Optional<DslFunctionSpec> find(String name) {
        if (name == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(functions.get(name));
    }

    /**
     * 判断函数名是否为已知内置函数。
     */
    public boolean isKnown(String name) {
        return find(name).isPresent();
    }

    /**
     * 判断函数名是否为高阶谓词函数（形参包含 {@link DslParamType#PREDICATE}）。
     */
    public boolean isPredicateFunction(String name) {
        return find(name).map(DslFunctionSpec::acceptsPredicate).orElse(false);
    }

    /**
     * 全部内置函数签名，按登记顺序返回且不可变。
     */
    public List<DslFunctionSpec> allFunctions() {
        return List.copyOf(functions.values());
    }

    /**
     * 全部内置函数名，按登记顺序返回且不可变。
     */
    public List<String> allFunctionNames() {
        return List.copyOf(functions.keySet());
    }

    /**
     * 构建默认注册表内容。
     */
    private static Map<String, DslFunctionSpec> buildDefaults() {
        Map<String, DslFunctionSpec> map = new LinkedHashMap<>();
        // 0 参布尔函数（18 个）
        for (String name : List.of(
                "IsAttackNormal", "IsAttacker", "IsBlaster", "IsBreaker", "IsBroken", "IsBuffer",
                "IsCharging", "IsDead", "IsDebuffer", "IsDefender", "IsEnemyCharge", "IsFront",
                "IsHealer", "IsHighBoost", "IsHitWeak", "IsOverDrive", "IsPlayer", "IsReinforcedMode")) {
            register(map, name, List.of(), DslReturnType.BOOLEAN);
        }
        // 1 参标识符布尔函数（9 个）
        for (String name : List.of(
                "HasSkill", "IsCharacter", "IsNatureElement", "IsRole", "IsTargetWeakNatureElement",
                "IsTeam", "IsTerritory", "IsWeakElement", "IsZone")) {
            register(map, name, List.of(DslParamType.IDENTIFIER), DslReturnType.BOOLEAN);
        }
        // 0 参数值函数（27 个）
        for (String name : List.of(
                "BreakDownTurn", "BreakHitCount", "ConquestBikeLevel", "ConsumeSp", "DamageRate",
                "DarkMarkLevel", "DpRate", "ElementTranscendenceGauge", "EnemyChargeStep", "EnemyCount", "Ep", "FireMarkLevel", "HpIndex",
                "IceMarkLevel", "InfantilizedLevel", "LightMarkLevel", "MoraleLevel", "MotivationLevel", "OverDriveGauge",
                "Random", "RemoveDebuffCount", "Sp", "SynchroGauge", "TargetBreakDownTurn", "ThunderMarkLevel", "Token", "Turn")) {
            register(map, name, List.of(), DslReturnType.NUMBER);
        }
        // 1 参标识符数值函数（2 个）
        for (String name : List.of("AdditionalHitCount", "PlayedSkillCount")) {
            register(map, name, List.of(DslParamType.IDENTIFIER), DslReturnType.NUMBER);
        }
        // 1 参整数数值函数（2 个）
        for (String name : List.of("SpecialStatusCountByType", "SpecialStatusIconCountByType")) {
            register(map, name, List.of(DslParamType.INT), DslReturnType.NUMBER);
        }
        // 1 参谓词数值函数（1 个）
        register(map, "CountBC", List.of(DslParamType.PREDICATE), DslReturnType.NUMBER);
        if (map.size() != EXPECTED_FUNCTION_COUNT) {
            throw new IllegalStateException("内置函数数量应为 " + EXPECTED_FUNCTION_COUNT + "，实际为 " + map.size());
        }
        return map;
    }

    /**
     * 登记一个函数签名。
     */
    private static void register(
            Map<String, DslFunctionSpec> map,
            String name,
            List<DslParamType> paramTypes,
            DslReturnType returnType) {
        if (map.put(name, new DslFunctionSpec(name, paramTypes.size(), paramTypes.size(), paramTypes, returnType))
                != null) {
            throw new IllegalStateException("重复登记的函数: " + name);
        }
    }
}
