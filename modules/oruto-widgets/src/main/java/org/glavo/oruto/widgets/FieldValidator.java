package org.glavo.oruto.widgets;

import java.util.Objects;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Synchronous validator returning {@code null} when valid or a human-readable error message otherwise.
@FunctionalInterface
@NotNullByDefault
public interface FieldValidator<T> {
    /// Validates {@code value}, returning {@code null} when valid or an error message when invalid.
    @Nullable String validate(T value);

    /// Chains {@code next} after this validator, returning the first non-null error message.
    default FieldValidator<T> andThen(FieldValidator<T> next) {
        Objects.requireNonNull(next, "next");
        return value -> {
            @Nullable String first = validate(value);
            return first != null ? first : next.validate(value);
        };
    }

    /// Rejects {@code null} or blank strings with {@code message}.
    static FieldValidator<@Nullable String> required(String message) {
        Objects.requireNonNull(message, "message");
        return value -> (value == null || value.isBlank()) ? message : null;
    }

    /// Rejects strings shorter than {@code min} characters with {@code message}.
    static FieldValidator<@Nullable String> minLength(int min, String message) {
        if (min < 0) throw new IllegalArgumentException("min must be >= 0: " + min);
        Objects.requireNonNull(message, "message");
        return value -> (value == null ? 0 : value.length()) < min ? message : null;
    }

    /// Rejects strings longer than {@code max} characters with {@code message}.
    static FieldValidator<@Nullable String> maxLength(int max, String message) {
        if (max < 0) throw new IllegalArgumentException("max must be >= 0: " + max);
        Objects.requireNonNull(message, "message");
        return value -> (value != null && value.length() > max) ? message : null;
    }

    /// Rejects values for which {@code test} returns {@code false}.
    static <T> FieldValidator<T> predicate(Predicate<T> test, String message) {
        Objects.requireNonNull(test, "test");
        Objects.requireNonNull(message, "message");
        return value -> test.test(value) ? null : message;
    }
}
