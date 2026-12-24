package com.hbr.planner.core.od;

import java.util.List;

/**
 * Shared argument validation helpers for the OverDrive package.
 *
 * <p>Every failure is reported as {@link IllegalArgumentException} so that callers only have to handle
 * a single exception type.
 */
final class OdValidation {

    private OdValidation() {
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

    static <T> List<T> copyOfNonNull(String name, List<T> values) {
        if (values == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
        for (int index = 0; index < values.size(); index++) {
            if (values.get(index) == null) {
                throw new IllegalArgumentException(name + "[" + index + "] must not be null");
            }
        }
        return List.copyOf(values);
    }
}
