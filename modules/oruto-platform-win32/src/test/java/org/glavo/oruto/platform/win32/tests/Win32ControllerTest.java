package org.glavo.oruto.platform.win32.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.win32.Win32PlatformHost;
import org.glavo.oruto.platform.win32.internal.Win32XInputParser;
import org.glavo.oruto.spi.controller.*;
import java.lang.foreign.MemorySegment;
import java.nio.*;
import java.util.Objects;
import org.junit.jupiter.api.*;
import static org.junit.jupiter.api.Assertions.*;

/// Portable packet decoding and optional native subscription.
@NotNullByDefault
class Win32ControllerTest {
    /// Checks all fourteen independent positions and signed endpoints.
    @Test void packet() {
        var b = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN);
        var data = MemorySegment.ofArray(b.array());
        int[] masks = {0x1000,0x2000,0x4000,0x8000,1,2,4,8,256,512,64,128,32,16};
        for (int i = 0; i < masks.length; i++) {
            b.putShort(4, (short) masks[i]);
            for (var key : GamepadButton.values()) assertEquals(i == key.ordinal(), Win32XInputParser.pressed(data, key));
        }
        b.put(6, (byte) 255).putShort(10, Short.MAX_VALUE).putShort(14, Short.MIN_VALUE);
        assertEquals(1, Win32XInputParser.axis(data, GamepadAxis.LEFT_TRIGGER));
        assertEquals(-1, Win32XInputParser.axis(data, GamepadAxis.LEFT_Y));
        assertEquals(1, Win32XInputParser.axis(data, GamepadAxis.RIGHT_Y));
        b.put(0, (byte) 2).put(1, (byte) 3);
        assertEquals(100, Win32XInputParser.battery(data).batteryPercent());
    }

    /// No connected hardware is required.
    @Test void live() {
        Assumptions.assumeTrue(System.getProperty("os.name").startsWith("Windows"));
        try (var host = new Win32PlatformHost()) {
            var driver = Objects.requireNonNull(host.queryCapability(ControllerCapability.class));
            driver.setListener(new ControllerListener() {});
            var loop = (org.glavo.oruto.platform.win32.internal.Win32EventLoop) host.eventLoop();
            assertTrue(loop.gamepadHidRegistered());
            assertFalse(driver.setRumble(99, 1, 1, 100));
            driver.setListener(null);
            assertFalse(loop.gamepadHidRegistered());
            assertTrue(driver.connectedControllers().isEmpty());
            driver.setListener(new ControllerListener() {});
        }
    }
}
