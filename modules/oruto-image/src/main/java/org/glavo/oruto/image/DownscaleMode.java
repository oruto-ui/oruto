package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Policy for target size hints.
@SuppressWarnings("exports")
@NotNullByDefault
public enum DownscaleMode {
    /// Keep the original resolution.
    NONE,
    /// Fit both dimensions within the target while preserving aspect ratio.
    FIT_INSIDE,
    /// Cover the target while preserving aspect ratio.
    FILL_COVER
}
