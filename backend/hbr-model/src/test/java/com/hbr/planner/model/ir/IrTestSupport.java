package com.hbr.planner.model.ir;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * IR 测试共享断言工具（仅测试作用域，不参与覆盖率统计）。
 */
final class IrTestSupport {

    private IrTestSupport() {
    }

    /**
     * 断言列表为不可变实现。
     *
     * @param list 待断言列表
     */
    static void assertImmutableList(List<?> list) {
        assertNotNull(list, "列表不应为 null");
        assertThrows(UnsupportedOperationException.class, () -> list.add(null));
        assertThrows(UnsupportedOperationException.class, list::clear);
    }

    /**
     * 断言映射为不可变实现。
     *
     * @param map 待断言映射
     */
    static void assertImmutableMap(Map<?, ?> map) {
        assertNotNull(map, "映射不应为 null");
        assertThrows(UnsupportedOperationException.class, () -> map.put(null, null));
        assertThrows(UnsupportedOperationException.class, map::clear);
    }

    /**
     * 通过反射调用 Record 的全部访问器，确保生成的访问器均被覆盖。
     *
     * @param instance Record 实例
     */
    static void touchAccessors(Object instance) {
        assertNotNull(instance, "实例不应为 null");
        for (RecordComponent component : instance.getClass().getRecordComponents()) {
            assertDoesNotThrow(() -> {
                component.getAccessor().invoke(instance);
            }, "访问器调用失败：" + component.getName());
        }
    }

    /**
     * 校验两个「内容相等但引用不同」的 Record 实例的值语义契约。
     *
     * @param first  第一个实例
     * @param second 第二个实例
     */
    static void exerciseRecordContract(Object first, Object second) {
        assertNotNull(first, "第一个实例不应为 null");
        assertNotNull(second, "第二个实例不应为 null");
        assertEquals(first, second, "equals 应判定为相等");
        assertEquals(second, first, "equals 应对称");
        assertEquals(first.hashCode(), second.hashCode(), "hashCode 应一致");
        assertNotNull(first.toString(), "toString 不应返回 null");
        assertFalse(first.toString().isEmpty(), "toString 不应返回空串");
        assertFalse(first.equals(null), "equals(null) 应为 false");
        assertFalse(first.equals("非 Record 实例"), "equals(异类型) 应为 false");
        touchAccessors(first);
        touchAccessors(second);
    }

    /**
     * 构建可变列表，便于验证防御性拷贝。
     *
     * @param items 初始元素
     * @param <T>   元素类型
     * @return 可变列表
     */
    @SafeVarargs
    static <T> List<T> mutableList(T... items) {
        List<T> list = new ArrayList<>();
        list.addAll(List.of(items));
        return list;
    }

    /**
     * 构建单键可变映射，便于验证防御性拷贝。
     *
     * @param key   键
     * @param value 值
     * @param <K>   键类型
     * @param <V>   值类型
     * @return 可变映射
     */
    static <K, V> Map<K, V> mutableMap(K key, V value) {
        Map<K, V> map = new HashMap<>();
        map.put(key, value);
        return map;
    }

    /**
     * 构建「键 -> 可变整数列表」映射，便于验证深层防御性拷贝。
     *
     * @param key    键
     * @param values 内层列表初始元素
     * @return 外层与内层均可变的映射
     */
    static Map<String, List<Integer>> mutableNestedIntListMap(String key, Integer... values) {
        Map<String, List<Integer>> map = new HashMap<>();
        List<Integer> inner = new ArrayList<>();
        inner.addAll(List.of(values));
        map.put(key, inner);
        return map;
    }

    /**
     * 断言列表为空且不可变。
     *
     * @param list 待断言列表
     */
    static void assertEmptyImmutableList(List<?> list) {
        assertNotNull(list, "列表不应为 null");
        assertTrue(list.isEmpty(), "列表应为空");
        assertImmutableList(list);
    }

    /**
     * 断言映射为空且不可变。
     *
     * @param map 待断言映射
     */
    static void assertEmptyImmutableMap(Map<?, ?> map) {
        assertNotNull(map, "映射不应为 null");
        assertTrue(map.isEmpty(), "映射应为空");
        assertImmutableMap(map);
    }
}
