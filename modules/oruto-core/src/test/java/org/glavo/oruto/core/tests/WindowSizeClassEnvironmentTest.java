package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.base.geometry.*;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.component.ContainerWidget;
import org.glavo.oruto.core.environment.*;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.spi.host.WindowDescriptor;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Window-level breakpoints and nested navigation.
@NotNullByDefault
class WindowSizeClassEnvironmentTest {
    /// Class boundaries include the lower endpoint.
    @Test void thresholds() {
        float[] widths = {600, 840, 1200, 1600};
        for (int i = 0; i < widths.length; i++) {
            var next = WindowSizeClass.values()[i + 1];
            assertEquals(WindowSizeClass.values()[i], WindowSizeClass.forWidth(widths[i] - .1f));
            assertEquals(next, WindowSizeClass.forWidth(widths[i]));
            assertTrue(next.isAtLeast(next));
        }
        assertEquals(WindowSizeClass.COMPACT, WindowSizeClass.forWidth(Float.NaN));
        assertEquals(WindowSizeClass.EXTRA_LARGE, WindowSizeClass.forWidth(Float.POSITIVE_INFINITY));
        assertEquals(WindowHeightSizeClass.COMPACT, WindowHeightSizeClass.forHeight(479.9f));
        assertEquals(WindowHeightSizeClass.MEDIUM, WindowHeightSizeClass.forHeight(480));
        assertEquals(WindowHeightSizeClass.MEDIUM, WindowHeightSizeClass.forHeight(899.9f));
        assertEquals(WindowHeightSizeClass.EXPANDED, WindowHeightSizeClass.forHeight(900));
    }

    /// Captures the environment before the first layout.
    @NotNullByDefault
    private static final class Probe extends ContainerWidget {
        /// Snapshot at attachment.
        Environment initial = Environment.empty();
        /// Reads the initial classes without waiting for a frame.
        @Override protected void onMount() { initial = environment(); }
    }

    /// Owner and popup share breakpoints, with no snapshot churn within a class.
    @Test void window() {
        try (var host = new VirtualOutputHost();
             var window = host.createWindow(new WindowDescriptor("Test", new Size(1280, 800), true, true));
             var session = new WindowHostSession(host, window, new UIRuntime(), (surface, scene, damage) -> true,
                     new ResourceLifecycleTracker(), RenderThreadingMode.INLINE)) {
            var root = new Probe();
            session.mount(root);
            assertEquals(WindowSizeClass.LARGE, root.initial.get(Environment.WINDOW_SIZE_CLASS));
            assertEquals(WindowHeightSizeClass.MEDIUM, root.initial.get(Environment.WINDOW_HEIGHT_SIZE_CLASS));
            for (float width : new float[] {1320, 1400}) {
                window.resize(new Size(width, 800), 1);
                assertSame(root.initial, root.environment());
            }
            var popup = new Probe();
            try (var child = session.openPopup(new PopupAnchor(Rect.EMPTY, Point.ZERO, PopupFlipRule.NONE),
                    new Size(240, 180), popup)) {
                assertEquals(WindowSizeClass.LARGE, popup.initial.get(Environment.WINDOW_SIZE_CLASS));
                assertEquals(WindowHeightSizeClass.MEDIUM, popup.initial.get(Environment.WINDOW_HEIGHT_SIZE_CLASS));
            }
            window.resize(new Size(500, 800), 1);
            assertEquals(WindowSizeClass.COMPACT, root.environment().get(Environment.WINDOW_SIZE_CLASS));
            window.resize(new Size(500, 900), 1);
            assertEquals(WindowHeightSizeClass.EXPANDED, root.environment().get(Environment.WINDOW_HEIGHT_SIZE_CLASS));

            var calls = new ArrayList<String>();
            session.setBackHandler(() -> calls.add("application"));
            var outer = session.pushBackHandler(() -> calls.add("outer"));
            var inner = session.pushBackHandler(() -> { calls.add("inner"); return false; });
            window.setFocused(true);
            assertTrue(host.dispatchBack());
            inner.run();
            inner.run();
            assertTrue(host.dispatchBack());
            outer.run();
            assertTrue(host.dispatchBack());
            assertEquals(List.of("inner", "outer", "outer", "application"), calls);
        }
    }
}
