package org.glavo.oruto.media.spi;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;

/// Availability status, optional version string, diagnostic note, and capabilities for a {@link MediaToolProvider}.
@NotNullByDefault
public record MediaToolAvailability(
        boolean available,
        @Nullable String version,
        @Nullable String diagnosticMessage,
        MediaToolCapabilities capabilities
) {
    /// Validates non-null capabilities.
    public MediaToolAvailability {
        Objects.requireNonNull(capabilities, "capabilities");
    }

    /// Creates an unavailable result with an explanatory diagnostic message.
    public static MediaToolAvailability unavailable(String diagnosticMessage) {
        return new MediaToolAvailability(false, null, Objects.requireNonNull(diagnosticMessage, "diagnosticMessage"),
                MediaToolCapabilities.NONE);
    }
}
