package org.glavo.oruto.spi.nativeview;

import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Nullable;
import java.util.Objects;

/// A browser stream and its current selection state.
@NotNullByDefault
@SuppressWarnings("exports")
public record WebVideoTrackInfo(String id, String kind, @Nullable String label, @Nullable String language,
                                boolean selected) {
    /// Requires a stable identifier and a stream kind.
    public WebVideoTrackInfo {
        Objects.requireNonNull(id);
        Objects.requireNonNull(kind);
    }
}
