package org.glavo.oruto.image;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional HDR static metadata matching W3C PNG Third Edition {@code mDCv} and {@code cLLi} chunks.
@NotNullByDefault
public record HDRStaticMetadata(@Nullable MasteringDisplay masteringDisplay, float maxCLL, float maxFALL) {
    /// Mastering display color volume chromaticities (CIE xy) and luminance bounds in cd/m².
    @NotNullByDefault
    public record MasteringDisplay(
            float redX, float redY,
            float greenX, float greenY,
            float blueX, float blueY,
            float whiteX, float whiteY,
            float maxLuminanceNits,
            float minLuminanceNits
    ) {
        /// Rejects non-finite or negative values.
        public MasteringDisplay {
            if (!Float.isFinite(redX) || !Float.isFinite(redY)
                    || !Float.isFinite(greenX) || !Float.isFinite(greenY)
                    || !Float.isFinite(blueX) || !Float.isFinite(blueY)
                    || !Float.isFinite(whiteX) || !Float.isFinite(whiteY)
                    || !Float.isFinite(maxLuminanceNits) || !Float.isFinite(minLuminanceNits)
                    || maxLuminanceNits < 0f || minLuminanceNits < 0f) {
                throw new IllegalArgumentException("Invalid mastering display metadata");
            }
        }
    }

    /// Rejects non-finite or negative light level values.
    public HDRStaticMetadata {
        if (!Float.isFinite(maxCLL) || !Float.isFinite(maxFALL) || maxCLL < 0f || maxFALL < 0f) {
            throw new IllegalArgumentException("Invalid content light level metadata");
        }
    }
}
