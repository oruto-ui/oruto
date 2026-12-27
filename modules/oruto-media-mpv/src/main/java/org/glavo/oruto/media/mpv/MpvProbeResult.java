package org.glavo.oruto.media.mpv;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.nio.file.Path;

/// Diagnostic snapshot. System loader names may have no absolute path.
@NotNullByDefault
@SuppressWarnings("exports")
public record MpvProbeResult(MpvProbeStatus status, @Nullable Path resolvedPath, long clientApiVersion,
                             @Nullable String mpvVersion, @Nullable String ffmpegVersion, @Nullable String message) {
    /// Whether the client initialized successfully.
    public boolean isOk() { return status == MpvProbeStatus.OK; }

    /// Major and minor client API components, or 0.0 if unknown.
    public String clientApiVersionString() {
        return (clientApiVersion >>> 16) + "." + (clientApiVersion & 0xffff);
    }
}
