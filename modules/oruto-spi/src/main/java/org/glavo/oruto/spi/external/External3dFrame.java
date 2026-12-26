package org.glavo.oruto.spi.external;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Immutable descriptor for a same-frame offscreen hardware Z-buffered 3D surface revision.
@NotNullByDefault
@SuppressWarnings("exports")
public record External3dFrame(long revision, int width, int height, External3dProducer producer) {
    /// Rejects non-positive dimensions or missing producer callbacks.
    public External3dFrame {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid 3D frame dimensions");
        Objects.requireNonNull(producer);
    }
}
