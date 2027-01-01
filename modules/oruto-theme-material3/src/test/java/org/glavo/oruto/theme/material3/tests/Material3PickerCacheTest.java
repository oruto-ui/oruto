package org.glavo.oruto.theme.material3.tests;

import java.time.LocalDate;
import java.time.LocalTime;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.base.reactive.Signal;
import org.glavo.oruto.core.DirtyDomain;
import org.glavo.oruto.core.component.Widget;
import org.glavo.oruto.core.environment.Environment;
import org.glavo.oruto.core.widgets.TextWidget;
import org.glavo.oruto.test.HeadlessTestPlatform;
import org.glavo.oruto.theme.Theme;
import org.glavo.oruto.theme.material3.Material3Theme;
import org.glavo.oruto.theme.material3.component.M3DatePicker;
import org.glavo.oruto.theme.material3.component.M3TimePicker;
import org.glavo.oruto.theme.material3.internal.PickerShapeCacheStats;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/// Verifies that {@code M3CalendarGrid} and {@code M3TimeDial} reuse cached text layouts on repeated paints.
@NotNullByDefault
final class Material3PickerCacheTest {
    /// Builds a test environment with bundled fonts and Material 3 light theme.
    private static Environment env(Theme theme) {
        return theme.environment().with(TextWidget.FONTS, M3TestFonts.chain());
    }

    /// Recursively marks every widget in the subtree paint-dirty to force a genuine second paint pass.
    private static void markSubtreePaintDirty(Widget root) {
        root.markDirty(DirtyDomain.PAINT);
        for (var child : root.children()) {
            markSubtreePaintDirty(child);
        }
    }

    /// A second paint of an unchanged calendar grid must produce zero additional text-shaping cache misses.
    @Test
    void calendarGridReusesShapedLabelsOnSecondPaint() {
        var theme = Material3Theme.light();
        var date = Signal.of(LocalDate.of(2026, 4, 15));
        var picker = M3DatePicker.inline(date, d -> { if (d != null) date.set(d); }).materialize();
        try (var p = HeadlessTestPlatform.create(new Size(420, 520), 1f, theme.palette().canvas())) {
            PickerShapeCacheStats.reset();
            p.mount(picker, env(theme));
            int afterFirstPaint = PickerShapeCacheStats.calendarGridMisses();
            assertTrue(afterFirstPaint > 0, "Expected first calendar paint to populate shape cache");

            markSubtreePaintDirty(picker);
            p.renderFrame();
            assertEquals(afterFirstPaint, PickerShapeCacheStats.calendarGridMisses(),
                    "Expected unchanged second calendar paint to incur zero new shaping misses");
        }
    }

    /// A second paint of an unchanged time dial must produce zero additional text-shaping cache misses.
    @Test
    void timeDialReusesShapedLabelsOnSecondPaint() {
        var theme = Material3Theme.light();
        var time = Signal.of(LocalTime.of(10, 25));
        var picker = M3TimePicker.inline(time, time::set).materialize();
        try (var p = HeadlessTestPlatform.create(new Size(420, 560), 1f, theme.palette().canvas())) {
            PickerShapeCacheStats.reset();
            p.mount(picker, env(theme));
            int afterFirstPaint = PickerShapeCacheStats.timeDialMisses();
            assertTrue(afterFirstPaint > 0, "Expected first time dial paint to populate shape cache");

            markSubtreePaintDirty(picker);
            p.renderFrame();
            assertEquals(afterFirstPaint, PickerShapeCacheStats.timeDialMisses(),
                    "Expected unchanged second time dial paint to incur zero new shaping misses");
        }
    }
}
