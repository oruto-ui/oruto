package org.glavo.oruto.media.spi;

import org.jetbrains.annotations.NotNullByDefault;

/// Feature matrix reported by a {@link MediaToolProvider}.
@NotNullByDefault
public record MediaToolCapabilities(
        boolean probe,
        boolean frameExtraction,
        boolean coverArtExtraction,
        boolean waveformExtraction,
        boolean transcode,
        boolean videoExport
) {
    /// Capabilities preset for providers supporting all pipeline operations.
    public static final MediaToolCapabilities ALL = new MediaToolCapabilities(true, true, true, true, true, true);
    /// Capabilities preset for unavailable providers.
    public static final MediaToolCapabilities NONE = new MediaToolCapabilities(false, false, false, false, false, false);
}
