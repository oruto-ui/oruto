package cloud.oruto.spi.tests;

import cloud.oruto.base.geometry.Point;
import cloud.oruto.base.geometry.Size;
import cloud.oruto.spi.host.WindowDescriptor;
import cloud.oruto.spi.host.WindowInitialPlacement;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Contract tests for `WindowInitialPlacement` and `WindowDescriptor` defaults.
@NotNullByDefault
class WindowInitialPlacementTest {
    /// Four-argument constructor defaults to cursor-display centering and `withInitialPlacement` preserves other fields.
    @Test void defaultsAndWithInitialPlacement() {
        var descriptor = new WindowDescriptor("Demo", new Size(800, 600), true, false);
        assertEquals(WindowInitialPlacement.CENTER_CURSOR_DISPLAY, descriptor.initialPlacement());

        var primary = descriptor.withInitialPlacement(WindowInitialPlacement.CENTER_PRIMARY);
        assertEquals("Demo", primary.title());
        assertEquals(new Size(800, 600), primary.initialLogicalSize());
        assertTrue(primary.resizable());
        assertFalse(primary.decorated());
        assertEquals(WindowInitialPlacement.CENTER_PRIMARY, primary.initialPlacement());

        var system = descriptor.withInitialPlacement(WindowInitialPlacement.SYSTEM_DEFAULT);
        assertEquals(WindowInitialPlacement.SYSTEM_DEFAULT, system.initialPlacement());

        var explicit = descriptor.withInitialPlacement(WindowInitialPlacement.at(120f, 90f));
        assertEquals(new WindowInitialPlacement.Explicit(new Point(120f, 90f)), explicit.initialPlacement());
    }

    /// Non-finite explicit window origins are rejected immediately.
    @Test void rejectsNonFiniteExplicitOrigins() {
        assertThrows(IllegalArgumentException.class, () -> WindowInitialPlacement.at(Float.NaN, 0f));
        assertThrows(IllegalArgumentException.class, () -> WindowInitialPlacement.at(0f, Float.POSITIVE_INFINITY));
        assertThrows(IllegalArgumentException.class, () -> WindowInitialPlacement.at(Float.NEGATIVE_INFINITY, 10f));
    }
}
