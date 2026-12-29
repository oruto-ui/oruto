package org.glavo.oruto.platform.sdl3.tests;

import java.lang.foreign.Arena;
import org.glavo.oruto.base.geometry.Size;
import org.glavo.oruto.spi.surface.*;
import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3InputMapper.*;
import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Exercises event conversion using synthetic SDL event bytes.
@NotNullByDefault
class Sdl3InputMapperTest {
    /// Physical keys take priority over translated symbols.
    @Test void keys() {
        for (int i = 0; i < 26; i++) assertEquals('A' + i, virtualKey(4 + i, 0));
        for (int i = 0; i < 10; i++) assertEquals('0' + (i + 1) % 10, virtualKey(30 + i, 0));
        for (int i = 0; i < 12; i++) assertEquals(112 + i, virtualKey(58 + i, 0));
        int[] navigation = {45, 36, 33, 46, 35, 34, 39, 37, 40, 38};
        for (int i = 0; i < navigation.length; i++) assertEquals(navigation[i], virtualKey(73 + i, 0));
        int[] modifiers = {17, 16, 18, 91, 17, 16, 18, 92};
        for (int i = 0; i < modifiers.length; i++) assertEquals(modifiers[i], virtualKey(224 + i, 0));
        assertEquals(15, modifiers(KMOD_RSHIFT | KMOD_LCTRL | KMOD_RALT | KMOD_LGUI));
        assertEquals(1, modifiers(KMOD_LSHIFT));
        assertEquals(2, modifiers(KMOD_RCTRL));
        assertEquals(4, modifiers(KMOD_LALT));
        assertEquals(8, modifiers(KMOD_RGUI));
    }

    /// Checks mouse bit order, wheel sign, stable touch and pen IDs.
    @Test void pointers() {
        int[] buttons = {1, 4, 2, 8, 16};
        for (int i = 0; i < buttons.length; i++) assertEquals(buttons[i], button(i + 1));
        var mapper = new Sdl3InputMapper();
        var size = new Size(640, 480);
        try (var arena = Arena.ofConfined()) {
            var e = arena.allocate(Sdl3Layouts.EVENT);
            e.set(JAVA_INT, 0, EVENT_MOUSE_WHEEL);
            e.set(JAVA_FLOAT, 28, 1);
            assertEquals(-48, mapper.pointer(e, size, 0, 0).scrollDeltaY());
            e.set(JAVA_INT, 32, MOUSEWHEEL_FLIPPED);
            e.set(JAVA_FLOAT, 28, 0.5f);
            var wheel = mapper.pointer(e, size, 0, 0);
            assertEquals(24, wheel.scrollDeltaY());
            assertTrue(wheel.preciseScroll());
            e.set(JAVA_INT, 0, EVENT_FINGER_DOWN);
            e.set(JAVA_FLOAT, 32, 0.5f);
            e.set(JAVA_FLOAT, 36, 0.25f);
            var finger = mapper.pointer(e, size, 0, 0);
            assertEquals(320, finger.logicalX());
            assertEquals(120, finger.logicalY());
            assertTrue(finger.pointerId() >= 100);
            e.set(JAVA_INT, 0, EVENT_FINGER_UP);
            assertEquals(finger.pointerId(), mapper.pointer(e, size, 0, 0).pointerId());
            e.set(JAVA_INT, 0, EVENT_PEN_DOWN);
            var pen = mapper.pointer(e, size, 0, 0);
            assertEquals(HostPointerKind.PEN, pen.kind());
            assertTrue(pen.pointerId() >= 1000);
        }
    }

    /// Verifies C offsets, per-device axis retention and relative mouse deltas.
    @Test void axes() {
        for (int p : new int[]{4, 8}) {
            var axis = Sdl3Layouts.forPointerSize(p).penAxis;
            assertEquals(40, Sdl3Layouts.offset(axis, "value"));
            assertEquals(48, axis.byteSize());
        }
        assertEquals(2, Sdl3WindowPolicy.flash(AttentionUrgency.CRITICAL));
        assertEquals(1, Sdl3WindowPolicy.flash(AttentionUrgency.INFORMATIONAL));
        assertEquals(0, Sdl3WindowPolicy.flash(null));
        assertEquals(WindowState.FULLSCREEN, Sdl3WindowPolicy.state(WINDOW_FULLSCREEN | WINDOW_MAXIMIZED));
        var mapper = new Sdl3InputMapper();
        try (var arena = Arena.ofConfined()) {
            var e = arena.allocate(Sdl3Layouts.EVENT);
            e.set(JAVA_INT, 0, EVENT_PEN_AXIS);
            e.set(JAVA_INT, 24, 1 << 30);
            e.set(JAVA_FLOAT, 40, .42f);
            mapper.pointer(e, Size.ZERO, 0, 0);
            e.set(JAVA_INT, 36, 1);
            e.set(JAVA_FLOAT, 40, 45);
            var sample = mapper.pointer(e, Size.ZERO, 0, 0);
            assertEquals(.42f, sample.pressure());
            assertEquals(HostStylusTool.ERASER, sample.stylusTool());
            assertEquals(Math.PI / 4, sample.tiltXRadians(), .0001);
            e.set(JAVA_INT, 0, EVENT_MOUSE_MOTION);
            e.set(JAVA_FLOAT, 36, -4);
            var motion = mapper.pointer(e, Size.ZERO, 0, 0);
            assertEquals(-4, motion.relativeDeltaX());
            assertEquals(45, motion.relativeDeltaY());
        }
    }
}
