package org.glavo.oruto.theme.material3.internal;

import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNullByDefault;

/// Internal test-observable counters tracking text-shaping cache misses in Material 3 picker components.
@NotNullByDefault
public final class PickerShapeCacheStats {
    /// Total layout engine invocations from {@code M3CalendarGrid}.
    private static final AtomicInteger CALENDAR_GRID_MISSES = new AtomicInteger();
    /// Total layout engine invocations from {@code M3TimeDial}.
    private static final AtomicInteger TIME_DIAL_MISSES = new AtomicInteger();

    private PickerShapeCacheStats() {}

    /// Records one calendar grid text-shaping cache miss.
    public static void recordCalendarGridMiss() {
        CALENDAR_GRID_MISSES.incrementAndGet();
    }

    /// Records one time dial text-shaping cache miss.
    public static void recordTimeDialMiss() {
        TIME_DIAL_MISSES.incrementAndGet();
    }

    /// Returns the cumulative calendar grid shaping cache misses since the last {@link #reset()}.
    public static int calendarGridMisses() {
        return CALENDAR_GRID_MISSES.get();
    }

    /// Returns the cumulative time dial shaping cache misses since the last {@link #reset()}.
    public static int timeDialMisses() {
        return TIME_DIAL_MISSES.get();
    }

    /// Resets all picker shaping cache miss counters to zero.
    public static void reset() {
        CALENDAR_GRID_MISSES.set(0);
        TIME_DIAL_MISSES.set(0);
    }
}
