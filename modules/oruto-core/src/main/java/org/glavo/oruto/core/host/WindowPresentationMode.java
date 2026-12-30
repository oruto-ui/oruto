package org.glavo.oruto.core.host;

import org.jetbrains.annotations.NotNullByDefault;

/// High-level presentation state for a top-level {@link WindowHostSession}.
@NotNullByDefault
public enum WindowPresentationMode {
    /// Normal overlapped desktop window.
    OVERLAPPED,
    /// Compact always-on-top picture-in-picture overlay window.
    COMPACT_OVERLAY,
    /// Full-screen presentation mode.
    FULL_SCREEN
}
