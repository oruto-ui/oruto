package org.glavo.oruto.platform.swing.tests;

import java.time.Duration;
import org.glavo.oruto.platform.swing.internal.SwingInteractionHints;
import org.glavo.oruto.spi.host.InteractionHints;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for Swing/AWT desktop interaction property mapping.
@NotNullByDefault
final class SwingInteractionHintsTest {
    /// Verifies integer conversion, clamping, and safe fallback on missing or invalid properties.
    @Test
    void mapsDesktopProperties() {
        var mapped = SwingInteractionHints.mapDesktopProperties(500, 7);
        assertEquals(Duration.ofMillis(500), mapped.doubleClickInterval());
        assertEquals(7f, mapped.mouseDragDistanceDp());

        var clamped = SwingInteractionHints.mapDesktopProperties(50, -3);
        assertEquals(InteractionHints.MIN_DOUBLE_CLICK_INTERVAL, clamped.doubleClickInterval());
        assertEquals(InteractionHints.DEFAULT.mouseDragDistanceDp(), clamped.mouseDragDistanceDp());

        assertEquals(InteractionHints.DEFAULT, SwingInteractionHints.mapDesktopProperties(null, "invalid"));
    }
}
