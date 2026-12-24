package com.hbr.planner.core.hit;

import java.util.List;

/**
 * Shared argument validation helpers for the hit resolution package.
 *
 * <p>Every failure is reported as {@link IllegalArgumentException}.
 */
final class HitValidation {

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
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index) == null) {
                throw new IllegalArgumentException(name + "[" + index + "] must not be null");
            }
        }
        return List.copyOf(values);
    }
}
