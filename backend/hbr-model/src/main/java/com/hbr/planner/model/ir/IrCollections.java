package com.hbr.planner.model.ir;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * IR 包的集合与字符串规范化工具类（包级私有）。
 *
 * <p>所有不可变编译产物 Record 的紧凑构造器都通过本类完成防御性拷贝，
 * 保证对外暴露的集合永远是不可变实现。
 */
final class IrCollections {

    private IrCollections() {
    }

    /**
     * 复制列表并返回不可变实现。
     *
     * @param list 原始列表，允许为 {@code null}
     * @param <T>  元素类型
     * @return {@code null} 时返回空不可变列表，否则返回不可变副本
     */
    static <T> List<T> copyList(List<T> list) {
        return list == null ? List.of() : List.copyOf(list);
    }

    /**
     * 复制映射并返回不可变实现。
     *
     * @param map 原始映射，允许为 {@code null}
     * @param <K> 键类型
     * @param <V> 值类型
     * @return {@code null} 时返回空不可变映射，否则返回不可变副本
     */
    static <K, V> Map<K, V> copyMap(Map<K, V> map) {
        return map == null ? Map.of() : Map.copyOf(map);
    }

    /**
     * 深拷贝「键 -> 整数列表」形式的嵌套映射。
     *
     * @param map 原始映射，允许为 {@code null}，其值列表也允许为 {@code null}
     * @return 内外两层均为不可变实现的副本
     */
    static Map<String, List<Integer>> copyNestedIntListMap(Map<String, List<Integer>> map) {
        if (map == null) {
            return Map.of();
        }
        Map<String, List<Integer>> copied = new HashMap<>();
        for (Map.Entry<String, List<Integer>> entry : map.entrySet()) {
            copied.put(entry.getKey(), copyList(entry.getValue()));
        }
        return Map.copyOf(copied);
    }

    /**
     * 将 {@code null} 字符串规范化为空串。
     *
     * @param value 原始字符串，允许为 {@code null}
     * @return {@code null} 时返回空串，否则原样返回
     */
    static String emptyIfNull(String value) {
        return value == null ? "" : value;
    }

    /**
     * 校验参数非空。
     *
     * @param value   待校验的值
     * @param message 为空时抛出的异常信息
     * @param <T>     值类型
     * @return 校验通过后的原值
     */
    static <T> T requireNonNull(T value, String message) {
        return Objects.requireNonNull(value, message);
    }

    /**
     * 消除浮点负零，保证 {@code -0.0} 被规范化为 {@code 0.0}。
     *
     * @param value 原始浮点值
     * @return 规范化后的浮点值
     */
    static double normalizeZero(double value) {
        return value == 0.0 ? 0.0 : value;
    }

    /**
     * 按原始协议值构建不可变索引表，供协议枚举实现 O(1) 反查。
     *
     * @param values           枚举常量数组
     * @param rawValueAccessor 提取原始协议值的函数
     * @param <E>              枚举类型
     * @return 原始协议值到枚举常量的不可变映射
     */
    static <E> Map<String, E> indexByRaw(E[] values, Function<E, String> rawValueAccessor) {
        Map<String, E> index = new HashMap<>();
        for (E value : values) {
            index.put(rawValueAccessor.apply(value), value);
        }
        return Map.copyOf(index);
    }

    /**
     * 在不可变索引表中查找原始协议值。
     *
     * @param index 原始协议值到枚举常量的索引表
     * @param raw   原始协议值，允许为 {@code null}
     * @param <E>   枚举类型
     * @return 匹配的枚举常量；未精确匹配时返回 {@link Optional#empty()}
     */
    static <E> Optional<E> findByRaw(Map<String, E> index, String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(index.get(raw));
    }
}
