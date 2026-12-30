package org.glavo.oruto.scene;

import java.util.List;
import org.glavo.oruto.base.color.Color;
import org.glavo.oruto.base.color.ColorSpace;
import org.jetbrains.annotations.NotNullByDefault;

/// Zero-allocation bitmask helpers identifying wide-gamut and HDR content inside scenes and display lists.
@NotNullByDefault
public final class SceneColorFlags {
    /// Standard SDR sRGB content only.
    public static final int NONE = 0;
    /// Content uses primaries wider than sRGB or out-of-gamut extended channels.
    public static final int WIDE_GAMUT = 1;
    /// Content uses an HDR color space or extended-linear luminance above diffuse SDR white (`1.0`).
    public static final int HDR = 2;

    /// Utility class.
    private SceneColorFlags() {}

    /// Classifies a color space alone without inspecting channel magnitudes.
    public static int flagsOf(ColorSpace space) {
        int flags = NONE;
        if (space.isWideGamut()) flags |= WIDE_GAMUT;
        if (space.isHDR()) flags |= HDR;
        return flags;
    }

    /// Classifies a color with a fast no-op check for ordinary unit sRGB values.
    public static int flagsOf(Color color) {
        ColorSpace space = color.space();
        float c0 = color.c0(), c1 = color.c1(), c2 = color.c2();
        if (space == ColorSpace.SRGB) {
            if (c0 >= 0f && c0 <= 1f && c1 >= 0f && c1 <= 1f && c2 >= 0f && c2 <= 1f) {
                return NONE;
            }
            return (c0 > 1f || c1 > 1f || c2 > 1f) ? (WIDE_GAMUT | HDR) : WIDE_GAMUT;
        }
        int flags = flagsOf(space);
        if (c0 < 0f || c1 < 0f || c2 < 0f) flags |= WIDE_GAMUT;
        if (c0 > 1f || c1 > 1f || c2 > 1f) flags |= HDR;
        return flags;
    }

    /// Classifies a brush without allocating.
    public static int flagsOf(Brush brush) {
        return switch (brush) {
            case SolidBrush solid -> flagsOf(solid.color());
            case LinearGradient linear -> flagsOfStops(linear.stops());
            case RadialGradient radial -> flagsOfStops(radial.stops());
        };
    }

    /// Aggregates flags across gradient stops by index.
    private static int flagsOfStops(List<ColorStop> stops) {
        int flags = NONE;
        for (int i = 0; i < stops.size(); i++) {
            flags |= flagsOf(stops.get(i).color());
            if (flags == (WIDE_GAMUT | HDR)) break;
        }
        return flags;
    }

    /// Returns a conservative linear peak-luminance estimate relative to diffuse white (`>= 1.0`).
    public static float peakLuminanceOf(Color color) {
        ColorSpace space = color.space();
        if (space == ColorSpace.SRGB) {
            float max = Math.max(color.c0(), Math.max(color.c1(), color.c2()));
            return max > 1f ? Color.srgbToLinear(max) : 1.0f;
        }
        if (space == ColorSpace.LINEAR_SRGB || space == ColorSpace.EXTENDED_LINEAR_SRGB) {
            float max = Math.max(color.c0(), Math.max(color.c1(), color.c2()));
            return Math.max(1.0f, max);
        }
        if (space == ColorSpace.REC2100_PQ) {
            float max = Math.max(color.c0(), Math.max(color.c1(), color.c2()));
            return Math.max(1.0f, Color.pqToNits(max) / Color.REFERENCE_SDR_WHITE_NITS);
        }
        if (space == ColorSpace.REC2100_HLG) {
            float max = Math.max(color.c0(), Math.max(color.c1(), color.c2()));
            float lin = Color.hlgToLinear(max);
            float nits = lin > 0f ? (float) (1000.0 * Math.pow(lin, 1.2)) : 0f;
            return Math.max(1.0f, nits / Color.REFERENCE_SDR_WHITE_NITS);
        }
        return 1.0f;
    }

    /// Returns the maximum conservative peak luminance across a brush.
    public static float peakLuminanceOf(Brush brush) {
        return switch (brush) {
            case SolidBrush solid -> peakLuminanceOf(solid.color());
            case LinearGradient linear -> peakLuminanceOfStops(linear.stops());
            case RadialGradient radial -> peakLuminanceOfStops(radial.stops());
        };
    }

    /// Aggregates conservative peak luminance across gradient stops.
    private static float peakLuminanceOfStops(List<ColorStop> stops) {
        float peak = 1.0f;
        for (int i = 0; i < stops.size(); i++) {
            float stopPeak = peakLuminanceOf(stops.get(i).color());
            if (stopPeak > peak) peak = stopPeak;
        }
        return peak;
    }
}
