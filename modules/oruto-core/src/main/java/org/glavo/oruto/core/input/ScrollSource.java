package org.glavo.oruto.core.input;

import org.jetbrains.annotations.NotNullByDefault;

/// Origin of a scroll sample as reported by the input backend.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ScrollSource {
    /// Source unavailable.
    UNKNOWN,
    /// Discrete wheel or detent.
    WHEEL,
    /// Precision touch surface.
    TRACKPAD,
    /// Other continuous scrolling device.
    CONTINUOUS
}
