package org.glavo.oruto.audio;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Metadata describing an available audio output device.
///
/// @param id stable backend-specific device identifier
/// @param name human-readable device display name
/// @param defaultOutput `true` when this device is the current system default output
/// @param preferredFormat native or mixer-preferred PCM format reported by the backend
/// @param minBufferFrames minimum supported buffer period in frames
/// @param maxBufferFrames maximum supported buffer period in frames
/// @param supportsExclusive `true` when exclusive hardware mode is known to be supported
@NotNullByDefault
public record AudioDeviceInfo(
        String id,
        String name,
        boolean defaultOutput,
        AudioFormat preferredFormat,
        int minBufferFrames,
        int maxBufferFrames,
        boolean supportsExclusive
) {
    /// Validates device identity and buffer bounds.
    public AudioDeviceInfo {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) {
            throw new IllegalArgumentException("device id must not be blank");
        }
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(preferredFormat, "preferredFormat");
        if (minBufferFrames <= 0) {
            throw new IllegalArgumentException("minBufferFrames must be positive: " + minBufferFrames);
        }
        if (maxBufferFrames < minBufferFrames) {
            throw new IllegalArgumentException("maxBufferFrames (" + maxBufferFrames + ") < minBufferFrames (" + minBufferFrames + ")");
        }
    }
}
