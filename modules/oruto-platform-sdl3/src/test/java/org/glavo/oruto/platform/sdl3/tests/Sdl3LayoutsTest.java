package org.glavo.oruto.platform.sdl3.tests;

import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Verifies both C data models without loading SDL.
@NotNullByDefault
class Sdl3LayoutsTest {
    /// Checks structure sizes and offsets for each pointer width.
    @Test void layouts() {
        assertEquals(128, Sdl3Layouts.EVENT.byteSize());
        for (int p : new int[]{4, 8}) {
            var m = Sdl3Layouts.forPointerSize(p);
            assertEquals(32, m.window.byteSize());
            assertEquals(40, m.keyboard.byteSize());
            assertEquals(37, Sdl3Layouts.offset(m.keyboard, "repeat"));
            assertEquals(48, m.motion.byteSize());
            assertEquals(40, m.button.byteSize());
            assertEquals(56, m.wheel.byteSize());
            assertEquals(56, m.finger.byteSize());
            assertEquals(52, Sdl3Layouts.offset(m.finger, "windowID"));
            assertEquals(24 + p * 2, m.user.byteSize());
            assertEquals(24 + p, Sdl3Layouts.offset(m.user, "data2"));
            assertEquals(16 + 2 * p, m.input.byteSize());
            assertEquals(24 + 2 * p, m.editing.byteSize());
            assertEquals(16 + 2 * p, Sdl3Layouts.offset(m.editing, "start"));
            assertEquals(p == 4 ? 40 : 48, m.drop.byteSize());
            assertEquals(24 + 2 * p, Sdl3Layouts.offset(m.drop, "data"));
            assertEquals(16 + 4 * p, m.surface.byteSize());
            assertEquals(16 + p, Sdl3Layouts.offset(m.surface, "pixels"));
            assertEquals(16, m.rect.byteSize());
            assertEquals(16, m.fRect.byteSize());
            assertEquals(p * 2, m.dialogFileFilter.byteSize());
        }
        assertThrows(IllegalArgumentException.class, () -> Sdl3Layouts.forPointerSize(2));
    }
}
