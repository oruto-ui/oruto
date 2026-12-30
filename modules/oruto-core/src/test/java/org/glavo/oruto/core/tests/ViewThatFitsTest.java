package org.glavo.oruto.core.tests;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.focus.FocusOrigin;
import org.glavo.oruto.core.focus.FocusTarget;
import org.glavo.oruto.core.layout.BoxConstraints;
import org.glavo.oruto.core.layout.LayoutContext;
import org.glavo.oruto.core.layout.LayoutMetrics;
import org.glavo.oruto.core.widgets.ViewThatFitsWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests {@link ViewThatFitsWidget} selection, single-measure invariant, isolation, and focus safety.
@NotNullByDefault
final class ViewThatFitsTest {
    /// Fixed-size focusable probe counting how many times it actually ran {@link #measure}.
    @NotNullByDefault
    private static final class Probe extends ContainerWidget {
        /// Total layout invocations.
        int measures;

        /// Creates a fixed-size focusable probe.
        Probe(float width, float height) {
            fixedSize(width, height);
            focusable(true);
        }

        /// Counts actual measure calls.
        @Override
        public LayoutMetrics measure(LayoutContext cx, BoxConstraints constraints) {
            measures++;
            return super.measure(cx, constraints);
        }
    }

    /// Selects the first fitting candidate on frame 1 and lays out only the winner.
    @Test void selectsFirstFittingAndMeasuresOnlyWinner() {
        var wide = new Probe(200, 32);
        var medium = new Probe(80, 32);
        var compact = new Probe(24, 24);
        var fits = ViewThatFitsWidget.of(wide, medium, compact);

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(300, 100), 1f, Color.WHITE);
            ui.mount(fits);
            ui.commitFrame(1L);

            assertEquals(0, fits.activeIndex());
            assertSame(wide, fits.activeCandidate());
            assertEquals(1, wide.measures);
            assertEquals(0, medium.measures);
            assertEquals(0, compact.measures);

            var snapshot = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertNotNull(snapshot.entry(wide, null));
            assertNull(snapshot.entry(medium, null));
            assertNull(snapshot.entry(compact, null));

            // Focus wide, then shrink so medium wins; focus must not stay stuck on hidden wide.
            assertTrue(ui.focusManager().requestFocus(new FocusTarget(wide), FocusOrigin.PROGRAMMATIC));
            ui.configureViewport(new Size(90, 100), 1f, Color.WHITE);
            ui.commitFrame(2L);

            assertEquals(1, fits.activeIndex());
            assertSame(medium, fits.activeCandidate());
            assertEquals(1, medium.measures);
            assertEquals(0, compact.measures);
            assertNull(ui.focusManager().currentFocus(), "Focus on inactive ViewThatFits candidate must clear");

            var afterResize = Objects.requireNonNull(ui.lastHitTestSnapshot());
            assertNull(afterResize.entry(wide, null));
            assertNotNull(afterResize.entry(medium, null));
            assertNull(afterResize.entry(compact, null));

            // Shrink below every candidate: fallback picks the last candidate.
            ui.configureViewport(new Size(16, 16), 1f, Color.WHITE);
            ui.commitFrame(3L);
            assertEquals(2, fits.activeIndex());
            assertSame(compact, fits.activeCandidate());
            assertEquals(1, compact.measures);
        }
    }
}
