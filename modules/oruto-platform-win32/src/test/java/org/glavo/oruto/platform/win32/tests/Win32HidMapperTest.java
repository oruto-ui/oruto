package org.glavo.oruto.platform.win32.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.controller.*;
import org.glavo.oruto.platform.win32.internal.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

import java.lang.foreign.*;
import static java.lang.foreign.ValueLayout.*;

/// Synthetic Win64 HID collections.
@NotNullByDefault
final class Win32HidMapperTest {
    /// Checks identity, sibling suppression and USB button order.
    @Test void identity() {
        try (var a = Arena.ofConfined()) {
            var data = a.allocate(32, 4);
            data.set(JAVA_INT, 4, 2);
            data.set(JAVA_INT, 8, 0x54c);
            data.set(JAVA_INT, 12, 0xce6);
            data.set(JAVA_SHORT, 20, (short) 1);
            data.set(JAVA_SHORT, 22, (short) 5);
            var row = Win32HidMapper.device(data, "USB", null).mapping();
            assertTrue(row.evaluateButton(GamepadButton.SOUTH, new boolean[]{false,true}, new float[0], new int[0]));
            assertNull(Win32HidMapper.device(data, "HID#IG_00", null));
            assertNull(Win32HidMapper.device(data, "USB", "054c:0ce6"));
            data.set(JAVA_INT, 8, 0x28de);
            data.set(JAVA_INT, 12, 0x11ff);
            assertNull(Win32HidMapper.device(data, "USB", null));
            data.set(JAVA_INT, 8, 123);
            assertEquals("HID Gamepad", Win32HidMapper.device(data, "USB", null).mapping().name());
            data.set(JAVA_SHORT, 22, (short) 6);
            assertNull(Win32HidMapper.device(data, "USB", null));
        }
    }

    /// Ranges, sign extension and hat null state.
    @Test void values() {
        try (var a = Arena.ofConfined()) {
            var data = a.allocate(72, 4);
            data.set(JAVA_SHORT, 0, (short) 1);
            data.set(JAVA_BYTE, 12, (byte) 1);
            data.set(JAVA_SHORT, 18, (short) 16);
            data.set(JAVA_SHORT, 56, (short) 48);
            data.set(JAVA_SHORT, 58, (short) 49);
            for (int max : new int[]{255, 65535}) {
                data.set(JAVA_INT, 44, max);
                var values = Win32HidMapper.values(data);
                assertEquals(2, values.size());
                assertEquals(-1, values.getFirst().normalize(0));
                assertEquals(1, values.getLast().normalize(max));
            }
            data.set(JAVA_INT, 40, -32768);
            data.set(JAVA_INT, 44, 32767);
            assertEquals(-1, Win32HidMapper.values(data).getFirst().normalize(32768));
            int i = 1;
            for (int mask : new int[]{1,3,2,6,4,12,8,9,0}) assertEquals(mask, Win32HidMapper.hat(i++, 1, 8));
        }
    }
}
