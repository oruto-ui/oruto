package org.glavo.oruto.platform.xdg;

import org.jetbrains.annotations.NotNullByDefault;

/// AUTO prefers an advertised Wayland session over X11.
@SuppressWarnings("exports")
@NotNullByDefault
public enum XdgDisplayBackend {
    AUTO, WAYLAND, X11
}
