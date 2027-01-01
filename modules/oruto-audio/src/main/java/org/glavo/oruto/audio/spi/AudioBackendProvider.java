package org.glavo.oruto.audio.spi;

import java.io.IOException;
import java.util.List;
import org.glavo.oruto.audio.AudioConfig;
import org.glavo.oruto.audio.AudioDeviceInfo;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Pluggable audio output backend discovered via [java.util.ServiceLoader] or explicit registration.
@NotNullByDefault
public interface AudioBackendProvider {
    /// Returns the unique lowercase provider identifier (for example `"system"` or `"null"`).
    String id();

    /// Returns the selection priority (higher values are preferred).
    int priority();

    /// Returns `true` when this backend can operate in the current runtime environment.
    boolean isAvailable();

    /// Enumerates currently visible output devices without starting an active playback stream.
    @Unmodifiable List<AudioDeviceInfo> enumerateOutputDevices();

    /// Opens an output session configured according to `config` and fed by `callback`.
    AudioOutputSession openOutput(AudioConfig config, AudioRenderCallback callback) throws IOException;
}
