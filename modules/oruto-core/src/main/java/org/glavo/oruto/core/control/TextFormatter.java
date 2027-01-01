package org.glavo.oruto.core.control;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Immutable, reusable coordinator pairing {@link StringConverter}, optional {@link TextEditFilter},
/// optional {@link TextValidator}, nullability, and commit timing policy.
@NotNullByDefault
public record TextFormatter<T extends @Nullable Object>(
        StringConverter<T> converter,
        @Nullable TextEditFilter editFilter,
        @Nullable TextValidator validator,
        @Nullable T defaultValue,
        FormatterCommitPolicy commitPolicy,
        boolean allowNull
) {
    /// Outcome of attempting to validate and parse draft text.
    @NotNullByDefault
    public sealed interface ParseResult<T extends @Nullable Object> permits
            ParseResult.Valid,
            ParseResult.Intermediate,
            ParseResult.Invalid {
        /// Draft validated and parsed cleanly.
        @NotNullByDefault
        record Valid<T extends @Nullable Object>(@Nullable T value) implements ParseResult<T> {}
        /// Draft is a valid partial input awaiting completion or blur fixup.
        @NotNullByDefault
        record Intermediate<T extends @Nullable Object>() implements ParseResult<T> {}
        /// Draft is invalid or unparseable.
        @NotNullByDefault
        record Invalid<T extends @Nullable Object>(String reason) implements ParseResult<T> {}
    }

    /// Validates non-null converter and commit policy.
    public TextFormatter {
        Objects.requireNonNull(converter, "converter");
        Objects.requireNonNull(commitPolicy, "commitPolicy");
    }

    /// Creates a nullable formatter with {@link FormatterCommitPolicy#LIVE_WHEN_VALID}.
    public static <T extends @Nullable Object> TextFormatter<T> of(StringConverter<T> converter) {
        return new TextFormatter<>(converter, null, null, null, FormatterCommitPolicy.LIVE_WHEN_VALID, true);
    }

    /// Convenience preset for integers constrained to {@code [min, max]}.
    public static TextFormatter<Integer> integerRange(int min, int max) {
        return TextFormatter.of(StringConverter.integer())
                .validator(TextValidator.integerRange(min, max))
                .defaultValue(Math.clamp(0, min, max))
                .allowNull(false);
    }

    /// Convenience preset for doubles constrained to {@code [min, max]}.
    public static TextFormatter<Double> doubleRange(double min, double max, int maxFractionDigits) {
        return TextFormatter.of(StringConverter.doubleValue(maxFractionDigits))
                .validator(TextValidator.doubleRange(min, max, maxFractionDigits))
                .defaultValue(Math.clamp(0.0, min, max))
                .allowNull(false);
    }

    /// Convenience preset for {@link LocalDate} values formatted with {@code formatter}.
    public static TextFormatter<LocalDate> localDate(DateTimeFormatter formatter) {
        return TextFormatter.of(StringConverter.localDate(formatter));
    }

    /// Returns a copy with updated {@link TextEditFilter}.
    public TextFormatter<T> editFilter(@Nullable TextEditFilter filter) {
        return new TextFormatter<>(converter, filter, validator, defaultValue, commitPolicy, allowNull);
    }

    /// Returns a copy with updated {@link TextValidator}.
    public TextFormatter<T> validator(@Nullable TextValidator v) {
        return new TextFormatter<>(converter, editFilter, v, defaultValue, commitPolicy, allowNull);
    }

    /// Returns a copy with updated fallback value.
    public TextFormatter<T> defaultValue(@Nullable T value) {
        return new TextFormatter<>(converter, editFilter, validator, value, commitPolicy, allowNull);
    }

    /// Returns a copy with updated {@link FormatterCommitPolicy}.
    public TextFormatter<T> commitPolicy(FormatterCommitPolicy policy) {
        return new TextFormatter<>(converter, editFilter, validator, defaultValue, policy, allowNull);
    }

    /// Returns a copy updating whether empty/{@code null} values are accepted.
    public TextFormatter<T> allowNull(boolean allow) {
        return new TextFormatter<>(converter, editFilter, validator, defaultValue, commitPolicy, allow);
    }

    /// Formats {@code value} into canonical display text.
    public String format(@Nullable T value) {
        return converter.toString(value);
    }

    /// Validates and parses {@code text} without throwing on malformed interactive input.
    public ParseResult<T> parse(String text) {
        Objects.requireNonNull(text, "text");
        if (validator != null) {
            var state = validator.validate(text);
            if (state == ValidationState.INVALID) {
                return new ParseResult.Invalid<>("Validation rejected input");
            }
            if (state == ValidationState.INTERMEDIATE) {
                return new ParseResult.Intermediate<>();
            }
        }
        try {
            @Nullable T value = converter.fromString(text);
            if (value == null && !allowNull) {
                return new ParseResult.Intermediate<>();
            }
            return new ParseResult.Valid<>(value);
        } catch (RuntimeException ex) {
            String msg = ex.getMessage();
            return new ParseResult.Invalid<>(msg != null ? msg : ex.getClass().getSimpleName());
        }
    }
}
