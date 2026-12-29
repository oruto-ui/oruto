package org.glavo.oruto.platform.xdg.tests;

import java.lang.foreign.MemorySegment;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.platform.xdg.internal.XdgWindowPolicy;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Native window management wire values without a display.
@NotNullByDefault
class XdgWindowPolicyTest {
    /// Fullscreen overrides maximized regardless of array order.
    @Test void configure() {
        assertEquals(WindowState.NORMAL, XdgWindowPolicy.state(MemorySegment.NULL));
        assertEquals(WindowState.MAXIMIZED, XdgWindowPolicy.state(MemorySegment.ofArray(new int[] {4, 1})));
        assertEquals(WindowState.FULLSCREEN, XdgWindowPolicy.state(MemorySegment.ofArray(new int[] {2, 1, 4})));
    }

    /// Checks placement flags, physical bounds and WM_SIZE_HINTS padding.
    @Test void hints() {
        var bounds = new WindowSizeConstraints(new Size(10, 12), new Size(90, 0));
        assertArrayEquals(new int[] {49, 5, 8, 100, 80, 15, 18, 135, Integer.MAX_VALUE, 0, 0, 0, 0, 0, 0, 0, 0, 0},
                XdgWindowPolicy.hints(bounds, 1.5f, true, 1, 5, 8, 100, 80));
        assertArrayEquals(new int[] {48, 0, 0, 40, 60, 40, 60, 40, 60, 0, 0, 0, 0, 0, 0, 0, 0, 0},
                XdgWindowPolicy.hints(bounds, 2, false, 0, 0, 0, 40, 60));
    }
}
