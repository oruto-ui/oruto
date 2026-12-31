package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Dialog and button-bar action ordering convention.
@NotNullByDefault
public enum DialogButtonLayout {
    /// Windows and KDE style: `[HELP] ... [PRIMARY/DESTRUCTIVE, SECONDARY, DEFAULT, CANCEL, APPLY]`.
    WINDOWS_CONFIRM_FIRST,
    /// macOS style: `[HELP, SECONDARY] ... [DEFAULT, APPLY, CANCEL, PRIMARY/DESTRUCTIVE]`.
    MACOS_CONFIRM_TRAILING,
    /// GNOME style: `[HELP, SECONDARY] ... [DEFAULT, APPLY, CANCEL, PRIMARY/DESTRUCTIVE]` with Ctrl shortcuts.
    GNOME_CONFIRM_TRAILING
}
