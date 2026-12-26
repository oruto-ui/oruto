package org.glavo.oruto.spi.gpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Top-left device pixel rectangle.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuViewport(int x, int y, int width, int height) {
    /// Rejects malformed descriptors before driver allocation.
    public GpuViewport {
        if (x < 0 || y < 0 || width <= 0 || height <= 0
                || width > Integer.MAX_VALUE - x || height > Integer.MAX_VALUE - y) {
            throw new IllegalArgumentException("Invalid pixel rectangle");
        }
    }
}
