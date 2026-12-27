package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.NotNullByDefault;

/// Content hosted by a native child slot.
@NotNullByDefault
@SuppressWarnings("exports")
public enum NativeViewSlotKind {
    /// Embedded web document.
    IFRAME,
    /// Browser-managed video presentation.
    VIDEO
}
