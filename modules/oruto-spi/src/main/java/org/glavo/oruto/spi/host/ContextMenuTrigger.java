package org.glavo.oruto.spi.host;

import org.jetbrains.annotations.NotNullByDefault;

/// Pointer gesture timing that opens a contextual menu.
@NotNullByDefault
public enum ContextMenuTrigger {
    /// Opens on secondary button release within drag slop (Windows).
    ON_RELEASE,
    /// Opens immediately on secondary button press (Linux/Android).
    ON_PRESS,
    /// Opens immediately on secondary press or `Ctrl+Primary` press (macOS).
    ON_PRESS_WITH_CTRL_CLICK
}
