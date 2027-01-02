package org.glavo.oruto.spi.surface;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Limits on the packed payload of one region. Zero axis limits allow the entire frame axis.
/// Zero merge limits disable optional transfer-oriented coalescing.
/// Alignment values snap dirty rectangles outward before splitting; {@code alignX} must be a
/// multiple of {@link SoftwarePixelLayout#requiredXAlignment()} for sub-byte packed formats.
/// Full-width bands may split into columns if a tile row exceeds the budget or width limit.
/// Non-retaining surfaces require fresh pixels for the whole frame.
@NotNullByDefault
public record SoftwareRegionConstraints(int maxRegionBytes, int maxRegionWidth, int maxRegionHeight,
                                        SoftwarePixelLayout pixelLayout, boolean dither,
                                        boolean fullWidthBandsOnly, boolean retainsPixels,
                                        long mergeOverheadPixels, int maxRegions,
                                        int alignX, int alignY,
                                        int minRegionWidth, int minRegionHeight,
                                        int maxInFlightRegions) {
    /// Requires enough space for at least one 32 by 32 tile, valid alignment, and positive slot count.
    public SoftwareRegionConstraints {
        Objects.requireNonNull(pixelLayout);
        int minTileBytes = pixelLayout.packedRowBytes(32) * 32;
        if (maxRegionBytes < minTileBytes
                || maxRegionWidth != 0 && maxRegionWidth < 32
                || maxRegionHeight != 0 && maxRegionHeight < 32) {
            throw new IllegalArgumentException("Region must accommodate a 32 by 32 tile");
        }
        if (mergeOverheadPixels < 0 || maxRegions < 0) {
            throw new IllegalArgumentException("Region merge limits must be non-negative");
        }
        if (alignX < 1 || alignY < 1) {
            throw new IllegalArgumentException("Region alignment must be positive");
        }
        int requiredAlignX = pixelLayout.requiredXAlignment();
        if (alignX % requiredAlignX != 0) {
            throw new IllegalArgumentException(
                    "alignX (" + alignX + ") must be a multiple of " + requiredAlignX
                            + " for pixel layout " + pixelLayout);
        }
        if (minRegionWidth < 0 || minRegionHeight < 0) {
            throw new IllegalArgumentException("Minimum region size must be non-negative");
        }
        if (minRegionWidth > 0 && maxRegionWidth != 0 && minRegionWidth > maxRegionWidth) {
            throw new IllegalArgumentException("minRegionWidth exceeds maxRegionWidth");
        }
        if (minRegionHeight > 0 && maxRegionHeight != 0 && minRegionHeight > maxRegionHeight) {
            throw new IllegalArgumentException("minRegionHeight exceeds maxRegionHeight");
        }
        if (maxInFlightRegions < 1) {
            throw new IllegalArgumentException("maxInFlightRegions must be >= 1");
        }
    }

    /// Creates constraints without transfer-oriented region coalescing or extra alignment beyond format requirements.
    public SoftwareRegionConstraints(int maxRegionBytes, int maxRegionWidth, int maxRegionHeight,
                                     SoftwarePixelLayout pixelLayout, boolean dither,
                                     boolean fullWidthBandsOnly, boolean retainsPixels) {
        this(maxRegionBytes, maxRegionWidth, maxRegionHeight, pixelLayout, dither,
                fullWidthBandsOnly, retainsPixels, 0L, 0,
                pixelLayout.requiredXAlignment(), 1, 0, 0, 1);
    }

    /// Creates constraints with explicit transfer-oriented merge limits and default alignment/concurrency.
    public SoftwareRegionConstraints(int maxRegionBytes, int maxRegionWidth, int maxRegionHeight,
                                     SoftwarePixelLayout pixelLayout, boolean dither,
                                     boolean fullWidthBandsOnly, boolean retainsPixels,
                                     long mergeOverheadPixels, int maxRegions) {
        this(maxRegionBytes, maxRegionWidth, maxRegionHeight, pixelLayout, dither,
                fullWidthBandsOnly, retainsPixels, mergeOverheadPixels, maxRegions,
                pixelLayout.requiredXAlignment(), 1, 0, 0, 1);
    }

    /// Returns a copy with updated transfer-oriented merge limits. Zero disables each limit.
    public SoftwareRegionConstraints withMergePolicy(long mergeOverheadPixels, int maxRegions) {
        return new SoftwareRegionConstraints(maxRegionBytes, maxRegionWidth, maxRegionHeight, pixelLayout,
                dither, fullWidthBandsOnly, retainsPixels, mergeOverheadPixels, maxRegions,
                alignX, alignY, minRegionWidth, minRegionHeight, maxInFlightRegions);
    }

    /// Returns a copy with updated horizontal and vertical region origin/extent alignment.
    public SoftwareRegionConstraints withAlignment(int alignX, int alignY) {
        return new SoftwareRegionConstraints(maxRegionBytes, maxRegionWidth, maxRegionHeight, pixelLayout,
                dither, fullWidthBandsOnly, retainsPixels, mergeOverheadPixels, maxRegions,
                alignX, alignY, minRegionWidth, minRegionHeight, maxInFlightRegions);
    }

    /// Returns a copy with updated minimum region dimensions before frame-edge clamping.
    public SoftwareRegionConstraints withMinRegionSize(int minWidth, int minHeight) {
        return new SoftwareRegionConstraints(maxRegionBytes, maxRegionWidth, maxRegionHeight, pixelLayout,
                dither, fullWidthBandsOnly, retainsPixels, mergeOverheadPixels, maxRegions,
                alignX, alignY, minWidth, minHeight, maxInFlightRegions);
    }

    /// Returns a copy declaring how many presented regions may remain in flight simultaneously.
    public SoftwareRegionConstraints withMaxInFlightRegions(int maxInFlightRegions) {
        return new SoftwareRegionConstraints(maxRegionBytes, maxRegionWidth, maxRegionHeight, pixelLayout,
                dither, fullWidthBandsOnly, retainsPixels, mergeOverheadPixels, maxRegions,
                alignX, alignY, minRegionWidth, minRegionHeight, maxInFlightRegions);
    }

    /// Retained RGBA output with no additional axis limits.
    public static SoftwareRegionConstraints rgba8(int maxRegionBytes) {
        return new SoftwareRegionConstraints(maxRegionBytes, 0, 0, SoftwarePixelLayout.RGBA8_UNORM, false, false, true);
    }
}
