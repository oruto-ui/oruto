package org.glavo.oruto.image;

import org.glavo.oruto.base.color.Cicp;
import org.glavo.oruto.base.color.ColorSpace;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Optional color metadata with a borrowed, read-only ICC profile.
@SuppressWarnings("exports")
@NotNullByDefault
public record ImageColorInfo(@Nullable ColorSpace colorSpace, @Nullable Cicp cicp,
                             @Nullable MemorySegment iccProfile, boolean hasGainMap) {
    /// Restricts profile access to reads.
    public ImageColorInfo {
        if (iccProfile != null) {
            iccProfile = iccProfile.asReadOnly();
        }
    }

    /// Standard sRGB metadata.
    public static final ImageColorInfo SRGB = new ImageColorInfo(ColorSpace.SRGB, Cicp.SRGB, null, false);
    /// Linear sRGB metadata.
    public static final ImageColorInfo LINEAR_SRGB =
            new ImageColorInfo(ColorSpace.LINEAR_SRGB, Cicp.LINEAR_SRGB, null, false);
}
