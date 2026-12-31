package org.glavo.oruto.core.input;

import java.util.Locale;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Operating-system convention governing {@link StandardShortcut} mappings and shortcut formatting.
@NotNullByDefault
public enum ShortcutPlatform {
    /// Windows conventions (`Ctrl` primary, `Ctrl+Y` primary redo, `Alt+F4` quit).
    WINDOWS,
    /// macOS conventions (`Cmd` primary, symbol formatting `⌘K ⌘C`).
    MACOS,
    /// Linux/BSD desktop conventions (`Ctrl` primary, `Ctrl+Shift+Z` primary redo, `Ctrl+Q` quit).
    LINUX;

    /// Returns the process default derived from {@code os.name}.
    public static ShortcutPlatform current() {
        return fromName(System.getProperty("os.name", ""));
    }

    /// Maps an OS name or client platform hint onto a {@link ShortcutPlatform}.
    public static ShortcutPlatform fromName(@Nullable String name) {
        if (name == null || name.isBlank()) return LINUX;
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.contains("mac") || lower.contains("darwin") || lower.contains("ios")) return MACOS;
        if (lower.contains("win")) return WINDOWS;
        return LINUX;
    }

    /// Returns the primary modifier bitmask for this platform (`Meta` on macOS, `Ctrl` elsewhere).
    public int primaryModifierMask() {
        return this == MACOS ? KeyEvent.META : KeyEvent.CTRL;
    }

    /// Returns whether shortcut labels use compact macOS modifier glyphs (`⌃⌥⇧⌘`).
    public boolean usesMacSymbols() {
        return this == MACOS;
    }
}
