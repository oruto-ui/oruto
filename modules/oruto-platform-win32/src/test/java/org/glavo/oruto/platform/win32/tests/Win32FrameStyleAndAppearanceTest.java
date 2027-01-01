package org.glavo.oruto.platform.win32.tests;

import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.platform.win32.internal.Win32Appearance;
import org.glavo.oruto.platform.win32.internal.WindowFrame;
import org.glavo.oruto.spi.surface.WindowCornerPreference;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/// Unit tests for Windows 11 DWM border/corner helpers and registry flag parsing.
@NotNullByDefault
final class Win32FrameStyleAndAppearanceTest {
    /// Verifies DWM COLORREF encoding for default, transparent, and opaque RGB colors.
    @Test void dwmColorRefEncoding() {
        assertEquals(0xFFFFFFFF, WindowFrame.toDWMColorRef(null));
        assertEquals(0xFFFFFFFE, WindowFrame.toDWMColorRef(Color.TRANSPARENT));
        // RGB(0x12, 0x34, 0x56) -> BGR 0x00563412.
        assertEquals(0x00563412, WindowFrame.toDWMColorRef(Color.srgb8(0x12, 0x34, 0x56, 255)));
    }

    /// Verifies corner preference constants match Windows DWM documentation.
    @Test void cornerPreferenceValues() {
        assertEquals(0, WindowFrame.dwmCornerValue(WindowCornerPreference.DEFAULT));
        assertEquals(1, WindowFrame.dwmCornerValue(WindowCornerPreference.SQUARE));
        assertEquals(2, WindowFrame.dwmCornerValue(WindowCornerPreference.ROUND));
        assertEquals(3, WindowFrame.dwmCornerValue(WindowCornerPreference.ROUND_SMALL));
    }

    /// Verifies DWORD registry flag interpretation.
    @Test void registryFlagParsing() {
        assertFalse(Win32Appearance.parseRegistryFlag(0));
        assertTrue(Win32Appearance.parseRegistryFlag(1));
        assertTrue(Win32Appearance.parseRegistryFlag(2));
    }
}
