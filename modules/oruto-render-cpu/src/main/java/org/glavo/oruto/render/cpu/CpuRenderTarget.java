package org.glavo.oruto.render.cpu;

import org.glavo.oruto.base.color.ColorSpace;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed writable target. Keep storage alive and exclusive throughout rendering.
@SuppressWarnings("exports")
@NotNullByDefault
public final class CpuRenderTarget {
    /// Borrowed writable storage.
    private final MemorySegment segment;
    /// Width in physical pixels.
    private final int width;
    /// Height in physical pixels.
    private final int height;
    /// Byte distance between scanlines.
    private final int strideBytes;
    /// Byte order of pixel channels.
    private final CpuPixelFormat pixelFormat;
    /// Stored alpha convention.
    private final CpuAlphaMode alphaMode;
    /// Transfer curve for stored RGB.
    private final ColorSpace colorSpace;

    /// Validates the packed span before borrowing it.
    private CpuRenderTarget(MemorySegment segment, int width, int height, int strideBytes,
                        CpuPixelFormat pixelFormat, CpuAlphaMode alphaMode, ColorSpace colorSpace) {
        validate(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace);
        if (segment.isReadOnly()) throw new IllegalArgumentException("Read-only target");
        this.segment = segment;
        this.width = width;
        this.height = height;
        this.strideBytes = strideBytes;
        this.pixelFormat = pixelFormat;
        this.alphaMode = alphaMode;
        this.colorSpace = colorSpace;
    }

    /// Checks a source or destination image without creating a slice.
    static void validate(MemorySegment segment, int width, int height, int strideBytes,
                        CpuPixelFormat pixelFormat, CpuAlphaMode alphaMode, ColorSpace colorSpace) {
        Objects.requireNonNull(pixelFormat);
        Objects.requireNonNull(alphaMode);
        if (width <= 0 || height <= 0 || strideBytes < 4L * width || segment.byteSize() < (long) strideBytes * height) {
            throw new IllegalArgumentException("Invalid pixel storage");
        }
        if (colorSpace != ColorSpace.SRGB && colorSpace != ColorSpace.LINEAR_SRGB) {
            throw new IllegalArgumentException("Expected sRGB or linear sRGB");
        }
    }

    /// Wraps storage without taking ownership.
    public static CpuRenderTarget of(MemorySegment segment, int width, int height, int strideBytes,
                        CpuPixelFormat pixelFormat, CpuAlphaMode alphaMode, ColorSpace colorSpace) {
        return new CpuRenderTarget(segment, width, height, strideBytes, pixelFormat, alphaMode, colorSpace);
    }

    /// Borrowed writable storage.
    public MemorySegment segment() {
        return segment;
    }

    /// Width in physical pixels.
    public int width() {
        return width;
    }

    /// Height in physical pixels.
    public int height() {
        return height;
    }

    /// Byte distance between scanlines.
    public int strideBytes() {
        return strideBytes;
    }

    /// Byte order of pixel channels.
    public CpuPixelFormat pixelFormat() {
        return pixelFormat;
    }

    /// Stored alpha convention.
    public CpuAlphaMode alphaMode() {
        return alphaMode;
    }

    /// Transfer curve for stored RGB.
    public ColorSpace colorSpace() {
        return colorSpace;
    }
}
