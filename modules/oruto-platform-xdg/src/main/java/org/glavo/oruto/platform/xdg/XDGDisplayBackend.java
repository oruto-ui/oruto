package org.glavo.oruto.platform.xdg;

import org.jetbrains.annotations.NotNullByDefault;

/// AUTO prefers an advertised Wayland session over X11.
@NotNullByDefault
public enum XDGDisplayBackend {
    AUTO, WAYLAND, X11
}
