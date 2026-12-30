package org.glavo.oruto.test.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.control.RangeSlider;
import org.glavo.oruto.core.control.TextInput;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.widgets.ColumnWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.glavo.oruto.spi.controller.UINavigationAction;
import org.glavo.oruto.test.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/// Determinism and diagnostics for generated input.
@NotNullByDefault
final class UIMonkeyTest {
    /// Creates a fresh tree with editable and text targets.
    private static MonkeyReport run(long seed) {
        try (var platform = HeadlessTestPlatform.create(new Size(280, 80), 1, Color.WHITE)) {
            platform.mount(ScrollViewWidget.of(ColumnWidget.create().children(
                    RangeSlider.of(0, 10, 1, 2, 8), TextInput.of("Initial"))).fitWidth(true));
            var checks = new AtomicInteger();
            var report = UIMonkey.run(platform, MonkeyConfig.of(seed, 97).withInvariant(p -> {
                checks.incrementAndGet();
                var focus = p.runtime().focusManager();
                if (focus.isEditing()) assertNotNull(focus.currentFocus());
            }));
            assertEquals(97, checks.get());
            assertEquals(4, report.framesRendered());
            assertEquals(25, report.recentTranscript().size());
            assertTrue(report.clicks() > 0 && report.drags() > 0 && report.navigations() > 0);
            return report;
        }
    }

    /// Fresh runs with equal seeds produce equal counts, timestamps and input.
    @Test void replay() {
        assertEquals(run(456), run(456));
        assertNotEquals(run(456).recentTranscript(), run(457).recentTranscript());
    }

    /// The triggering intent and original widget failure survive wrapping.
    @Test void failure() {
        try (var platform = HeadlessTestPlatform.create(new Size(280, 80), 1, Color.WHITE)) {
            var slider = RangeSlider.of(0, 10, 1, 2, 8);
            platform.mount(slider);
            platform.sendNavigation(UINavigationAction.STEP_NEXT);
            platform.sendNavigation(UINavigationAction.CONFIRM);
            assertTrue(platform.runtime().focusManager().isEditing());
            var error = new IllegalStateException("Injected widget failure");
            slider.onNavigation(cx -> { throw error; });
            var config = MonkeyConfig.of(789).withWeights(0, 0, 0, 0, 0, 1, 0);
            var failure = assertThrows(AssertionError.class, () -> UIMonkey.run(platform, config));
            assertTrue(failure.getMessage().contains("seed=789 step=1"));
            assertTrue(failure.getMessage().contains("navigation "));
            assertSame(error, failure.getCause());
        }
    }

    /// Printable text reaches the editor with deterministic virtual timing.
    @Test void text() {
        try (var platform = HeadlessTestPlatform.create(new Size(280, 80), 1, Color.WHITE)) {
            var editor = TextInput.of("");
            platform.mount(editor);
            platform.runtime().focusManager().requestFocus(new FocusTarget(editor), true);
            var config = MonkeyConfig.of(101, 10).withWeights(0, 0, 0, 0, 0, 0, 1)
                    .withTimeStep(Duration.ofMillis(5), Duration.ofMillis(5));
            var report = UIMonkey.run(platform, config);
            assertEquals(10, editor.text().length());
            assertEquals(50_000_000, platform.nowNanos());
            assertEquals(1, report.framesRendered());
            assertThrows(IllegalArgumentException.class, () -> config.withWeights(0, 0, 0, 0, 0, 0, 0));
        }
    }
}
