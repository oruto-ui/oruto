package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Semantic placement role allowing desktop hosts to relocate standard commands into OS-native system menus.
@NotNullByDefault
public enum AppMenuRole {
    /// Keep the item in its declared menu.
    NONE,
    /// Relocate to the top of the macOS Application Menu (`About <App>`).
    ABOUT,
    /// Relocate to the macOS Application Menu (`Settings...` / `Preferences...`).
    PREFERENCES,
    /// Relocate to the bottom of the macOS Application Menu (`Quit <App>`).
    QUIT,
    /// Relocate into the custom application-specific section of the macOS Application Menu.
    APPLICATION_SPECIFIC
}
