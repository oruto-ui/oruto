package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Origin of a platform pointer sample.
@SuppressWarnings("exports")
@NotNullByDefault
public enum HostPointerKind {
    /// Mouse or equivalent pointing device.
    MOUSE,
    /// Direct touch contact.
    TOUCH,
    /// Stylus contact or hover.
    PEN
}
