package org.glavo.oruto.media.mpv;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.nio.file.Path;

/// Diagnostic snapshot. System loader names may have no absolute path.
@NotNullByDefault
public record MPVProbeResult(MPVProbeStatus status, @Nullable Path resolvedPath, long clientAPIVersion,
                             @Nullable String mpvVersion, @Nullable String ffmpegVersion, @Nullable String message) {
    /// Whether the client initialized successfully.
    public boolean isOk() { return status == MPVProbeStatus.OK; }

    /// Major and minor client API components, or 0.0 if unknown.
    public String clientAPIVersionString() {
        return (clientAPIVersion >>> 16) + "." + (clientAPIVersion & 0xffff);
    }
}
