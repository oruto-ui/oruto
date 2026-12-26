package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Phase of a drag over a surface.
@NotNullByDefault
public enum DropAction {
    ENTER,
    OVER,
    LEAVE,
    DROP
}
