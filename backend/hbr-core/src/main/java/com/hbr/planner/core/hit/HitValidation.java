package com.hbr.planner.core.hit;

import java.util.List;

/**
 * Shared argument validation helpers for the hit resolution package.
 *
 * <p>Every failure is reported as {@link IllegalArgumentException}.
 */
final class HitValidation {

    // JDK 不可变列表实现类，其元素天然非空且列表不可变，可直接复用引用避免二次拷贝。
    private static final Class<?> LIST_EMPTY_CLASS = List.of().getClass();
    private static final Class<?> LIST_ONE_CLASS = List.of("a").getClass();
    private static final Class<?> LIST_TWO_CLASS = List.of("a", "b").getClass();
    private static final Class<?> LIST_N_CLASS = List.of("a", "b", "c").getClass();

    private HitValidation() {
    }

    static void requireNonNull(String name, Object value) {
        if (value == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
    }

    static void requireNonNegative(String name, int value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be >= 0: " + value);
        }
    }

    static void requireFinite(String name, double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite: " + value);
        }
    }

    static void requireNonNegativeFinite(String name, double value) {
        requireFinite(name, value);
        if (value < 0.0) {
            throw new IllegalArgumentException(name + " must be >= 0: " + value);
        }
    }

    static void requirePositiveFinite(String name, Double value) {
        requireFinite(name, value);
        if (value <= 0.0) {
            throw new IllegalArgumentException(name + " must be > 0: " + value);
        }
    }

    static double[] cloneNonNegative(String name, double[] values) {
        requireNonNull(name, values);
        double[] copy = values.clone();
        for (int index = 0; index < copy.length; index++) {
            requireNonNegativeFinite(name + "[" + index + "]", copy[index]);
        }
        return copy;
    }

    static <T> List<T> copyOfNonNull(String name, List<T> values) {
        requireNonNull(name, values);
        Class<?> type = values.getClass();
        if (type == LIST_EMPTY_CLASS || type == LIST_ONE_CLASS
                || type == LIST_TWO_CLASS || type == LIST_N_CLASS) {
            return values;
        }
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index) == null) {
                throw new IllegalArgumentException(name + "[" + index + "] must not be null");
            }
        }
        return List.copyOf(values);
    }
}
