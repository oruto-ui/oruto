package org.glavo.oruto.render.gpu;

import org.glavo.oruto.base.color.ColorSpace;
import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import java.lang.foreign.MemorySegment;
import java.util.Objects;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed top-down texels. Keep the storage stable for the lifetime of the image ID.
///
/// @param pixels source pixel storage
/// @param width image width in pixels
/// @param height image height in pixels
/// @param strideBytes bytes between consecutive rows
/// @param format GPU texel storage format
/// @param premultiplied whether color channels are premultiplied by alpha
/// @param colorSpace source color space for shader decoding
@NotNullByDefault
public record GpuImageData(MemorySegment pixels, int width, int height, int strideBytes,
                           GpuTextureFormat format, boolean premultiplied, ColorSpace colorSpace) {
    /// Creates sRGB-tagged image data for backward compatibility.
    public GpuImageData(MemorySegment pixels, int width, int height, int strideBytes,
                        GpuTextureFormat format, boolean premultiplied) {
        this(pixels, width, height, strideBytes, format, premultiplied, ColorSpace.SRGB);
    }

    /// Validates all rows and retains a read-only view.
    public GpuImageData {
        Objects.requireNonNull(colorSpace, "colorSpace");
        if (width <= 0 || height <= 0 || strideBytes < (long) width * format.bytesPerPixel()
                || pixels.byteSize() < (long) strideBytes * height) {
            throw new IllegalArgumentException("Invalid image storage");
        }
        if (!pixels.isReadOnly()) pixels = pixels.asReadOnly();
    }
}
