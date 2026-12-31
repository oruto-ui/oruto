package org.glavo.oruto.core.control;

import org.glavo.oruto.core.environment.EnvironmentKey;
import org.glavo.oruto.spi.host.PlatformBehavior;
import org.jetbrains.annotations.NotNullByDefault;

/// Environment-selectable keyboard preset applied to {@link InputMap}-enabled controls.
@NotNullByDefault
public enum KeymapPreset {
    /// Standard Windows/Linux CUA navigation and editing bindings.
    STANDARD,
    /// macOS navigation and editing conventions (`Alt` word jump, `Cmd` line bounds, `Ctrl+A/E/K`).
    MACOS,
    /// Emacs-style text navigation and kill bindings (`Ctrl+A/E/B/F/P/N/K/D/H`).
    EMACS_TEXT;

    /// Environment key resolving the active keymap preset for a subtree.
    public static final EnvironmentKey<KeymapPreset> KEY = EnvironmentKey.of(KeymapPreset::current);

    /// Returns the default preset derived from {@link PlatformBehavior#current()}.
    public static KeymapPreset current() {
        return PlatformBehavior.current().macOSKeymap() ? MACOS : STANDARD;
    }
}
