package org.glavo.oruto.scene;

import org.jetbrains.annotations.NotNullByDefault;

/// Working space for interpolation.
@SuppressWarnings("exports")
@NotNullByDefault
public enum GradientInterpolation {
    /// Encoded sRGB.
    SRGB,
    /// Linear light sRGB.
    LINEAR_SRGB,
    /// Perceptual OKLab.
    OKLAB
}
