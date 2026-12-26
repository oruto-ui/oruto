package org.glavo.oruto.image;

import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// A decoded frame owning its pixel buffer.
@SuppressWarnings("exports")
@NotNullByDefault
public record ImageFrame(PixelBuffer pixels, long durationNanos, int frameIndex) implements AutoCloseable {
    /// Checks required values.
    public ImageFrame {
        Objects.requireNonNull(pixels);
        if (durationNanos < 0 || frameIndex < 0) {
            throw new IllegalArgumentException("Invalid frame timing or index");
        }
    }

    /// Releases the frame pixels.
    @Override
    public void close() {
        pixels.close();
    }
}
