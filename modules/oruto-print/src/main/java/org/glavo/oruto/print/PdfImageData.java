package org.glavo.oruto.print;

import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed immutable 8-bit pixel buffer for embedding raster images in PDF output.
@SuppressWarnings("exports")
@NotNullByDefault
public record PdfImageData(MemorySegment pixels, int width, int height, int strideBytes,
                           PdfPixelFormat format, boolean premultipliedAlpha) {
    /// Validates positive dimensions, row stride, and sufficient buffer size.
    public PdfImageData {
        Objects.requireNonNull(pixels);
        Objects.requireNonNull(format);
        if (width <= 0 || height <= 0) throw new IllegalArgumentException("Image dimensions must be positive");
        long minRow = Math.multiplyExact(width, 4L);
        if (strideBytes < minRow) throw new IllegalArgumentException("Stride is smaller than row width");
        long required = Math.multiplyExact(height - 1L, strideBytes) + minRow;
        if (pixels.byteSize() < required) throw new IllegalArgumentException("Pixel buffer is too small");
        pixels = pixels.asReadOnly();
    }
}
