package org.glavo.oruto.core.control;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNullByDefault;

/// Three-state text validator supporting partial draft editing and focus-loss fixup.
@NotNullByDefault
@FunctionalInterface
public interface TextValidator {
    /// Classifies {@code candidate} as invalid, incomplete/intermediate, or acceptable.
    ValidationState validate(String candidate);

    /// Normalizes an {@link ValidationState#INTERMEDIATE} draft on focus loss or Enter commit.
    default String fixup(String intermediate) {
        return intermediate;
    }

    /// Validates an integer within `[min, max]`, permitting `""` and leading `"-"` as intermediate drafts.
    static TextValidator integerRange(long min, long max) {
        if (min > max) throw new IllegalArgumentException("min > max: " + min + " > " + max);
        return new TextValidator() {
            @Override public ValidationState validate(String candidate) {
                if (candidate.isEmpty()) return ValidationState.INTERMEDIATE;
                if (candidate.equals("-")) {
                    return min < 0 ? ValidationState.INTERMEDIATE : ValidationState.INVALID;
                }
                if (candidate.equals("+")) {
                    return max >= 0 ? ValidationState.INTERMEDIATE : ValidationState.INVALID;
                }
                int start = (candidate.charAt(0) == '-' || candidate.charAt(0) == '+') ? 1 : 0;
                if (start == candidate.length()) return ValidationState.INTERMEDIATE;
                for (int i = start; i < candidate.length(); i++) {
                    char c = candidate.charAt(i);
                    if (c < '0' || c > '9') return ValidationState.INVALID;
                }
                try {
                    long value = Long.parseLong(candidate);
                    if (value >= min && value <= max) return ValidationState.ACCEPTABLE;
                    // Negative candidate still growing toward negative min, or positive still growing toward max.
                    if (value < 0 && min < 0 && value > max) {
                        return candidate.length() <= Long.toString(min).length()
                                ? ValidationState.INTERMEDIATE : ValidationState.INVALID;
                    }
                    if (value >= 0 && value < min && candidate.length() <= Long.toString(max).length()) {
                        return ValidationState.INTERMEDIATE;
                    }
                    return ValidationState.INVALID;
                } catch (NumberFormatException ignored) {
                    return ValidationState.INVALID;
                }
            }

            @Override public String fixup(String intermediate) {
                if (intermediate.isEmpty() || intermediate.equals("-") || intermediate.equals("+")) {
                    return Long.toString(Math.clamp(0L, min, max));
                }
                try {
                    long v = Long.parseLong(intermediate);
                    return Long.toString(Math.clamp(v, min, max));
                } catch (NumberFormatException ignored) {
                    return Long.toString(Math.clamp(0L, min, max));
                }
            }
        };
    }

