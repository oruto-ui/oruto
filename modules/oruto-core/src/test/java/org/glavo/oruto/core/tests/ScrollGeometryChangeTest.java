package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.scroll.ScrollGeometry;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.core.widgets.ScrollViewWidget;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Verifies projected, deduplicated scroll-geometry observers fire only on distinct transitions.
@NotNullByDefault
final class ScrollGeometryChangeTest {
    /// Fires only when `offsetY > 100` changes state, ignoring intra-state pixel movement.
    @Test void deduplicatesScrollViewTransitions() {
        var events = new ArrayList<String>();
        var scroll = new ScrollViewWidget(BoxWidget.create().size(200, 600))
                .onScrollGeometryChange(g -> g.offsetY() > 100, (prev, next) -> events.add(prev + "->" + next));

        try (var ui = new UIRuntime()) {
            ui.configureViewport(new Size(200, 200), 1f, Color.WHITE);
            ui.mount(scroll);
            ui.commitFrame(1L);
            assertTrue(events.isEmpty());

            for (double y : new double[]{20, 50, 99}) {
                scroll.scrollTo(0, y);
                ui.commitFrame((long) y + 10);
            }
            assertTrue(events.isEmpty(), "Scrolling below threshold must not notify");

            scroll.scrollTo(0, 101);
            ui.commitFrame(200L);
            assertEquals(List.of("false->true"), events);

            for (double y : new double[]{150, 200}) {
                scroll.scrollTo(0, y);
                ui.commitFrame((long) y + 200);
            }
            assertEquals(List.of("false->true"), events);

            scroll.scrollTo(0, 80);
            ui.commitFrame(500L);
            assertEquals(List.of("false->true", "true->false"), events);

            // Unmounting disposes the observer.
            ui.unmount();
            ui.commitFrame(600L);
            scroll.scrollTo(0, 150);
            assertEquals(2, events.size());
        }

        // Direct ScrollGeometry helpers.
        var g = new ScrollGeometry(0, 50, 0, 0, 0, 100, 200, 200, 200, 300);
        assertEquals(0.5, g.progressY(), 1e-6);
        assertEquals(0.0, g.progressX(), 1e-6);
        assertTrue(g.isAtStart());
        assertTrue(g.isAtEnd());
        assertFalse(g.isAtTop());
        assertFalse(g.isAtBottom());
    }
}
