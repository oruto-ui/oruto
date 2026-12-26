package org.glavo.oruto.widgets;

import java.time.LocalDate;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Inclusive calendar date interval whose end date is never before its start date.
@SuppressWarnings("exports")
@NotNullByDefault
public record DateRange(LocalDate start, LocalDate end) {
    /// Rejects null endpoints or inverted intervals.
    public DateRange {
        Objects.requireNonNull(start);
        Objects.requireNonNull(end);
        if (end.isBefore(start)) {
            throw new IllegalArgumentException("DateRange end (" + end + ") precedes start (" + start + ")");
        }
    }

    /// Returns a normalized interval ordering `a` and `b` chronologically.
    public static DateRange ordered(LocalDate a, LocalDate b) {
        Objects.requireNonNull(a);
        Objects.requireNonNull(b);
        return a.isAfter(b) ? new DateRange(b, a) : new DateRange(a, b);
    }

    /// Whether `date` falls within `[start, end]` inclusive.
    public boolean contains(LocalDate date) {
        Objects.requireNonNull(date);
        return !date.isBefore(start) && !date.isAfter(end);
    }
}
