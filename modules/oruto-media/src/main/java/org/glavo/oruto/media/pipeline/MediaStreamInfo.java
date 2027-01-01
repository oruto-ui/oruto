package org.glavo.oruto.media.pipeline;

import java.util.Objects;
import org.glavo.oruto.media.MediaTrackKind;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Detailed description of one stream inside a media container.
@NotNullByDefault
public record MediaStreamInfo(
        int index,
        MediaTrackKind kind,
        String codecName,
        @Nullable String codecLongName,
        @Nullable String language,
        @Nullable String title,
        long bitrateBps,
        int width,
        int height,
        double frameRate,
        @Nullable String pixelFormat,
        @Nullable MediaColorInfo colorInfo,
        int sampleRate,
        int channels,
        @Nullable String channelLayout,
        boolean defaultStream,
        boolean attachedPicture
) {
    /// Validates non-null core stream identifiers.
    public MediaStreamInfo {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(codecName, "codecName");
    }
}
