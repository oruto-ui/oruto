package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Broad operating-system or desktop-environment interaction family.
@NotNullByDefault
public enum PlatformFamily {
    /// Microsoft Windows conventions.
    WINDOWS,
    /// Apple macOS conventions.
    MACOS,
    /// Linux/BSD desktop following GNOME/freedesktop conventions.
    LINUX_GNOME,
    /// Linux/BSD desktop following KDE Plasma conventions.
    LINUX_KDE,
    /// Android mobile/tablet conventions.
    ANDROID,
    /// Browser host without a more specific detected OS.
    WEB,
    /// Unspecified fallback host family.
    GENERIC
}