    /// Validates a decimal number within `[min, max]` and up to {@code maxFractionDigits} fraction digits.
    static TextValidator doubleRange(double min, double max, int maxFractionDigits) {
        if (!Double.isFinite(min) || !Double.isFinite(max) || min > max || maxFractionDigits < 0) {
            throw new IllegalArgumentException("Invalid double range");
        }
        return new TextValidator() {
            @Override public ValidationState validate(String candidate) {
                if (candidate.isEmpty()) return ValidationState.INTERMEDIATE;
                if (candidate.equals("-") || candidate.equals("-.")) {
                    return min < 0 ? ValidationState.INTERMEDIATE : ValidationState.INVALID;
                }
                if (candidate.equals("+") || candidate.equals("+.") || candidate.equals(".")) {
                    return ValidationState.INTERMEDIATE;
                }
                int start = (candidate.charAt(0) == '-' || candidate.charAt(0) == '+') ? 1 : 0;
                int dots = 0;
                int fracDigits = 0;
                for (int i = start; i < candidate.length(); i++) {
                    char c = candidate.charAt(i);
                    if (c == '.') {
                        dots++;
                        if (dots > 1) return ValidationState.INVALID;
                    } else if (c >= '0' && c <= '9') {
                        if (dots == 1) fracDigits++;
                        if (fracDigits > maxFractionDigits) return ValidationState.INVALID;
                    } else {
                        return ValidationState.INVALID;
                    }
                }
                if (candidate.endsWith(".")) {
                    // Check integer part isn't wildly outside range.
                    String intPart = candidate.substring(0, candidate.length() - 1);
                    if (intPart.isEmpty() || intPart.equals("-") || intPart.equals("+")) {
                        return ValidationState.INTERMEDIATE;
                    }
                    try {
                        double v = Double.parseDouble(intPart);
                        return (v >= min - 1 && v <= max + 1) ? ValidationState.INTERMEDIATE : ValidationState.INVALID;
                    } catch (NumberFormatException ignored) {
                        return ValidationState.INVALID;
                    }
                }
                try {
                    double v = Double.parseDouble(candidate);
                    if (!Double.isFinite(v)) return ValidationState.INVALID;
                    if (v >= min && v <= max) return ValidationState.ACCEPTABLE;
                    if (v >= 0 && v < min) return ValidationState.INTERMEDIATE;
                    if (v < 0 && min < 0 && v > max) return ValidationState.INTERMEDIATE;
                    return ValidationState.INVALID;
                } catch (NumberFormatException ignored) {
                    return ValidationState.INVALID;
                }
            }

            @Override public String fixup(String intermediate) {
                String trimmed = intermediate.strip();
                while (trimmed.endsWith(".")) {
                    trimmed = trimmed.substring(0, trimmed.length() - 1);
                }
                if (trimmed.isEmpty() || trimmed.equals("-") || trimmed.equals("+")) {
                    return format(Math.clamp(0.0, min, max), maxFractionDigits);
                }
                try {
                    double v = Double.parseDouble(trimmed);
                    return format(Math.clamp(v, min, max), maxFractionDigits);
                } catch (NumberFormatException ignored) {
                    return format(Math.clamp(0.0, min, max), maxFractionDigits);
                }
            }
        };
    }

    /// Formats a double without trailing decimal points or unnecessary fractional zeros.
    private static String format(double value, int maxFractionDigits) {
        return BigDecimal.valueOf(value)
                .setScale(maxFractionDigits, RoundingMode.HALF_UP)
                .stripTrailingZeros()
                .toPlainString();
    }

    /// Validates text against {@code fullMatch}, returning `INTERMEDIATE` when {@code Matcher.hitEnd()} is true.
    static TextValidator regex(Pattern fullMatch) {
        Objects.requireNonNull(fullMatch, "fullMatch");
        return candidate -> {
            var matcher = fullMatch.matcher(candidate);
            if (matcher.matches()) return ValidationState.ACCEPTABLE;
            if (matcher.hitEnd()) return ValidationState.INTERMEDIATE;
            return ValidationState.INVALID;
        };
    }

    /// Rejects strings exceeding {@code maxCodePoints} Unicode code points.
    static TextValidator maxLength(int maxCodePoints) {
        if (maxCodePoints < 0) throw new IllegalArgumentException("maxCodePoints < 0: " + maxCodePoints);
        return candidate -> candidate.codePointCount(0, candidate.length()) <= maxCodePoints
                ? ValidationState.ACCEPTABLE : ValidationState.INVALID;
    }

    /// Composes multiple validators, returning the strictest state (`INVALID` > `INTERMEDIATE` > `ACCEPTABLE`).
    static TextValidator compose(TextValidator... validators) {
        var copy = validators.clone();
        for (var v : copy) Objects.requireNonNull(v, "validator");
        return new TextValidator() {
            @Override public ValidationState validate(String candidate) {
                var result = ValidationState.ACCEPTABLE;
                for (var v : copy) {
                    var state = v.validate(candidate);
                    if (state == ValidationState.INVALID) return ValidationState.INVALID;
                    if (state == ValidationState.INTERMEDIATE) result = ValidationState.INTERMEDIATE;
                }
                return result;
            }

            @Override public String fixup(String intermediate) {
                String current = intermediate;
                for (var v : copy) {
                    current = v.fixup(current);
                }
                return current;
            }
        };
    }
}
