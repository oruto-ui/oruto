package org.glavo.oruto.spi.surface;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Limits on the packed payload of one region. Zero axis limits allow the entire frame axis.
/// Full-width bands may split into columns if a tile row exceeds the budget or width limit.
/// Non-retaining surfaces require fresh pixels for the whole frame.
@SuppressWarnings("exports")
@NotNullByDefault
public record SoftwareRegionConstraints(int maxRegionBytes, int maxRegionWidth, int maxRegionHeight,
                                        SoftwarePixelLayout pixelLayout, boolean dither,
                                        boolean fullWidthBandsOnly, boolean retainsPixels) {
    /// Requires enough space for at least one 32 by 32 tile.
    public SoftwareRegionConstraints {
        Objects.requireNonNull(pixelLayout);
        if (maxRegionBytes < 32 * 32 * pixelLayout.bytesPerPixel()
                || maxRegionWidth != 0 && maxRegionWidth < 32
                || maxRegionHeight != 0 && maxRegionHeight < 32) {
            throw new IllegalArgumentException("Region must accommodate a 32 by 32 tile");
        }
    }

    /// Retained RGBA output with no additional axis limits.
    public static SoftwareRegionConstraints rgba8(int maxRegionBytes) {
        return new SoftwareRegionConstraints(maxRegionBytes, 0, 0, SoftwarePixelLayout.RGBA8_UNORM, false, false, true);
    }
}
