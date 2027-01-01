package org.glavo.oruto.media.pipeline;

import java.io.IOException;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Exception thrown when an offline media pipeline operation fails or a tool exits non-zero.
@NotNullByDefault
public class MediaPipelineException extends IOException {
    /// Process exit code, or `-1` when no subprocess exit code applies.
    private final int exitCode;
    /// Bounded diagnostic output captured from the underlying tool.
    private final String diagnosticTail;

    /// Creates an exception without a subprocess exit code.
    public MediaPipelineException(String message) {
        this(message, -1, "", null);
    }

    /// Creates an exception wrapping a root cause.
    public MediaPipelineException(String message, @Nullable Throwable cause) {
        this(message, -1, "", cause);
    }

    /// Creates an exception capturing an exit code and bounded diagnostic text.
    public MediaPipelineException(String message, int exitCode, String diagnosticTail) {
        this(message, exitCode, diagnosticTail, null);
    }

    /// Creates an exception capturing exit code, diagnostic text, and optional cause.
    public MediaPipelineException(String message, int exitCode, String diagnosticTail, @Nullable Throwable cause) {
        super(Objects.requireNonNull(message, "message"), cause);
        this.exitCode = exitCode;
        this.diagnosticTail = Objects.requireNonNull(diagnosticTail, "diagnosticTail");
    }

    /// Returns the subprocess exit code, or `-1` when unavailable.
    public int exitCode() {
        return exitCode;
    }

    /// Returns the bounded diagnostic output tail from the failing tool, or empty when none was captured.
    public String diagnosticTail() {
        return diagnosticTail;
    }
}
