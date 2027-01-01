package org.glavo.oruto.widgets;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.time.temporal.WeekFields;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Shared localized 6x7 calendar matrix, week-boundary, and date-constraint helpers reused across
/// {@link CalendarWidget} and themed calendar pickers.
@NotNullByDefault
public final class CalendarModel {
    /// Total cells in a fixed 6-row by 7-column month matrix.
    public static final int CELL_COUNT = 42;

    /// Utility holder only.
    private CalendarModel() {}

    /// Resolves the localized first day of the week for {@code locale}.
    public static DayOfWeek firstDayOfWeek(Locale locale) {
        return WeekFields.of(Objects.requireNonNull(locale, "locale")).getFirstDayOfWeek();
    }

    /// Computes the date rendered in cell 0 of the fixed 6x7 grid for {@code month} starting on {@code firstDay}.
    public static LocalDate gridStart(YearMonth month, DayOfWeek firstDay) {
        Objects.requireNonNull(month, "month");
        Objects.requireNonNull(firstDay, "firstDay");
        LocalDate first = month.atDay(1);
        int offset = Math.floorMod(first.getDayOfWeek().getValue() - firstDay.getValue(), 7);
        return first.minusDays(offset);
    }

    /// Computes the date rendered in cell 0 of the fixed 6x7 grid for {@code month} under {@code locale}.
    public static LocalDate gridStart(YearMonth month, Locale locale) {
        return gridStart(month, firstDayOfWeek(locale));
    }

    /// Returns the cell date at index {@code cellIndex} within the 6x7 grid for {@code month}.
    public static LocalDate dateAt(YearMonth month, DayOfWeek firstDay, int cellIndex) {
        return gridStart(month, firstDay).plusDays(cellIndex);
    }

    /// Returns the cell index in `[0, 42)` for {@code date}, or {@code -1} if outside the displayed grid.
    public static int indexOf(LocalDate gridStart, LocalDate date) {
        long days = ChronoUnit.DAYS.between(Objects.requireNonNull(gridStart, "gridStart"),
                Objects.requireNonNull(date, "date"));
        return (days >= 0 && days < CELL_COUNT) ? (int) days : -1;
    }

    /// Returns the start date of the week containing {@code date} under {@code locale}.
    public static LocalDate weekStart(LocalDate date, Locale locale) {
        var firstDay = firstDayOfWeek(locale);
        int shift = Math.floorMod(Objects.requireNonNull(date, "date").getDayOfWeek().getValue() - firstDay.getValue(), 7);
        return date.minusDays(shift);
    }

    /// Returns the end date of the week containing {@code date} under {@code locale}.
    public static LocalDate weekEnd(LocalDate date, Locale locale) {
        return weekStart(date, locale).plusDays(6);
    }

    /// Reports whether {@code date} is selectable given optional inclusive bounds and a disabled predicate.
    public static boolean isDateEnabled(
            LocalDate date,
            @Nullable LocalDate minDate,
            @Nullable LocalDate maxDate,
            @Nullable Predicate<LocalDate> disabledPredicate
    ) {
        Objects.requireNonNull(date, "date");
        if (minDate != null && date.isBefore(minDate)) return false;
        if (maxDate != null && date.isAfter(maxDate)) return false;
        return disabledPredicate == null || !disabledPredicate.test(date);
    }

    /// Clamps {@code date} into the optional inclusive range `[minDate, maxDate]`.
    public static LocalDate clamp(LocalDate date, @Nullable LocalDate minDate, @Nullable LocalDate maxDate) {
        Objects.requireNonNull(date, "date");
        if (minDate != null && date.isBefore(minDate)) return minDate;
        if (maxDate != null && date.isAfter(maxDate)) return maxDate;
        return date;
    }
}
