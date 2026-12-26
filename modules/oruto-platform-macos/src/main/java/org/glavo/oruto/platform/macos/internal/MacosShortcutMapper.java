package org.glavo.oruto.platform.macos.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.shortcut.*;

/// Carbon virtual key and EventModifiers. Print Screen uses the extended keyboard F13 key.
@NotNullByDefault
public record MacosShortcutMapper(int keyCode, int modifiers) {
    /// Inverts the host key table, preferring the main keyboard.
    public static MacosShortcutMapper map(GlobalShortcut s) {
        int m = s.modifiersMask();
        int flags = ((m&1)<<9) | ((m&2)<<11) | ((m&4)<<9) | ((m&8)<<5);
        int vk = s.key()==ShortcutKey.PRINT_SCREEN ? 124 : s.key().virtualKey();
        for (int i=0;i<128;i++) if (MacosKeymap.key(i)==vk) return new MacosShortcutMapper(i,flags);
        throw new IllegalArgumentException(s.key().name());
    }
}
