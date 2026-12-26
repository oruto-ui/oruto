package org.glavo.oruto.charts.scale;

import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.DoubleFunction;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/// Adaptive epoch-millisecond scale choosing clean calendar intervals and labels via {@code java.time}.
@NotNullByDefault
public final class TimeScale implements AxisScale {
    /// Default UTC time scale.
    public static final TimeScale UTC = new TimeScale(ZoneOffset.UTC);

    /// Milliseconds per fixed interval step.
    private static final long[] FIXED_STEPS_MS = {
            1L, 5L, 10L, 25L, 50L, 100L, 500L,
            1_000L, 5_000L, 15_000L, 30_000L,
            60_000L, 5 * 60_000L, 15 * 60_000L, 30 * 60_000L,
            3_600_000L, 6 * 3_600_000L, 12 * 3_600_000L,
            86_400_000L, 7 * 86_400_000L
    };

    /// Formatter for millisecond precision.
    private static final DateTimeFormatter FMT_HMS_SSS = DateTimeFormatter.ofPattern("HH:mm:ss.SSS", Locale.ROOT);
    /// Formatter for sub-second / second precision.
    private static final DateTimeFormatter FMT_HMS_MS = DateTimeFormatter.ofPattern("HH:mm:ss.S", Locale.ROOT);
    /// Formatter for second precision.
    private static final DateTimeFormatter FMT_HMS = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
    /// Formatter for minute/hour precision.
    private static final DateTimeFormatter FMT_HM = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT);
    /// Formatter for day precision.
    private static final DateTimeFormatter FMT_MD = DateTimeFormatter.ofPattern("MMM d", Locale.ROOT);
    /// Formatter for month precision.
    private static final DateTimeFormatter FMT_YM = DateTimeFormatter.ofPattern("yyyy-MM", Locale.ROOT);
    /// Formatter for year precision.
    private static final DateTimeFormatter FMT_Y = DateTimeFormatter.ofPattern("yyyy", Locale.ROOT);
    /// Formatter for full tooltip timestamps.
    private static final DateTimeFormatter FMT_TOOLTIP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);

    /// Time zone used when formatting ticks and snapping calendar boundaries.
    private final ZoneId zone;

    /// Constructs a time scale in the given zone.
    private TimeScale(ZoneId zone) {
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    /// Returns a time scale using {@code zone}.
    public static TimeScale of(ZoneId zone) {
        return ZoneOffset.UTC.equals(zone) ? UTC : new TimeScale(zone);
    }

    /// Returns the active zone ID.
    public ZoneId zone() {
        return zone;
    }

    /// Maps epoch milliseconds linearly onto {@code [0, 1]}.
    @Override
    public double toNormalized(double value, AxisRange range) {
        if (!Double.isFinite(value)) return Double.NaN;
        return (value - range.min()) / range.span();
    }

    /// Inverts normalized position back to epoch milliseconds.
    @Override
    public double fromNormalized(double t, AxisRange range) {
        return range.min() + t * range.span();
    }

    /// Formats a tooltip timestamp for an epoch millisecond coordinate.
    @Override
    public String formatValue(double value, AxisRange range, Locale locale,
                              @Nullable DoubleFunction<String> customFormatter) {
        if (customFormatter != null) return customFormatter.apply(value);
        if (!Double.isFinite(value)) return "";
        var zdt = Instant.ofEpochMilli(Math.round(value)).atZone(zone);
        if (range.span() < 60_000.0) {
            return FMT_HMS_MS.withLocale(locale).format(zdt);
        }
        return FMT_TOOLTIP.withLocale(locale).format(zdt);
    }

    /// Selects an adaptive calendar or fixed-duration step producing roughly {@code targetCount} ticks.
    @Override
    public @Unmodifiable List<AxisTick> generateTicks(AxisRange range, int targetCount, Locale locale,
                                                      @Nullable DoubleFunction<String> customFormatter) {
        int count = Math.max(2, targetCount);
        double span = range.span();
        double rawStep = span / Math.max(1, count - 1);

        // Choose fixed millisecond interval when span is below ~2 months.
        long minMs = Math.round(range.min());
        long maxMs = Math.round(range.max());
        if (rawStep <= 14.0 * 86_400_000.0) {
            long step = FIXED_STEPS_MS[FIXED_STEPS_MS.length - 1];
            for (long candidate : FIXED_STEPS_MS) {
                if (candidate >= rawStep) {
                    step = candidate;
                    break;
                }
            }
            DateTimeFormatter fmt = pickFormatter(span, step).withLocale(locale);
            long offsetMs = zone.getRules().getOffset(Instant.ofEpochMilli(minMs)).getTotalSeconds() * 1000L;
            long first = (long) Math.ceil((double) (minMs + offsetMs) / step) * step - offsetMs;
            var ticks = new ArrayList<AxisTick>(count + 4);
            for (long t = first; t <= maxMs && ticks.size() < 128; t += step) {
                String label = customFormatter != null
                        ? customFormatter.apply(t)
                        : fmt.format(Instant.ofEpochMilli(t).atZone(zone));
                ticks.add(new AxisTick(t, label, true));
            }
            if (!ticks.isEmpty()) return List.copyOf(ticks);
            if (span < 1_000.0) {
                double mid = range.center();
                String label = customFormatter != null
                        ? customFormatter.apply(mid)
                        : fmt.format(Instant.ofEpochMilli(Math.round(mid)).atZone(zone));
                return List.of(new AxisTick(mid, label, true));
            }
        }

        // Calendar month/quarter/year/multi-year ticks for wide spans.
        double daysPerTick = rawStep / 86_400_000.0;
        double yearsPerTick = daysPerTick / 365.25;
        int monthStep = daysPerTick <= 45.0 ? 1
                : daysPerTick <= 120.0 ? 3
                : daysPerTick <= 240.0 ? 6
                : yearsPerTick <= 1.5 ? 12
                : yearsPerTick <= 3.0 ? 24
                : yearsPerTick <= 7.0 ? 60
                : yearsPerTick <= 15.0 ? 120
                : yearsPerTick <= 35.0 ? 240
                : yearsPerTick <= 75.0 ? 600
                : 1200;
        DateTimeFormatter fmt = (monthStep >= 12 ? FMT_Y : FMT_YM).withLocale(locale);
        ZonedDateTime cursor = Instant.ofEpochMilli(minMs).atZone(zone)
                .truncatedTo(ChronoUnit.DAYS).withDayOfMonth(1);
        if (monthStep >= 12) {
            int yearStep = monthStep / 12;
            int alignedYear = Math.floorDiv(cursor.getYear(), yearStep) * yearStep;
            cursor = cursor.withYear(alignedYear).withMonth(1);
        } else if (monthStep > 1) {
            int alignedMonth = ((cursor.getMonthValue() - 1) / monthStep) * monthStep + 1;
            cursor = cursor.withMonth(alignedMonth);
        }
        var ticks = new ArrayList<AxisTick>(count + 4);
        int advanceGuard = 0;
        while (cursor.toInstant().toEpochMilli() < minMs && advanceGuard++ < 240) {
            cursor = cursor.plusMonths(monthStep);
        }
        while (cursor.toInstant().toEpochMilli() <= maxMs && ticks.size() < 128) {
            long ms = cursor.toInstant().toEpochMilli();
            String label = customFormatter != null ? customFormatter.apply(ms) : fmt.format(cursor);
            ticks.add(new AxisTick(ms, label, true));
            cursor = cursor.plusMonths(monthStep);
        }
        if (ticks.isEmpty()) {
            double mid = range.center();
            String label = customFormatter != null
                    ? customFormatter.apply(mid)
                    : fmt.format(Instant.ofEpochMilli(Math.round(mid)).atZone(zone));
            ticks.add(new AxisTick(mid, label, true));
        }
        return List.copyOf(ticks);
    }

    /// Selects a concise time/date formatter matched to the visible span and tick interval.
    private static DateTimeFormatter pickFormatter(double spanMs, long stepMs) {
        if (stepMs < 100L) return FMT_HMS_SSS;
        if (stepMs < 1_000L) return FMT_HMS_MS;
        if (stepMs < 60_000L) return FMT_HMS;
        if (spanMs <= 2 * 86_400_000.0 && stepMs < 86_400_000L) return FMT_HM;
        if (spanMs <= 365.0 * 86_400_000.0) return FMT_MD;
        return FMT_YM;
    }
}
