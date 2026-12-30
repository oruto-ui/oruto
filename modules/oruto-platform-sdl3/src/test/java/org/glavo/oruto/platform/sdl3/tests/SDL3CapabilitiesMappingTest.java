package org.glavo.oruto.platform.sdl3.tests;

import org.glavo.oruto.spi.controller.GamepadButton;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.NonClientHitRegion;
import org.glavo.oruto.platform.sdl3.internal.*;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static org.glavo.oruto.platform.sdl3.internal.SDL3Constants.*;

/// Verifies SDL enum and numeric conversions without hardware.
@NotNullByDefault
class SDL3CapabilitiesMappingTest {
    /// Caption buttons stay in client space.
    @Test void hitTesting() {
        assertEquals(1, SDL3Titlebar.result(NonClientHitRegion.DRAG_AREA));
        assertEquals(0, SDL3Titlebar.result(NonClientHitRegion.CLOSE_BUTTON));
        var edges = NonClientHitRegion.values();
        for (int i = 0; i < 8; i++) assertEquals(i + 2, SDL3Titlebar.result(edges[i + 5]));
    }

    /// Unknown and invalid measurements retain conservative defaults.
    @Test void desktop() {
        assertEquals(ColorScheme.DARK, SDL3Appearance.appearance(2).colorScheme());
        assertEquals(ColorScheme.LIGHT, SDL3Appearance.appearance(1).colorScheme());
        assertEquals(SystemPowerState.UNKNOWN, SDL3Power.power(-1, 0));
        assertEquals(PowerSource.BATTERY, SDL3Power.power(1, 41).powerSource());
        assertTrue(SDL3Power.power(3, 41).charging());
        assertEquals(PowerSource.NO_BATTERY, SDL3Power.power(2, 90).powerSource());
        var hdr = SDL3Displays.capabilities(144, true, 3.5f, 160);
        assertEquals(144, hdr.refreshRateHz());
        assertEquals(3.5f, hdr.hdrHeadroom());
        assertEquals(160, hdr.sdrWhiteNits());
        assertEquals(DisplayCapabilities.DEFAULT, SDL3Displays.capabilities(Float.NaN, true, Float.NaN, 0));
        assertEquals(1, SDL3Displays.capabilities(120, false, 2, 160).hdrHeadroom());
    }

    /// Preserves signed endpoints and clamps triggers and motors.
    @Test void gamepad() {
        assertEquals(GamepadButton.SOUTH, SDL3Controllers.button(0));
        assertEquals(GamepadButton.DPAD_LEFT, SDL3Controllers.button(13));
        assertEquals(GamepadButton.PADDLE3, SDL3Controllers.button(17));
        assertNull(SDL3Controllers.button(20));
        assertEquals(-1, SDL3Controllers.axis(0, Short.MIN_VALUE));
        assertEquals(1, SDL3Controllers.axis(1, Short.MAX_VALUE));
        assertEquals(0, SDL3Controllers.axis(4, Short.MIN_VALUE));
        assertEquals(65535, SDL3Controllers.strength(2, 100));
        assertEquals(32768, SDL3Controllers.strength(0.5f, 100));
        assertEquals(0, SDL3Controllers.strength(1, 0));
        assertEquals(0, SDL3Controllers.strength(Float.NaN, 100));
        assertThrows(IllegalArgumentException.class, () -> SDL3Controllers.strength(0, -1));
    }
}
