package org.glavo.oruto.image;

import org.glavo.oruto.base.color.Cicp;
import org.glavo.oruto.base.color.ColorSpace;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional color metadata with a borrowed, read-only ICC profile and optional HDR static metadata.
@NotNullByDefault
public record ImageColorInfo(@Nullable ColorSpace colorSpace, @Nullable Cicp cicp,
                             @Nullable MemorySegment iccProfile, boolean hasGainMap,
                             @Nullable HDRStaticMetadata hdrStaticMetadata) {
    /// Restricts profile access to reads.
    public ImageColorInfo {
        if (iccProfile != null) {
            iccProfile = iccProfile.asReadOnly();
        }
    }

    /// Backward-compatible constructor without HDR static metadata.
    public ImageColorInfo(@Nullable ColorSpace colorSpace, @Nullable Cicp cicp,
                          @Nullable MemorySegment iccProfile, boolean hasGainMap) {
        this(colorSpace, cicp, iccProfile, hasGainMap, null);
    }

    /// Standard sRGB metadata.
    public static final ImageColorInfo SRGB = new ImageColorInfo(ColorSpace.SRGB, Cicp.SRGB, null, false, null);
    /// Linear sRGB metadata.
    public static final ImageColorInfo LINEAR_SRGB =
            new ImageColorInfo(ColorSpace.LINEAR_SRGB, Cicp.LINEAR_SRGB, null, false, null);
}
