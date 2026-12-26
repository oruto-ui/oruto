package org.glavo.oruto.scene;

import org.jetbrains.annotations.*;

/// Physical horizontal subpixel order. Unknown panels should use grayscale.
@NotNullByDefault
public enum SubpixelLayout {
    NONE, RGB_HORIZONTAL, BGR_HORIZONTAL;

    /// Filters three adjacent horizontal samples, quantized to the atlas precision.
    public static int filter(float[] samples, int center) {
        return Math.round(63.75f * (samples[center - 1] + 2 * samples[center] + samples[center + 1]));
    }
}
