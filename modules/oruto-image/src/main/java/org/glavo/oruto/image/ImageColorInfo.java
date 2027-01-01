package org.glavo.oruto.image;

import org.glavo.oruto.base.color.CICP;
import org.glavo.oruto.base.color.ColorSpace;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional color metadata with a borrowed, read-only ICC profile and optional HDR static metadata.
@NotNullByDefault
public record ImageColorInfo(@Nullable ColorSpace colorSpace, @Nullable CICP cicp,
                             @Nullable MemorySegment iccProfile, boolean hasGainMap,
                             @Nullable HDRStaticMetadata hdrStaticMetadata) {
    /// Restricts profile access to reads.
    public ImageColorInfo {
        if (iccProfile != null) {
            iccProfile = iccProfile.asReadOnly();
        }
    }

    /// Standard sRGB metadata.
    public static final ImageColorInfo SRGB = new ImageColorInfo(ColorSpace.SRGB, CICP.SRGB, null, false, null);
    /// Linear sRGB metadata.
    public static final ImageColorInfo LINEAR_SRGB =
            new ImageColorInfo(ColorSpace.LINEAR_SRGB, CICP.LINEAR_SRGB, null, false, null);
}
