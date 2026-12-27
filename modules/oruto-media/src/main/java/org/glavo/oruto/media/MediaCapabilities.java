package org.glavo.oruto.media;

import org.jetbrains.annotations.NotNullByDefault;

/// Features offered by a backend or a particular playback session.
@SuppressWarnings("exports")
@NotNullByDefault
public record MediaCapabilities(boolean hardwareDecoding, boolean sharedTextureOutput, boolean seeking,
                                boolean variablePlaybackRate, boolean audioOutput, boolean subtitles,
                                boolean frameStepping) {
    /// No playback backend is available.
    public static final MediaCapabilities NONE =
            new MediaCapabilities(false, false, false, false, false, false, false);
}
