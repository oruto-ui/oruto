package org.glavo.oruto.print;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.glavo.oruto.base.color.ColorSpace;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed immutable 8-bit pixel buffer for embedding raster images in PDF output.
@NotNullByDefault
public record PDFImageData(MemorySegment pixels, int width, int height, int strideBytes,
                           PDFPixelFormat format, boolean premultipliedAlpha, ColorSpace colorSpace) {
    /// Creates an sRGB image buffer with backward-compatible defaults.
    public PDFImageData(MemorySegment pixels, int width, int height, int strideBytes,
                        PDFPixelFormat format, boolean premultipliedAlpha) {
        this(pixels, width, height, strideBytes, format, premultipliedAlpha, ColorSpace.SRGB);
    }

    /// Validates positive dimensions, row stride, color space, and sufficient buffer size.
    public PDFImageData {
        Objects.requireNonNull(pixels);
        Objects.requireNonNull(format);
        Objects.requireNonNull(colorSpace);
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Image dimensions must be positive");
        long minRow = Math.multiplyExact(width, 4L);
        if (strideBytes < minRow) throw new IllegalArgumentException("Stride is smaller than row width");
        long required = Math.multiplyExact(height - 1L, strideBytes) + minRow;
        if (pixels.byteSize() < required) throw new IllegalArgumentException("Pixel buffer is too small");
        pixels = pixels.asReadOnly();
    }
}
