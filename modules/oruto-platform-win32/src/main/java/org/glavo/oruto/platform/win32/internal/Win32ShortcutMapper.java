package org.glavo.oruto.platform.win32.internal;

import org.jetbrains.annotations.*;
import org.glavo.oruto.spi.shortcut.*;

/// Win32 MOD_* flags with auto-repeat suppressed.
@NotNullByDefault
public record Win32ShortcutMapper(int modifiers, int vk) {
    /// Converts portable event bits.
    public static Win32ShortcutMapper map(GlobalShortcut value) {
        int m = value.modifiersMask();
        return new Win32ShortcutMapper(0x4000 | (m&10) | (m&1)<<2 | (m&4)>>2, value.key().virtualKey());
    }
}
