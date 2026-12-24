package cloud.oruto.spi.tray;

import org.jetbrains.annotations.*;
/// Immutable top-down, straight-alpha sRGB icon.
@NotNullByDefault
@SuppressWarnings("exports")
public record TrayIconImage(int width, int height, byte @Unmodifiable [] rgba8Pixels) {
    /// Requires exactly four bytes per pixel.
    public TrayIconImage {
        if (width <= 0 || height <= 0 || (long)width * height > Integer.MAX_VALUE / 4
                || rgba8Pixels.length != width * height * 4) throw new IllegalArgumentException("Invalid icon dimensions");
        rgba8Pixels = rgba8Pixels.clone();
    }

    /// Returns a detached pixel snapshot.
    @Override public byte @Unmodifiable [] rgba8Pixels() { return rgba8Pixels.clone(); }
}
