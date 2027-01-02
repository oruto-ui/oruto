package org.glavo.oruto.scene3d;

import org.glavo.oruto.spi.gpu.GPUFilterMode;
import org.glavo.oruto.spi.gpu.GPUSamplerDescriptor;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNullByDefault;
import org.jetbrains.annotations.Unmodifiable;

/// Immutable straight-alpha RGBA8 texture asset shared by hardware and software 3D renderers.
@NotNullByDefault
public final class Texture3D {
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
    private final GPUFilterMode filterMode;
    /// Whether texels are encoded in sRGB color space ({@code true}) or linear space ({@code false}).
    private final boolean srgb;
    /// Sampling filter, addressing, and anisotropy descriptor for GPU texture bindings.
    private final GPUSamplerDescriptor samplerDescriptor;

    /// Validates dimensions and copies pixel data into an immutable backing array.
    private Texture3D(int width, int height, byte[] pixels, GPUFilterMode filterMode,
                      GPUSamplerDescriptor samplerDescriptor, boolean srgb) {
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Invalid texture dimensions");
        long expected = (long) width * height * 4L;
        if (pixels.length != expected) {
            throw new IllegalArgumentException("Expected " + expected + " RGBA8 bytes, got " + pixels.length);
        }
        this.id = IDS.incrementAndGet();
        this.width = width;
        this.height = height;
        this.rgba8Pixels = pixels.clone();
        this.filterMode = Objects.requireNonNull(filterMode, "filterMode");
        this.samplerDescriptor = Objects.requireNonNull(samplerDescriptor, "samplerDescriptor");
        this.srgb = srgb;
    }

    /// Derives a default clamp-to-edge sampler descriptor for {@code filterMode}.
    private static GPUSamplerDescriptor defaultSampler(GPUFilterMode filterMode) {
        Objects.requireNonNull(filterMode, "filterMode");
        return filterMode == GPUFilterMode.NEAREST
                ? GPUSamplerDescriptor.NEAREST_CLAMP
                : GPUSamplerDescriptor.LINEAR_CLAMP;
    }

    /// Creates an immutable sRGB RGBA8 texture asset copying {@code pixels} with clamp-to-edge sampling.
    public static Texture3D ofRGBA8(int width, int height, byte[] pixels, GPUFilterMode filterMode) {
        return ofRGBA8(width, height, pixels, filterMode, true);
    }

    /// Creates an immutable RGBA8 texture asset copying {@code pixels} with clamp-to-edge sampling
    /// and explicit color-space tagging.
    public static Texture3D ofRGBA8(int width, int height, byte[] pixels, GPUFilterMode filterMode, boolean srgb) {
        return new Texture3D(width, height, pixels, filterMode, defaultSampler(filterMode), srgb);
    }

    /// Creates an immutable RGBA8 texture asset copying {@code pixels} with explicit sampler settings
    /// and color-space tagging.
    public static Texture3D ofRGBA8(int width, int height, byte[] pixels,
                                    GPUSamplerDescriptor samplerDescriptor, boolean srgb) {
        Objects.requireNonNull(samplerDescriptor, "samplerDescriptor");
        return new Texture3D(width, height, pixels, samplerDescriptor.magFilter(), samplerDescriptor, srgb);
    }

    /// Unique cache identifier for this texture instance.
    public long id() { return id; }

    /// Texture width in texels.
    public int width() { return width; }

    /// Texture height in texels.
    public int height() { return height; }

    /// Default texture sampling filter.
    public GPUFilterMode filterMode() { return filterMode; }

    /// Whether texel RGB channels are encoded in sRGB ({@code true}) or linear space ({@code false}).
    public boolean srgb() { return srgb; }

    /// Sampler filtering, wrapping, comparison, and anisotropy descriptor for GPU rendering.
    public GPUSamplerDescriptor samplerDescriptor() { return samplerDescriptor; }

    /// Returns a defensive copy of the raw RGBA8 pixels.
    public byte[] copyRGBA8Pixels() { return rgba8Pixels.clone(); }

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
