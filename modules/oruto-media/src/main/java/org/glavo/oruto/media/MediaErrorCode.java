package org.glavo.oruto.media;

import org.jetbrains.annotations.NotNullByDefault;

/// Portable playback failure categories.
@SuppressWarnings("exports")
@NotNullByDefault
public enum MediaErrorCode {
    /// No requested backend can run on this host.
    BACKEND_UNAVAILABLE,
    /// The backend cannot read this source.
    UNSUPPORTED_SOURCE,
    /// Unsupported container or codec.
    UNSUPPORTED_FORMAT,
    /// The source could not be read.
    IO_ERROR,
    /// A stream failed to decode.
    DECODE_FAILED,
    /// Unexpected engine failure.
    INTERNAL
}
