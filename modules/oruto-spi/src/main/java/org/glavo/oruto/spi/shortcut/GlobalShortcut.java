package org.glavo.oruto.spi.shortcut;

import org.jetbrains.annotations.*;
/// User-visible registration with portable modifier bits.
@NotNullByDefault
public record GlobalShortcut(String id, String description, int modifiersMask, ShortcutKey key) {
    /// Shift.
    public static final int SHIFT = 1;
    /// Control.
    public static final int CTRL = 2;
    /// Alt or Option.
    public static final int ALT = 4;
    /// System or Command.
    public static final int META = 8;

    /// Requires nonblank metadata and known modifier bits.
    public GlobalShortcut {
        if (id.isBlank() || description.isBlank() || (modifiersMask & ~15) != 0)
            throw new IllegalArgumentException("Invalid shortcut");
        java.util.Objects.requireNonNull(key);
    }
}
