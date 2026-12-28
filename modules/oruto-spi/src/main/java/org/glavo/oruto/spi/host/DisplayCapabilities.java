package org.glavo.oruto.spi.host;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable physical capabilities reported for a single display output.
@SuppressWarnings("exports")
@NotNullByDefault
public record DisplayCapabilities(
        /// Exact refresh rate in Hz, or `0f` when unknown.
        float refreshRateHz,
        /// Physical subpixel layout reported by the OS or compositor.
        DisplaySubpixelOrder subpixelOrder,
        /// Primary color gamut advertised by the panel.
        DisplayColorSpace colorSpace,
        /// Peak HDR headroom multiplier (`>= 1.0f`; `1.0f` for SDR).
        float hdrHeadroom,
        /// Physical display medium guiding theme and rendering adaptations.
        DisplayMedium medium) {
    /// Conservative SDR 60 Hz standard display baseline.
    public static final DisplayCapabilities DEFAULT = new DisplayCapabilities(
            60f, DisplaySubpixelOrder.UNKNOWN, DisplayColorSpace.SRGB, 1f, DisplayMedium.STANDARD);

    /// Validates finite nonnegative refresh rate, HDR headroom `>= 1`, and non-null enums.
    public DisplayCapabilities {
        Objects.requireNonNull(subpixelOrder, "subpixelOrder");
        Objects.requireNonNull(colorSpace, "colorSpace");
        Objects.requireNonNull(medium, "medium");
        if (!Float.isFinite(refreshRateHz) || refreshRateHz < 0f) {
            throw new IllegalArgumentException("Invalid refresh rate: " + refreshRateHz);
        }
        if (!Float.isFinite(hdrHeadroom) || hdrHeadroom < 1f) {
            throw new IllegalArgumentException("Invalid HDR headroom: " + hdrHeadroom);
        }
    }

    /// Returns the ideal frame period in nanoseconds, falling back to 60 Hz when unknown.
    public long frameIntervalNanos() {
        return refreshRateHz > 0f
                ? Math.max(1_000_000L, Math.round(1_000_000_000.0 / refreshRateHz))
                : 16_666_667L;
    }

    /// Returns a copy with an overridden display medium.
    public DisplayCapabilities withMedium(DisplayMedium nextMedium) {
        return nextMedium == medium ? this
                : new DisplayCapabilities(refreshRateHz, subpixelOrder, colorSpace, hdrHeadroom, nextMedium);
    }

    /// Returns a copy with an overridden subpixel arrangement.
    public DisplayCapabilities withSubpixelOrder(DisplaySubpixelOrder nextOrder) {
        return nextOrder == subpixelOrder ? this
                : new DisplayCapabilities(refreshRateHz, nextOrder, colorSpace, hdrHeadroom, medium);
    }
}
