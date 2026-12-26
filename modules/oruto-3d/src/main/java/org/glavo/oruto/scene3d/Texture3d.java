package org.glavo.oruto.scene3d;

import org.glavo.oruto.spi.gpu.GpuFilterMode;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable straight-alpha RGBA8 texture asset shared by hardware and software 3D renderers.
@SuppressWarnings("exports")
@NotNullByDefault
public final class Texture3d {
    /// Process-wide monotonic identifier generator for GPU texture caching.
    private static final AtomicLong IDS = new AtomicLong();

    /// Unique cache key for this immutable texture.
    private final long id;
    /// Pixel width.
    private final int width;
    /// Pixel height.
    private final int height;
    /// Immutable RGBA8 pixel bytes in top-left row-major order.
    private final byte @Unmodifiable [] rgba8Pixels;
    /// Default sampling filter.
    private final GpuFilterMode filterMode;

    /// Validates dimensions and copies pixel data into an immutable backing array.
    private Texture3d(int width, int height, byte[] pixels, GpuFilterMode filterMode) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid texture dimensions");
        long expected = (long) width * height * 4L;
        if (pixels.length != expected) {
            throw new IllegalArgumentException("Expected " + expected + " RGBA8 bytes, got " + pixels.length);
        }
        this.id = IDS.incrementAndGet();
        this.width = width;
        this.height = height;
        this.rgba8Pixels = pixels.clone();
        this.filterMode = Objects.requireNonNull(filterMode);
    }

    /// Creates an immutable RGBA8 texture asset copying {@code pixels}.
    public static Texture3d ofRgba8(int width, int height, byte[] pixels, GpuFilterMode filterMode) {
        return new Texture3d(width, height, pixels, filterMode);
    }

    /// Unique cache identifier for this texture instance.
    public long id() { return id; }

    /// Texture width in texels.
    public int width() { return width; }

    /// Texture height in texels.
    public int height() { return height; }

    /// Default texture sampling filter.
    public GpuFilterMode filterMode() { return filterMode; }

    /// Returns a defensive copy of the raw RGBA8 pixels.
    public byte[] copyRgba8Pixels() { return rgba8Pixels.clone(); }

    /// Reads an unsigned channel byte directly for internal zero-copy sampling and GPU uploads.
    int sampleByte(int index) {
        return rgba8Pixels[index] & 0xff;
    }

    /// Package-private backing array for bulk upload without double copying.
    byte @Unmodifiable [] rawPixels() {
        return rgba8Pixels;
    }

    /// Returns total pixel buffer size in bytes.
    public int byteSize() { return rgba8Pixels.length; }
}
