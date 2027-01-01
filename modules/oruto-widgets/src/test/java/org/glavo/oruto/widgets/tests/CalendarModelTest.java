package org.glavo.oruto.widgets.tests;

import static org.junit.jupiter.api.Assertions.*;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Locale;
import org.glavo.oruto.widgets.CalendarModel;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Unit tests for shared {@link CalendarModel} grid, week-boundary, and constraint helpers.
@NotNullByDefault
final class CalendarModelTest {
    @Test
    void computesLocalizedGridBoundariesAndConstraints() {
        var ym = YearMonth.of(2026, 3); // March 1, 2026 is a Sunday.
        var usStart = CalendarModel.gridStart(ym, Locale.US);
        var deStart = CalendarModel.gridStart(ym, Locale.GERMANY);
        assertEquals(DayOfWeek.SUNDAY, usStart.getDayOfWeek());
        assertEquals(LocalDate.of(2026, 3, 1), usStart);
        assertEquals(DayOfWeek.MONDAY, deStart.getDayOfWeek());
        assertEquals(LocalDate.of(2026, 2, 23), deStart);

        assertEquals(0, CalendarModel.indexOf(usStart, LocalDate.of(2026, 3, 1)));
        assertEquals(41, CalendarModel.indexOf(usStart, usStart.plusDays(41)));
        assertEquals(-1, CalendarModel.indexOf(usStart, usStart.plusDays(42)));

        assertEquals(LocalDate.of(2026, 3, 1), CalendarModel.weekStart(LocalDate.of(2026, 3, 4), Locale.US));
        assertEquals(LocalDate.of(2026, 3, 7), CalendarModel.weekEnd(LocalDate.of(2026, 3, 4), Locale.US));

        var min = LocalDate.of(2026, 3, 5);
        var max = LocalDate.of(2026, 3, 20);
        assertFalse(CalendarModel.isDateEnabled(LocalDate.of(2026, 3, 4), min, max, null));
        assertTrue(CalendarModel.isDateEnabled(LocalDate.of(2026, 3, 5), min, max, null));
        assertFalse(CalendarModel.isDateEnabled(LocalDate.of(2026, 3, 10), min, max, d -> d.getDayOfMonth() == 10));
        assertEquals(min, CalendarModel.clamp(LocalDate.of(2026, 3, 1), min, max));
        assertEquals(max, CalendarModel.clamp(LocalDate.of(2026, 3, 30), min, max));
    }
}
