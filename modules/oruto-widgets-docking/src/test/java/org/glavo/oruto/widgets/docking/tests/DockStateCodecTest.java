package org.glavo.oruto.widgets.docking.tests;

import java.util.List;
import java.util.Set;
import org.glavo.oruto.base.geometry.Rect;
import org.glavo.oruto.widgets.docking.DockLayout;
import org.glavo.oruto.widgets.docking.DockStateCodec;
import org.glavo.oruto.widgets.docking.DockZone;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Tests zero-reflection JSON persistence and multi-monitor unplug bounds clamping in {@link DockStateCodec}.
@NotNullByDefault
final class DockStateCodecTest {
    /// Round-trips complex layout, drops removed panels, and clamps offscreen floating windows.
    @Test void roundTripPruningAndClamping() {
        var layout = DockLayout.EMPTY
                .dockPanel("editor", "main", DockZone.CENTER)
                .dockPanel("console", "main", DockZone.BOTTOM)
                .dockPanel("removed", "main", DockZone.RIGHT)
                .floatPanel("inspector", new Rect(2500f, 100f, 400f, 300f));

        String json = DockStateCodec.encode(layout);
        var monitor = new Rect(0f, 0f, 1920f, 1080f);
        var restored = DockStateCodec.decode(json, Set.of("editor", "console", "inspector"), List.of(monitor));

        assertEquals(Set.of("editor", "console", "inspector"), restored.allPanelIds());
        assertFalse(restored.allPanelIds().contains("removed"));
        assertEquals(1, restored.floatingWindows().size());

        var clamped = restored.floatingWindows().getFirst().logicalBounds();
        assertTrue(clamped.x() >= 0f && clamped.maxX() <= 1920f, "Floating X must clamp inside primary monitor: " + clamped);
        assertTrue(clamped.y() >= 0f && clamped.maxY() <= 1080f, "Floating Y must clamp inside primary monitor: " + clamped);
    }

    /// Rejects malformed JSON or unsupported schema versions cleanly.
    @Test void rejectsMalformedOrWrongVersion() {
        assertThrows(IllegalArgumentException.class,
                () -> DockStateCodec.decode("{\"version\":99,\"root\":null,\"floating\":[]}", Set.of(), List.of()));
        assertThrows(IllegalArgumentException.class,
                () -> DockStateCodec.decode("{bad json", Set.of(), List.of()));
    }
}
