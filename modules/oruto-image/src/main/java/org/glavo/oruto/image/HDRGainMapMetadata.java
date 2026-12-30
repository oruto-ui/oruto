package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;

/// Immutable ISO 21496-1 / UltraHDR gain map reconstruction parameters.
@NotNullByDefault
public record HDRGainMapMetadata(
        float minContentBoost,
        float maxContentBoost,
        float gamma,
        float offsetSDR,
        float offsetHDR,
        float hdrCapacityMin,
        float hdrCapacityMax,
        boolean baseIsHDR) {
    /// Validates finite bounds and ISO 21496-1 parameter ordering.
    public HDRGainMapMetadata {
        if (!Float.isFinite(minContentBoost) || !Float.isFinite(maxContentBoost)
                || !Float.isFinite(gamma) || !Float.isFinite(offsetSDR) || !Float.isFinite(offsetHDR)
                || !Float.isFinite(hdrCapacityMin) || !Float.isFinite(hdrCapacityMax)) {
            throw new IllegalArgumentException("Gain map metadata must be finite");
        }
        if (!(gamma > 0f)) {
            throw new IllegalArgumentException("Gain map gamma must be positive");
        }
        if (maxContentBoost < minContentBoost) {
            throw new IllegalArgumentException("maxContentBoost must be >= minContentBoost");
        }
        if (hdrCapacityMax < hdrCapacityMin) {
            throw new IllegalArgumentException("hdrCapacityMax must be >= hdrCapacityMin");
        }
        if (offsetSDR < 0f || offsetHDR < 0f) {
            throw new IllegalArgumentException("Gain map offsets must be non-negative");
        }
    }

    /// Creates standard SDR-base gain map metadata with unity minimum boost and zero offsets.
    public static HDRGainMapMetadata sdrBase(float maxContentBoost, float hdrCapacityMax) {
        return new HDRGainMapMetadata(0f, maxContentBoost, 1f, 0f, 0f, 0f, hdrCapacityMax, false);
    }
}
