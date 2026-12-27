package org.glavo.oruto.media;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/// A portable failure with optional backend diagnostics.
@SuppressWarnings("exports")
@NotNullByDefault
public record MediaError(MediaErrorCode code, String message, @Nullable Throwable cause) {
    /// Requires a category and a diagnostic message.
    public MediaError {
        Objects.requireNonNull(code);
        Objects.requireNonNull(message);
    }
}
