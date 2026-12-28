package org.glavo.oruto.scene;

import org.jetbrains.annotations.*;

/// Physical horizontal subpixel order. Unknown panels should use grayscale.
@NotNullByDefault
public enum SubpixelLayout {
    NONE, RGB_HORIZONTAL, BGR_HORIZONTAL;

    /// Filters unresolved LCD samples with the original triangular aperture.
    public static int filter(float[] samples, int center) {
        return Math.round(63.75f * (samples[center - 1] + 2 * samples[center] + samples[center + 1]));
    }

    /// Applies the same triangular filter to cached unsigned coverage bytes.
    public static int filter(byte[] samples, int center) {
        int sum = (samples[center - 1] & 255) + 2 * (samples[center] & 255) + (samples[center + 1] & 255);
        return (sum + 2) >>> 2;
    }
}
