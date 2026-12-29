package org.glavo.oruto.platform.sdl3.tests;

import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.NonClientHitRegion;
import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.Sdl3Constants.*;

/// Verifies SDL enum and numeric conversions without hardware.
@NotNullByDefault
class Sdl3CapabilitiesMappingTest {
    /// Caption buttons stay in client space.
    @Test void hitTesting() {
        assertEquals(1, Sdl3Titlebar.result(NonClientHitRegion.DRAG_AREA));
        assertEquals(0, Sdl3Titlebar.result(NonClientHitRegion.CLOSE_BUTTON));
        var edges = NonClientHitRegion.values();
        for (int i = 0; i < 8; i++) assertEquals(i + 2, Sdl3Titlebar.result(edges[i + 5]));
    }

    /// Unknown and invalid measurements retain conservative defaults.
    @Test void desktop() {
        assertEquals(ColorScheme.DARK, Sdl3Appearance.appearance(2).colorScheme());
        assertEquals(ColorScheme.LIGHT, Sdl3Appearance.appearance(1).colorScheme());
        assertEquals(SystemPowerState.UNKNOWN, Sdl3Power.power(-1, 0));
        assertEquals(PowerSource.BATTERY, Sdl3Power.power(1, 41).powerSource());
        assertTrue(Sdl3Power.power(3, 41).charging());
        assertEquals(PowerSource.NO_BATTERY, Sdl3Power.power(2, 90).powerSource());
        var hdr = Sdl3Displays.capabilities(144, true, 3.5f, 160);
        assertEquals(144, hdr.refreshRateHz());
        assertEquals(3.5f, hdr.hdrHeadroom());
        assertEquals(160, hdr.sdrWhiteNits());
        assertEquals(DisplayCapabilities.DEFAULT, Sdl3Displays.capabilities(Float.NaN, true, Float.NaN, 0));
        assertEquals(1, Sdl3Displays.capabilities(120, false, 2, 160).hdrHeadroom());
    }

    /// Preserves signed endpoints and clamps triggers and motors.
    @Test void gamepad() {
        assertEquals(GamepadButton.SOUTH, Sdl3Controllers.button(0));
        assertEquals(GamepadButton.DPAD_LEFT, Sdl3Controllers.button(13));
        assertEquals(GamepadButton.PADDLE3, Sdl3Controllers.button(17));
        assertNull(Sdl3Controllers.button(20));
        assertEquals(-1, Sdl3Controllers.axis(0, Short.MIN_VALUE));
        assertEquals(1, Sdl3Controllers.axis(1, Short.MAX_VALUE));
        assertEquals(0, Sdl3Controllers.axis(4, Short.MIN_VALUE));
        assertEquals(65535, Sdl3Controllers.strength(2, 100));
        assertEquals(32768, Sdl3Controllers.strength(0.5f, 100));
        assertEquals(0, Sdl3Controllers.strength(1, 0));
        assertEquals(0, Sdl3Controllers.strength(Float.NaN, 100));
        assertThrows(IllegalArgumentException.class, () -> Sdl3Controllers.strength(0, -1));
    }
}
