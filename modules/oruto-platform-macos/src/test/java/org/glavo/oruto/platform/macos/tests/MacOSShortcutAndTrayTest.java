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
            boolean hasCarbon = false;
            int targetVk = key==ShortcutKey.PRINT_SCREEN ? 124 : key.virtualKey();
            for (int i=0;i<128;i++) if (MacOSKeymap.key(i)==targetVk) { hasCarbon = true; break; }
            if (!hasCarbon) continue;
            for (int m=0;m<16;m++) {
                var mapped=MacOSShortcutMapper.map(new GlobalShortcut("test","Test",m,key));
                assertEquals(targetVk,MacOSKeymap.key(mapped.keyCode()));
                assertEquals(((m&1)!=0?512:0)|((m&2)!=0?4096:0)|((m&4)!=0?2048:0)|((m&8)!=0?256:0),mapped.modifiers());
            }
        }
    }
}
