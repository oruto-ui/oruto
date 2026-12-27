package org.glavo.oruto.media;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/// A selectable stream. Unknown or inapplicable numeric attributes are zero.
@SuppressWarnings("exports")
@NotNullByDefault
public record MediaTrack(String id, MediaTrackKind kind, @Nullable String label, @Nullable String language,
                         boolean selected, int width, int height, float frameRate, int sampleRateHz,
                         int channelCount, @Nullable String codec) {
    /// Requires a nonempty identifier and finite nonnegative metadata.
    public MediaTrack {
        Objects.requireNonNull(kind);
        if (id.isEmpty() || width < 0 || height < 0 || frameRate < 0 || !Float.isFinite(frameRate)
                || sampleRateHz < 0 || channelCount < 0) {
            throw new IllegalArgumentException("Invalid media track");
        }
    }
}
