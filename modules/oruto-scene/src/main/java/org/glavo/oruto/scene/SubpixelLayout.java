package org.glavo.oruto.scene;

import org.jetbrains.annotations.*;

/// Physical horizontal subpixel order. Unknown panels should use grayscale.
@NotNullByDefault
public enum SubpixelLayout {
    NONE, RGB_HORIZONTAL, BGR_HORIZONTAL;

    /// Averages one pixel of horizontal coverage centered on the requested subpixel.
    public static int filter(float[] samples, int center) {
        return Math.round(85f * (samples[center - 1] + samples[center] + samples[center + 1]));
    }

    /// Applies the same one-pixel filter to cached unsigned coverage bytes.
    public static int filter(byte[] samples, int center) {
        int sum = (samples[center - 1] & 255) + (samples[center] & 255) + (samples[center + 1] & 255);
        return (sum + 1) / 3;
    }
}
