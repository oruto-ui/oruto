package org.glavo.oruto.spi.host;

import java.util.Objects;
import org.glavo.oruto.base.color.Color;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable physical capabilities reported for a single display output.
///
/// @param refreshRateHz exact refresh rate in Hz, or `0f` when unknown
/// @param subpixelOrder physical subpixel layout reported by the OS or compositor
/// @param colorSpace primary color gamut advertised by the panel
/// @param hdrHeadroom peak HDR headroom multiplier (`>= 1.0f`; `1.0f` for SDR)
/// @param medium physical display medium guiding theme and rendering adaptations
/// @param sdrWhiteNits reference diffuse SDR white luminance in nits (`> 0f`; defaults to BT.2408 `203f`)
@NotNullByDefault
public record DisplayCapabilities(
        float refreshRateHz,
        DisplaySubpixelOrder subpixelOrder,
        DisplayColorSpace colorSpace,
        float hdrHeadroom,
        DisplayMedium medium,
        float sdrWhiteNits) {
    /// Conservative SDR 60 Hz standard display baseline.
    public static final DisplayCapabilities DEFAULT = new DisplayCapabilities(
            60f, DisplaySubpixelOrder.UNKNOWN, DisplayColorSpace.SRGB, 1f, DisplayMedium.STANDARD,
            Color.REFERENCE_SDR_WHITE_NITS);

    /// Creates capabilities defaulting [sdrWhiteNits] to [Color#REFERENCE_SDR_WHITE_NITS].
    public DisplayCapabilities(float refreshRateHz, DisplaySubpixelOrder subpixelOrder,
                               DisplayColorSpace colorSpace, float hdrHeadroom, DisplayMedium medium) {
        this(refreshRateHz, subpixelOrder, colorSpace, hdrHeadroom, medium, Color.REFERENCE_SDR_WHITE_NITS);
    }

    /// Validates finite nonnegative refresh rate, HDR headroom `>= 1`, positive SDR white nits, and non-null enums.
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
        if (!Float.isFinite(sdrWhiteNits) || !(sdrWhiteNits > 0f)) {
            throw new IllegalArgumentException("Invalid SDR white luminance: " + sdrWhiteNits);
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
                : new DisplayCapabilities(refreshRateHz, subpixelOrder, colorSpace, hdrHeadroom, nextMedium, sdrWhiteNits);
    }

    /// Returns a copy with an overridden subpixel arrangement.
    public DisplayCapabilities withSubpixelOrder(DisplaySubpixelOrder nextOrder) {
        return nextOrder == subpixelOrder ? this
                : new DisplayCapabilities(refreshRateHz, nextOrder, colorSpace, hdrHeadroom, medium, sdrWhiteNits);
    }

    /// Returns a copy with updated color gamut, HDR headroom, and SDR reference white luminance.
    public DisplayCapabilities withColorCapabilities(DisplayColorSpace nextColorSpace,
                                                     float nextHdrHeadroom,
                                                     float nextSdrWhiteNits) {
        return nextColorSpace == colorSpace && nextHdrHeadroom == hdrHeadroom && nextSdrWhiteNits == sdrWhiteNits
                ? this
                : new DisplayCapabilities(refreshRateHz, subpixelOrder, nextColorSpace, nextHdrHeadroom, medium,
                        nextSdrWhiteNits);
    }
}
