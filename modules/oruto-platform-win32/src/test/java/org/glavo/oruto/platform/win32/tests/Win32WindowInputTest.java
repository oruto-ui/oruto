package org.glavo.oruto.platform.win32.tests;

import java.lang.foreign.Arena;
import org.glavo.oruto.platform.win32.internal.*;
import org.glavo.oruto.spi.surface.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static org.junit.jupiter.api.Assertions.*;

/// Platform-independent Windows SDK verification.
@NotNullByDefault
class Win32WindowInputTest {
    /// Checks x86 and x64 offsets, scales and device data.
    @Test void models() {
        for (int p : new int[]{4, 8}) {
            var abi = Win32Abi.of(p);
            assertEquals(p == 4 ? 20 : 32, abi.flashInfo.byteSize());
            assertEquals(p, Win32Abi.offset(abi.flashInfo, "hwnd"));
            assertEquals(32, Win32Abi.offset(abi.minMaxInfo, "ptMaxTrackSize"));
            assertEquals(8 + 2 * p, abi.rawHeader.byteSize());
            assertEquals(8 + p, abi.rawDevice.byteSize());
            assertEquals(24, abi.rawMouse.byteSize());
            assertEquals(12, Win32Abi.offset(abi.rawMouse, "lLastX"));
            long n = p == 4 ? 88 : 96;
            assertEquals(n, abi.pointerInfo.byteSize());
            assertEquals(n + 24, abi.penInfo.byteSize());
            try (var a = Arena.ofConfined()) {
                var pen = a.allocate(abi.penInfo);
                pen.set(JAVA_INT, n, 4);
                pen.set(JAVA_INT, n + 4, 15);
                pen.set(JAVA_INT, n + 8, 512);
                pen.set(JAVA_INT, n + 12, 180);
                pen.set(JAVA_INT, n + 16, -45);
                var sample = WindowInput.axes(new HostPointerEvent(2, HostPointerKind.PEN, HostPointerAction.MOVE,
                        0, 0, 0, 0, 0, 0, 0, 0), pen, abi);
                assertEquals(.5f, sample.pressure());
                assertEquals(HostStylusTool.ERASER, sample.stylusTool());
                assertEquals(-Math.PI / 4, sample.tiltXRadians(), .0001);
                assertEquals(Math.PI, sample.twistRadians(), .0001);
            }
        }
        assertEquals(2, WindowInput.delta(3, 1.5f));
        assertEquals(160, Win32WindowPolicy.outer(100, 144, 10));
        assertEquals(0x80000003, Win32WindowPolicy.executionFlags(true, false));
        assertEquals(0x80000001, Win32WindowPolicy.executionFlags(false, true));
    }
}
