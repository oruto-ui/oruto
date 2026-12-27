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
class MacosKeymapAndCursorTest {
    /// AppKit uses the same mask for finger and momentum phases.
    @Test void scrollPhases() {
        assertEquals(HostScrollPhase.NONE, MacosKeymap.scrollPhase(0));
        assertEquals(HostScrollPhase.MAY_BEGIN, MacosKeymap.scrollPhase(32));
        assertEquals(HostScrollPhase.BEGAN, MacosKeymap.scrollPhase(1));
        assertEquals(HostScrollPhase.CHANGED, MacosKeymap.scrollPhase(2));
        assertEquals(HostScrollPhase.CHANGED, MacosKeymap.scrollPhase(4));
        assertEquals(HostScrollPhase.ENDED, MacosKeymap.scrollPhase(8));
        assertEquals(HostScrollPhase.CANCELLED, MacosKeymap.scrollPhase(16 | 4));
    }

    /// Native material constants and the older-system fallback.
    @Test void materials() {
        assertEquals(12, MacosBackdropMapper.material(WindowBackdrop.MICA));
        assertEquals(21, MacosBackdropMapper.material(WindowBackdrop.MICA_ALT));
        assertEquals(13, MacosBackdropMapper.material(WindowBackdrop.ACRYLIC));
        assertEquals(13, MacosBackdropMapper.material(WindowBackdrop.LIQUID_GLASS));
    }

    /// Checks every alphanumeric and function key.
    @Test void keys() {
        int[] letters={0,11,8,2,14,3,5,4,34,38,40,37,46,45,31,35,12,15,1,17,32,9,13,7,16,6};
        int[] digits={29,18,19,20,21,23,22,26,28,25};
        int[] functions={122,120,99,118,96,97,98,100,101,109,103,111};
        for (int i=0;i<26;i++) assertEquals(65+i,MacosKeymap.key(letters[i]));
        for (int i=0;i<10;i++) assertEquals(48+i,MacosKeymap.key(digits[i]));
        for (int i=0;i<12;i++) assertEquals(112+i,MacosKeymap.key(functions[i]));
        for (int i=0;i<16;i++) assertEquals(i,MacosKeymap.modifiers((long)i<<17));
        assertArrayEquals(new int[]{13,9,32,8,27,46,36,35,33,34,37,39,40,38,16,17,18,91},
                java.util.stream.IntStream.of(36,48,49,51,53,117,115,119,116,121,123,124,125,126,56,59,58,55)
                        .map(MacosKeymap::key).toArray());
    }
    /// Cursor selectors and combined appearance variants.
    @Test void appearance() {
        for (var shape : CursorShape.values()) assertFalse(MacosCursorMapper.selector(shape).isBlank());
        assertEquals("HIDE",MacosCursorMapper.selector(CursorShape.NONE));
        assertEquals("IBeamCursor",MacosCursorMapper.selector(CursorShape.TEXT));
        assertEquals(SystemAppearance.DEFAULT,MacosAppearanceParser.parse("NSAppearanceNameAqua",false,false));
        for (String name : List.of("VibrantDark","DarkAqua","AccessibilityHighContrastDarkAqua"))
            assertEquals(new SystemAppearance(ColorScheme.DARK,true,true),
                    MacosAppearanceParser.parse("NSAppearanceName"+name,!name.contains("Contrast"),true));
    }
}
