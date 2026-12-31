package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.host.*;
import org.glavo.oruto.spi.surface.*;
import org.glavo.oruto.platform.macos.internal.*;
import java.util.*;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Hardware codes and system preferences.
@NotNullByDefault
class MacOSKeymapAndCursorTest {
    /// AppKit uses the same mask for finger and momentum phases.
    @Test void scrollPhases() {
        assertEquals(HostScrollPhase.NONE, MacOSKeymap.scrollPhase(0));
        assertEquals(HostScrollPhase.MAY_BEGIN, MacOSKeymap.scrollPhase(32));
        assertEquals(HostScrollPhase.BEGAN, MacOSKeymap.scrollPhase(1));
        assertEquals(HostScrollPhase.CHANGED, MacOSKeymap.scrollPhase(2));
        assertEquals(HostScrollPhase.CHANGED, MacOSKeymap.scrollPhase(4));
        assertEquals(HostScrollPhase.ENDED, MacOSKeymap.scrollPhase(8));
        assertEquals(HostScrollPhase.CANCELLED, MacOSKeymap.scrollPhase(16 | 4));
    }

    /// Native material constants and the older-system fallback.
    @Test void materials() {
        assertEquals(12, MacOSBackdropMapper.material(WindowBackdrop.MICA));
        assertEquals(21, MacOSBackdropMapper.material(WindowBackdrop.MICA_ALT));
        assertEquals(13, MacOSBackdropMapper.material(WindowBackdrop.ACRYLIC));
        assertEquals(13, MacOSBackdropMapper.material(WindowBackdrop.LIQUID_GLASS));
    }

    /// Checks every alphanumeric and function key.
    @Test void keys() {
        int[] letters={0,11,8,2,14,3,5,4,34,38,40,37,46,45,31,35,12,15,1,17,32,9,13,7,16,6};
        int[] digits={29,18,19,20,21,23,22,26,28,25};
        int[] functions={122,120,99,118,96,97,98,100,101,109,103,111};
        for (int i=0;i<26;i++) assertEquals(65+i,MacOSKeymap.key(letters[i]));
        for (int i=0;i<10;i++) assertEquals(48+i,MacOSKeymap.key(digits[i]));
        for (int i=0;i<12;i++) assertEquals(112+i,MacOSKeymap.key(functions[i]));
        for (int i=0;i<16;i++) assertEquals(i,MacOSKeymap.modifiers((long)i<<17));
        assertArrayEquals(new int[]{13,9,32,8,27,46,36,35,33,34,37,39,40,38,16,17,18,91},
                java.util.stream.IntStream.of(36,48,49,51,53,117,115,119,116,121,123,124,125,126,56,59,58,55)
                        .map(MacOSKeymap::key).toArray());
        assertEquals(0xE1, MacOSKeymap.hidUsage(56));
        assertEquals(0xE5, MacOSKeymap.hidUsage(60));
        assertEquals(0xE0, MacOSKeymap.hidUsage(59));
        assertEquals(0xE4, MacOSKeymap.hidUsage(62));
        assertEquals(0xE2, MacOSKeymap.hidUsage(58));
        assertEquals(0xE6, MacOSKeymap.hidUsage(61));
        assertEquals(0xE3, MacOSKeymap.hidUsage(55));
        assertEquals(0xE7, MacOSKeymap.hidUsage(54));
        assertEquals(0x68, MacOSKeymap.hidUsage(105)); // F13
        assertEquals(0x6F, MacOSKeymap.hidUsage(90));  // F20
    }
    /// Cursor selectors and combined appearance variants.
    @Test void appearance() {
        for (var shape : CursorShape.values()) assertFalse(MacOSCursorMapper.selector(shape).isBlank());
        assertEquals("HIDE",MacOSCursorMapper.selector(CursorShape.NONE));
        assertEquals("IBeamCursor",MacOSCursorMapper.selector(CursorShape.TEXT));
        assertEquals(SystemAppearance.DEFAULT,MacOSAppearanceParser.parse("NSAppearanceNameAqua",false,false));
        for (String name : List.of("VibrantDark","DarkAqua","AccessibilityHighContrastDarkAqua"))
            assertEquals(new SystemAppearance(ColorScheme.DARK, true, true, null, 1.0f, true, false),
                    MacOSAppearanceParser.parse("NSAppearanceName"+name,!name.contains("Contrast"),true));
    }
}
