package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Requested disposition of the dragged data.
@NotNullByDefault
public enum DropEffect {
    NONE,
    COPY,
    MOVE,
    LINK
}
