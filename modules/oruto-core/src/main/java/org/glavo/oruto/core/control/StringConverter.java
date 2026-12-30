package org.glavo.oruto.core.control;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.text.ParsePosition;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Zero-reflection bidirectional converter between a domain value {@code T} and canonical text.
@NotNullByDefault
public interface StringConverter<T extends @Nullable Object> {
    /// Formats {@code value} as canonical display text (conventionally {@code ""} for {@code null}).
    String toString(@Nullable T value);

    /// Parses {@code text} into a domain value, throwing on malformed input.
    @Nullable T fromString(String text);

    /// Creates a converter from explicit formatting and parsing lambdas.
    static <T extends @Nullable Object> StringConverter<T> of(
            Function<? super @Nullable T, String> formatter,
            Function<String, ? extends @Nullable T> parser
    ) {
        Objects.requireNonNull(formatter, "formatter");
        Objects.requireNonNull(parser, "parser");
        return new StringConverter<>() {
            @Override
            public String toString(@Nullable T value) {
                return Objects.requireNonNull(formatter.apply(value), "formatter returned null");
            }

            @Override
            public @Nullable T fromString(String text) {
                return parser.apply(Objects.requireNonNull(text, "text"));
            }
        };
    }

    /// Standard base-10 integer converter.
    static StringConverter<Integer> integer() {
        return of(
                v -> v == null ? "" : Integer.toString(v),
                s -> {
                    String t = s.strip();
                    return t.isEmpty() ? null : Integer.valueOf(t);
                }
        );
    }

    /// Standard base-10 long converter.
    static StringConverter<Long> longValue() {
        return of(
                v -> v == null ? "" : Long.toString(v),
                s -> {
                    String t = s.strip();
                    return t.isEmpty() ? null : Long.valueOf(t);
                }
        );
    }

    /// Decimal double converter using {@link Locale#ROOT}.
    static StringConverter<Double> doubleValue(int maxFractionDigits) {
        return doubleValue(maxFractionDigits, Locale.ROOT);
    }

    /// Locale-aware decimal double converter.
    static StringConverter<Double> doubleValue(int maxFractionDigits, Locale locale) {
        if (maxFractionDigits < 0) throw new IllegalArgumentException("maxFractionDigits < 0: " + maxFractionDigits);
        Objects.requireNonNull(locale, "locale");
        return of(
                v -> {
                    if (v == null) return "";
                    var fmt = new DecimalFormat("0", DecimalFormatSymbols.getInstance(locale));
                    fmt.setGroupingUsed(false);
                    fmt.setMaximumFractionDigits(maxFractionDigits);
                    return fmt.format(v);
                },
                s -> {
                    String t = s.strip();
                    if (t.isEmpty()) return null;
                    var fmt = new DecimalFormat("0", DecimalFormatSymbols.getInstance(locale));
                    fmt.setGroupingUsed(false);
                    var pos = new ParsePosition(0);
                    Number parsed = fmt.parse(t, pos);
                    if (parsed == null || pos.getIndex() != t.length()) {
                        throw new IllegalArgumentException("Invalid number: " + s);
                    }
                    double d = parsed.doubleValue();
                    if (!Double.isFinite(d)) {
                        throw new IllegalArgumentException("Non-finite number: " + s);
                    }
                    return d;
                }
        );
    }

    /// Arbitrary-precision {@link BigDecimal} converter.
    static StringConverter<BigDecimal> bigDecimal() {
        return of(
                v -> v == null ? "" : v.stripTrailingZeros().toPlainString(),
                s -> {
                    String t = s.strip();
                    return t.isEmpty() ? null : new BigDecimal(t);
                }
        );
    }

    /// {@link LocalDate} converter backed by {@code formatter}.
    static StringConverter<LocalDate> localDate(DateTimeFormatter formatter) {
        Objects.requireNonNull(formatter, "formatter");
        return of(
                v -> v == null ? "" : formatter.format(v),
                s -> {
                    String t = s.strip();
                    return t.isEmpty() ? null : LocalDate.parse(t, formatter);
                }
        );
    }

    /// {@link LocalTime} converter backed by {@code formatter}.
    static StringConverter<LocalTime> localTime(DateTimeFormatter formatter) {
        Objects.requireNonNull(formatter, "formatter");
        return of(
                v -> v == null ? "" : formatter.format(v),
                s -> {
                    String t = s.strip();
                    return t.isEmpty() ? null : LocalTime.parse(t, formatter);
                }
        );
    }

    /// Concise {@link Duration} converter supporting ISO-8601 and human forms ({@code 150ms}, {@code 2.5s}, {@code 1m 30s}).
    static StringConverter<Duration> duration() {
        return of(
                v -> {
                    if (v == null) return "";
                    long millis = v.toMillis();
                    if (v.toNanosPart() % 1_000_000L == 0 && Math.abs(millis) < 1000L) {
                        return millis + "ms";
                    }
                    if (Math.abs(millis) % 60_000L == 0) {
                        return (millis / 60_000L) + "m";
                    }
                    if (Math.abs(millis) >= 60_000L && Math.abs(millis) % 1000L == 0) {
                        long totalSec = millis / 1000L;
                        long mins = totalSec / 60L;
                        long secs = Math.abs(totalSec % 60L);
                        return mins + "m " + secs + "s";
                    }
                    if (Math.abs(millis) % 1000L == 0) {
                        return (millis / 1000L) + "s";
                    }
                    return BigDecimal.valueOf(millis, 3).stripTrailingZeros().toPlainString() + "s";
                },
                s -> {
                    String t = s.strip();
                    if (t.isEmpty()) return null;
                    if (t.startsWith("PT") || t.startsWith("pt") || t.startsWith("-PT") || t.startsWith("+PT")) {
                        return Duration.parse(t.toUpperCase(Locale.ROOT));
                    }
                    String[] parts = t.toLowerCase(Locale.ROOT).split("\\s+");
                    Duration total = Duration.ZERO;
                    for (String part : parts) {
                        if (part.endsWith("ms")) {
                            double val = Double.parseDouble(part.substring(0, part.length() - 2));
                            total = total.plusMillis(Math.round(val));
                        } else if (part.endsWith("s")) {
                            double val = Double.parseDouble(part.substring(0, part.length() - 1));
                            total = total.plusNanos(Math.round(val * 1_000_000_000.0));
                        } else if (part.endsWith("m")) {
                            double val = Double.parseDouble(part.substring(0, part.length() - 1));
                            total = total.plusMillis(Math.round(val * 60_000.0));
                        } else if (part.endsWith("h")) {
                            double val = Double.parseDouble(part.substring(0, part.length() - 1));
                            total = total.plusMillis(Math.round(val * 3_600_000.0));
                        } else {
                            throw new IllegalArgumentException("Invalid duration: " + s);
                        }
                    }
                    return total;
                }
        );
    }

    /// Reflection-free enum converter matching labels from an explicit value list.
    static <E extends Enum<E>> StringConverter<E> enumValues(List<E> values, Function<? super E, String> labeler) {
        var copy = List.copyOf(Objects.requireNonNull(values, "values"));
        Objects.requireNonNull(labeler, "labeler");
        return of(
                v -> v == null ? "" : labeler.apply(v),
                s -> {
                    String t = s.strip();
                    if (t.isEmpty()) return null;
                    for (var value : copy) {
                        if (labeler.apply(value).equals(t)) {
                            return value;
                        }
                    }
                    throw new IllegalArgumentException("Unknown enum label: " + s);
                }
        );
    }
}
