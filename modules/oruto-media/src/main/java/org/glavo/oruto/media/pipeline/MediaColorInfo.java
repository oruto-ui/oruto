package org.glavo.oruto.media.pipeline;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Colorimetry metadata describing a probed video stream.
@NotNullByDefault
public record MediaColorInfo(
        @Nullable String colorPrimaries,
        @Nullable String transferCharacteristics,
        @Nullable String matrixCoefficients,
        boolean fullRange,
        boolean hdr
) {}
