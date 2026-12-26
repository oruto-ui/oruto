package org.glavo.oruto.core.layout;

import org.jetbrains.annotations.NotNullByDefault;

/// A nonnegative line width in logical units or physical pixels.
@SuppressWarnings("exports")
@NotNullByDefault
public record BorderWidth(float value, boolean physicalPixels) {
    /// Rejects invalid widths.
    public BorderWidth {
        if (!(value >= 0) || !Float.isFinite(value)) throw new IllegalArgumentException("Invalid border width");
    }

    /// Scales with the surface.
    public static BorderWidth dp(float dp) {
        return new BorderWidth(dp, false);
    }

    /// Preserves a device-pixel hairline at any scale.
    public static BorderWidth physicalPixels(float px) {
        return new BorderWidth(px, true);
    }

    /// Returns the logical stroke width.
    public float toLogical(float scaleFactor) {
        PixelSnapper.checkScale(scaleFactor);
        return physicalPixels ? value / scaleFactor : value;
    }

    /// Returns the device stroke width.
    public float toDevicePixels(float scaleFactor) {
        PixelSnapper.checkScale(scaleFactor);
        return physicalPixels ? value : value * scaleFactor;
    }
}
