package org.glavo.oruto.platform.macos.tests;

import org.jetbrains.annotations.*;
import org.glavo.oruto.platform.macos.internal.*;
import org.glavo.oruto.spi.shortcut.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/// Carbon key table and independent modifier bits.
@NotNullByDefault
class MacOSShortcutAndTrayTest {
    /// Print Screen is F13 on extended Apple keyboards; verify all Carbon-representable shortcut keys.
    @Test void mapping() {
        for (var key:ShortcutKey.values()) {
            int expected;
            try {
                expected = MacOSShortcutMapper.carbonKeyCode(key);
            } catch (IllegalArgumentException unsupported) {
                continue;
            }
            for (int m=0;m<16;m++) {
                var mapped=MacOSShortcutMapper.map(new GlobalShortcut("test","Test",m,key));
                assertEquals(expected, mapped.keyCode());
                assertEquals(((m&1)!=0?512:0)|((m&2)!=0?4096:0)|((m&4)!=0?2048:0)|((m&8)!=0?256:0),mapped.modifiers());
            }
        }
        assertEquals(105, MacOSShortcutMapper.carbonKeyCode(ShortcutKey.PRINT_SCREEN));
        assertEquals(105, MacOSShortcutMapper.carbonKeyCode(ShortcutKey.F13));
    }
}
