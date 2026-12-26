package org.glavo.oruto.render.cpu;

import org.jetbrains.annotations.NotNullByDefault;

/// Four-channel normalized byte layouts.
@SuppressWarnings("exports")
@NotNullByDefault
public enum CpuPixelFormat {
    /// Red first.
    RGBA8_UNORM,
    /// Blue first.
    BGRA8_UNORM;

    /// Size of a packed pixel.
    public int bytesPerPixel() {
        return 4;
    }
}
