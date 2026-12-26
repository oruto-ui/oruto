package org.glavo.oruto.scene;

import org.jetbrains.annotations.NotNullByDefault;

/// Image reconstruction filter.
@SuppressWarnings("exports")
@NotNullByDefault
public enum ImageSampling {
    /// Nearest sample.
    NEAREST,
    /// Bilinear interpolation.
    LINEAR,
    /// Cubic interpolation along each axis.
    BICUBIC
}
