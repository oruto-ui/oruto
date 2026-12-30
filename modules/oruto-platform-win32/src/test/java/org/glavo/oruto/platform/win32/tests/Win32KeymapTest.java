package org.glavo.oruto.platform.win32.tests;

import static org.junit.jupiter.api.Assertions.*;

import org.glavo.oruto.platform.win32.internal.Win32Keymap;
import org.jetbrains.annotations.NotNullByDefault;
import org.junit.jupiter.api.Test;

/// Verifies pure-Java Win32 Set-1 scancode to USB HID usage code normalization.
@NotNullByDefault
final class Win32KeymapTest {
    @Test
    void mapsExtendedModifiersNumpadFunctionKeysAndMedia() {
        assertEquals(0xE1, Win32Keymap.hidUsageFromSet1(0x2A)); // Shift Left
        assertEquals(0xE5, Win32Keymap.hidUsageFromSet1(0x36)); // Shift Right
        assertEquals(0xE0, Win32Keymap.hidUsageFromSet1(0x1D)); // Control Left
        assertEquals(0xE4, Win32Keymap.hidUsageFromSet1(0x11D)); // Control Right (E0)
        assertEquals(0xE2, Win32Keymap.hidUsageFromSet1(0x38)); // Alt Left
        assertEquals(0xE6, Win32Keymap.hidUsageFromSet1(0x138)); // Alt Right / AltGr (E0)
        assertEquals(0x28, Win32Keymap.hidUsageFromSet1(0x1C)); // Enter
        assertEquals(0x58, Win32Keymap.hidUsageFromSet1(0x11C)); // Numpad Enter (E0)
        assertEquals(0x68, Win32Keymap.hidUsageFromSet1(0x64)); // F13
        assertEquals(0x73, Win32Keymap.hidUsageFromSet1(0x76)); // F24
        assertEquals(0x65, Win32Keymap.hidUsageFromSet1(0x15D)); // Context Menu
        assertEquals(0x0C00CD, Win32Keymap.hidUsageFromSet1(0x122)); // Media Play/Pause
        assertEquals(0x0C0224, Win32Keymap.hidUsageFromSet1(0x16A)); // Browser Back
    }
}
