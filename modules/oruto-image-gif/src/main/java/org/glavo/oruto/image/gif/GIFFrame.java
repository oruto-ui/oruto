package org.glavo.oruto.image.gif;

import java.util.Objects;
import org.glavo.oruto.image.PixelBuffer;
import org.jetbrains.annotations.NotNullByDefault;

/// One frame supplied to {@link AnimatedGIFEncoder}.
@NotNullByDefault
public record GIFFrame(PixelBuffer pixels, long durationNanos) {
    /// Validates non-null pixel storage and non-negative frame duration.
    public GIFFrame {
        Objects.requireNonNull(pixels);
        if (durationNanos < 0) {
            throw new IllegalArgumentException("GIF frame duration must be non-negative: " + durationNanos);
        }
    }
}
