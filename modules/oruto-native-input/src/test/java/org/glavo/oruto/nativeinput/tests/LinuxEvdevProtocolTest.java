package org.glavo.oruto.nativeinput.tests;

import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static java.lang.foreign.ValueLayout.*;
import static org.glavo.oruto.nativeinput.controller.LinuxEvdevProtocol.*;
import static org.junit.jupiter.api.Assertions.*;

/// Binary fixtures for native-order evdev records without device access.
@NotNullByDefault
final class LinuxEvdevProtocolTest {
    /// Decoding accepts unaligned records and preserves all unsigned identifier bits.
    @Test
    void readsHardwareIdentity() {
        var data = MemorySegment.ofArray(new byte[9]).asSlice(1);
        data.set(JAVA_SHORT_UNALIGNED, 0, (short) 3);
        data.set(JAVA_SHORT_UNALIGNED, 2, (short) 0x8123);
        data.set(JAVA_SHORT_UNALIGNED, 4, (short) 0xfedc);
        data.set(JAVA_SHORT_UNALIGNED, 6, (short) 0xffff);
        assertEquals(new InputId(3, 0x8123, 0xfedc, 0xffff), parseInputId(data));
        assertThrows(IndexOutOfBoundsException.class, () -> parseInputId(data.asSlice(0, 7)));
    }

    /// Both timestamp layouts carry the same unsigned type and code and signed value.
    @Test
    void decodesBothEventLayouts() {
        for (boolean wide : new boolean[]{false, true}) {
            int size = wide ? 24 : 16;
            assertEquals(size, inputEventBytes(wide));
            var data = MemorySegment.ofArray(new byte[size + 1]).asSlice(1);
            data.fill((byte) 0xff);
            data.set(JAVA_SHORT_UNALIGNED, size - 8, (short) 0x8001);
            data.set(JAVA_SHORT_UNALIGNED, size - 6, (short) 0xace0);
            data.set(JAVA_INT_UNALIGNED, size - 4, -3);
            assertEquals(new InputEvent(0x8001, 0xace0, -3), parseInputEvent(data, wide));
            assertThrows(IndexOutOfBoundsException.class, () -> parseInputEvent(data.asSlice(0, size - 1), wide));
        }
    }

    /// Requests encode the bitmap size, and missing bits do not identify devices.
    @Test
    void probesCapabilities() {
        assertEquals(0x80084520L, eviocgbit(EV_SYN, 8));
        assertEquals(0x80604521L, eviocgbit(EV_KEY, 96));
        assertEquals(0x80084522L, eviocgbit(EV_REL, 8));
        assertEquals(0x80184542L, eviocgabs(2));
        var events = MemorySegment.ofArray(new byte[]{(byte) 0x82});
        assertTrue(testBit(events, 1));
        assertTrue(testBit(events, 7));
        assertFalse(testBit(events, 8));
        assertFalse(testBit(events, -1));
        assertFalse(isGamepadOrJoystick(events, events));
        var keys = MemorySegment.ofArray(new byte[96]);
        keys.set(JAVA_BYTE, BTN_SOUTH / 8, (byte) 1);
        assertTrue(isGamepadOrJoystick(events, keys));
        events.fill((byte) 0);
        assertFalse(isGamepadOrJoystick(events, keys));
    }

    /// Calibration limits out-of-range input and handles extreme or degenerate axes.
    @Test
    void normalizesAbsoluteAxes() {
        var data = MemorySegment.ofArray(new int[]{128, 0, 256, 0, 0, 0});
        assertEquals(new AbsInfo(128, 0, 256), parseAbsInfo(data));
        assertEquals(0f, normalizeAbs(128, 0, 256));
        assertEquals(-1f, normalizeAbs(-1, 0, 256));
        assertEquals(1f, normalizeAbs(999, 0, 256));
        assertEquals(1f, normalizeAbs(Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MAX_VALUE));
        assertEquals(0f, normalizeAbs(5, 1, 1));
        assertEquals(0f, normalizeAbs(5, 1, -1));
        assertEquals(9, hatMaskFromAxes(-1, -1));
    }
}
