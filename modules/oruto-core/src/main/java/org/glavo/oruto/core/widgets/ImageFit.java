package org.glavo.oruto.core.widgets;

import org.jetbrains.annotations.NotNullByDefault;

/// How a centered image uses the space allocated by its parent.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ImageFit {
    /// Preserve aspect ratio and show the whole image.
    CONTAIN,
    /// Preserve aspect ratio and crop to fill the bounds.
    COVER,
    /// Stretch independently along both axes.
    FILL,
    /// Draw at intrinsic size, cropping any overflow.
    NONE
}
