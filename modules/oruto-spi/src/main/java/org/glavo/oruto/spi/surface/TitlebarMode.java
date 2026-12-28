package org.glavo.oruto.spi.surface;

import org.jetbrains.annotations.NotNullByDefault;

/// Window caption ownership.
@NotNullByDefault
public enum TitlebarMode {
    /// Uses native non-client caption layout.
    SYSTEM,
    /// Extends application content into the caption.
    MERGED
}
