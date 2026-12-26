package org.glavo.oruto.render.gpu;

import org.glavo.oruto.spi.gpu.GpuTextureFormat;
import java.lang.foreign.MemorySegment;
import org.jetbrains.annotations.NotNullByDefault;

/// Borrowed top-down texels. Keep the storage stable for the lifetime of the image ID.
@SuppressWarnings("exports")
@NotNullByDefault
public record GpuImageData(MemorySegment pixels, int width, int height, int strideBytes,
                           GpuTextureFormat format, boolean premultiplied) {
    /// Validates all rows and retains a read-only view.
    public GpuImageData {
        if (width <= 0 || height <= 0 || strideBytes < (long) width * format.bytesPerPixel()
                || pixels.byteSize() < (long) strideBytes * height) {
            throw new IllegalArgumentException("Invalid image storage");
        }
        if (!pixels.isReadOnly()) pixels = pixels.asReadOnly();
    }
}
