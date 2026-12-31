package com.hbr.planner.core.damage;

import java.util.ArrayList;
import java.util.List;

/**
 * Shared argument validation for the damage kernel.
 */
final class DamageValidation {

    // JDK 不可变列表实现类（空列表、单元素、双元素、三元素及以上），其元素天然非空且不可变。
    private static final Class<?> LIST_EMPTY_CLASS = List.of().getClass();
    private static final Class<?> LIST_ONE_CLASS = List.of("a").getClass();
    private static final Class<?> LIST_TWO_CLASS = List.of("a", "b").getClass();
    private static final Class<?> LIST_N_CLASS = List.of("a", "b", "c").getClass();

    private DamageValidation() {
    }

    static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }

    static void requireNonNegative(double value, String name) {
        if (value < 0.0) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }

    static void requireNonNegative(int value, String name) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must not be negative: " + value);
        }
    }

    static void requireNonNull(Object value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
    }

    /**
     * Returns an immutable copy of {@code values}.
     *
     * @throws IllegalArgumentException if the list or any of its elements is {@code null}
     */
    static <T> List<T> immutableCopy(List<T> values, String name) {
        requireNonNull(values, name);
        Class<?> type = values.getClass();
        if (type == LIST_EMPTY_CLASS || type == LIST_ONE_CLASS
                || type == LIST_TWO_CLASS || type == LIST_N_CLASS) {
            return values;
        }
        List<T> copy = new ArrayList<>(values.size());
        for (T value : values) {
            requireNonNull(value, name + " element");
            copy.add(value);
        }
        return List.copyOf(copy);
    }
}
