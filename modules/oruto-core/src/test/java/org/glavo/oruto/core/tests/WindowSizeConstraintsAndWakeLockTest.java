package org.glavo.oruto.core.tests;

import java.util.ArrayList;
import java.util.List;
import org.glavo.oruto.core.widgets.BoxWidget;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.core.UIRuntime;
import org.glavo.oruto.core.host.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.spi.resource.ResourceLifecycleTracker;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Logical limits, inhibition leases and managed window delegation.
@NotNullByDefault
class WindowSizeConstraintsAndWakeLockTest {
    /// Zero disables a single bound.
    @Test void axes() {
        assertThrows(IllegalArgumentException.class, () -> new Size(Float.NaN, 0));
        assertThrows(IllegalArgumentException.class, () -> new Size(0, Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> new Size(-1, 0));
        assertThrows(IllegalArgumentException.class, () ->
                WindowSizeConstraints.between(new Size(11, 0), new Size(10, 0)));
        var bounds = WindowSizeConstraints.between(new Size(50, 0), new Size(0, 30));
        assertEquals(new Size(50, 30), bounds.constrain(new Size(20, 60)));
    }

    /// Overlapping display requests downgrade to the remaining system request.
    @Test void leases() {
        var changes = new ArrayList<String>();
        var tracker = new WakeLockTracker((d, s) -> changes.add(d + "/" + s));
        assertThrows(IllegalArgumentException.class, () -> tracker.acquire(WakeLockKind.SYSTEM, " "));
        var a = tracker.acquire(WakeLockKind.SYSTEM, "Export");
        var b = tracker.acquire(WakeLockKind.DISPLAY, "Movie");
        var c = tracker.acquire(WakeLockKind.DISPLAY, "Another");
        b.close();
        b.close();
        assertTrue(c.isActive());
        c.close();
        tracker.releaseAll();
        assertFalse(a.isActive());
        a.close();
        assertEquals(List.of("false/true", "true/true", "false/true", "false/false"), changes);
    }

    /// Managed state follows native notifications and restores maximized windows.
    @Test void manager() {
        try (var host = new VirtualOutputHost();
             var manager = new WindowManager(host, new ResourceLifecycleTracker(),
                     s -> (surface, scene, damage) -> true, RenderThreadingMode.INLINE)) {
            var window = manager.open(WindowSpec.of(new WindowDescriptor("Test", new Size(320, 240), true, true),
                    () -> BoxWidget.create()).minSize(new Size(400, 0)).initialState(WindowState.MAXIMIZED));
            var surface = (VirtualOutputSurface) window.surface();
            assertEquals(400, surface.metrics().logicalSize().width());
            assertEquals(WindowState.MAXIMIZED, window.windowState().peek());
            window.setFullscreen(true);
            assertEquals(WindowState.FULLSCREEN, window.windowState().peek());
            window.setFullscreen(false);
            assertEquals(WindowState.MAXIMIZED, window.windowState().peek());
            surface.setWindowState(WindowState.MINIMIZED);
            assertEquals(WindowState.MINIMIZED, window.windowState().peek());
            window.requestAttention(AttentionUrgency.CRITICAL);
            assertEquals(AttentionUrgency.CRITICAL, surface.attentionUrgency());
            window.cancelAttention();
            assertNull(surface.attentionUrgency());
        }
    }
}
